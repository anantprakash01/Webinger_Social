package com.webinger.collab.promo.service;

import com.webinger.collab.audit.AuditService;
import com.webinger.collab.brand.service.BrandService;
import com.webinger.collab.common.Rupees;
import com.webinger.collab.common.Ulid;
import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.common.web.FieldCheck;
import com.webinger.collab.creator.domain.CreatorProfile;
import com.webinger.collab.creator.service.CreatorService;
import com.webinger.collab.ledger.service.LedgerLines;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.notification.service.NotificationService;
import com.webinger.collab.order.service.Money;
import com.webinger.collab.order.service.OrderChanged;
import com.webinger.collab.order.service.OrderLookup;
import com.webinger.collab.order.service.OrderLookup.Settlement;
import com.webinger.collab.promo.domain.Credit;
import com.webinger.collab.promo.domain.PromoCode;
import com.webinger.collab.promo.domain.PromoRedemption;
import com.webinger.collab.promo.repository.CreditRepository;
import com.webinger.collab.promo.repository.PromoCodeRepository;
import com.webinger.collab.promo.repository.PromoRedemptionRepository;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.domain.Role;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.domain.UserStatus;
import com.webinger.collab.user.service.UserService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Promo codes and referral credits (v3.3), ported from the mock's handlers/promos.ts. Both are platform-funded
 * discounts on the brand's payment: the order keeps its full total, fees and creator payout; the brand pays
 * total − discount and the ledger's PROMOTIONS account funds the rest into escrow at capture.
 *
 * <p>Credits only lower order prices: they cannot be bought, withdrawn or transferred (so they are not a prepaid
 * wallet). An order that ends without the brand paying (closed unaccepted, or refunded in full) gives the code use
 * and the credit back. A referred brand's or creator's first completed order rewards whoever invited them, once.
 */
@Service
public class PromoService {
    public static final long BRAND_WELCOME_CENTS = 500_00;
    public static final long BRAND_REWARD_CENTS = 1_000_00;
    public static final long CREATOR_REWARD_CENTS = 500_00;
    private static final String CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final Pattern PROMO_CODE = Pattern.compile("^[A-Z0-9]{4,20}$");

    private final PromoCodeRepository codes;
    private final PromoRedemptionRepository redemptions;
    private final CreditRepository credits;
    private final UserService users;
    private final BrandService brands;
    private final CreatorService creators;
    private final OrderLookup orders;
    private final LedgerService ledger;
    private final NotificationService notifications;
    private final AuditService audit;
    private final Clock clock;

    public PromoService(PromoCodeRepository codes, PromoRedemptionRepository redemptions, CreditRepository credits, UserService users, BrandService brands,
            @Lazy CreatorService creators, OrderLookup orders, LedgerService ledger, NotificationService notifications, AuditService audit, Clock clock) {
        this.codes = codes;
        this.redemptions = redemptions;
        this.credits = credits;
        this.users = users;
        this.brands = brands;
        this.creators = creators;
        this.orders = orders;
        this.ledger = ledger;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------- Credits ----------

    @Transactional(readOnly = true)
    public long creditBalance(Long userId) {
        return credits.balanceOf(userId);
    }

    private void addCredit(Long userId, long delta, String reason, String note, String orderRef) {
        Instant now = clock.instant();
        Credit c = new Credit();
        c.setPublicId(Ulid.next(now.toEpochMilli()));
        c.setUserId(userId);
        c.setDeltaCents(delta);
        c.setReason(reason);
        c.setNote(note);
        c.setOrderRef(orderRef);
        c.setCreatedAt(now);
        credits.save(c);
    }

    // ---------- Promo codes at checkout ----------

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private List<PromoRedemption> live(PromoCode p) {
        return redemptions.findByCodeIdAndStatus(p.getId(), "APPLIED");
    }

    String statusOf(PromoCode p, int liveCount) {
        if (p.getValidUntil() != null && p.getValidUntil().isBefore(today())) return "EXPIRED";
        if (p.getMaxRedemptions() != null && liveCount >= p.getMaxRedemptions()) return "USED_UP";
        return p.isActive() ? "ACTIVE" : "PAUSED";
    }

    private static ApiException promoError(String message, String code) {
        return ApiException.field(HttpStatus.UNPROCESSABLE_CONTENT, message, code, "promoCode", message);
    }

    private static String rupees(long cents) {
        String s = Rupees.format(cents);
        return s.endsWith(".00") ? s.substring(0, s.length() - 3) : s;
    }

    private static String pct(int bps) {
        return bps % 100 == 0 ? String.valueOf(bps / 100) : String.valueOf(bps / 100.0);
    }

    /** "₹500 off your first order", "10% off (up to ₹2,000)". */
    static String describe(String kind, Integer percentBps, Long flatCents, Long maxDiscountCents, boolean firstOrderOnly) {
        String what = "FLAT".equals(kind) ? rupees(flatCents == null ? 0 : flatCents) + " off"
                : pct(percentBps == null ? 0 : percentBps) + "% off" + (maxDiscountCents != null && maxDiscountCents > 0 ? " (up to " + rupees(maxDiscountCents) + ")" : "");
        return what + (firstOrderOnly ? " your first order" : "");
    }

    /** The discount a checkout gets: the promo code (if any) and, when asked, credit. The brand always pays at least ₹1. */
    public record Applied(String promoCode, Long codeId, long promoCents, long creditCents, long creditBalanceCents, String promoDescription) {
        public static final Applied NONE = new Applied(null, null, 0, 0, 0, null);
    }

    /** Checks the promo code (422 with a field error on promoCode) and applies credits if asked. */
    @Transactional(readOnly = true)
    public Applied discountFor(Long brandUserId, long priceCents, long totalCents, String rawCode, boolean useCredits) {
        String raw = rawCode == null || rawCode.isBlank() ? null : rawCode.trim().toUpperCase(Locale.ROOT);
        PromoCode promo = null;
        long promoCents = 0;
        if (raw != null) {
            promo = codes.findByCode(raw).orElseThrow(() -> promoError("That code doesn’t exist. Check the spelling.", "PROMO_NOT_FOUND"));
            List<PromoRedemption> used = live(promo);
            switch (statusOf(promo, used.size())) {
                case "EXPIRED" -> throw promoError("This code has expired.", "PROMO_EXPIRED");
                case "PAUSED" -> throw promoError("This code is not active.", "PROMO_INACTIVE");
                case "USED_UP" -> throw promoError("This code has been fully used.", "PROMO_EXHAUSTED");
                default -> {}
            }
            if (used.stream().anyMatch(r -> r.getBrandUserId().equals(brandUserId))) throw promoError("You have already used this code.", "PROMO_ALREADY_USED");
            if (promo.isFirstOrderOnly() && orders.hadOrder(brandUserId)) throw promoError("This code is for your first order only.", "PROMO_FIRST_ORDER");
            if (promo.getMinOrderCents() != null && priceCents < promo.getMinOrderCents()) {
                throw promoError("This code needs an order of at least " + Rupees.format(promo.getMinOrderCents()) + ".", "PROMO_MIN_ORDER");
            }
            long full = "FLAT".equals(promo.getKind()) ? (promo.getFlatCents() == null ? 0 : promo.getFlatCents())
                    : Money.applyBps(priceCents, promo.getPercentBps() == null ? 0 : promo.getPercentBps());
            promoCents = Math.min(Math.min(full, promo.getMaxDiscountCents() == null ? full : promo.getMaxDiscountCents()), totalCents - Money.MIN_CHARGE_CENTS);
            promoCents = Math.max(0, promoCents);
        }
        long balance = credits.balanceOf(brandUserId);
        long creditCents = useCredits ? Math.max(0, Math.min(balance, totalCents - promoCents - Money.MIN_CHARGE_CENTS)) : 0;
        return new Applied(promo == null ? null : promo.getCode(), promo == null ? null : promo.getId(), promoCents, creditCents, balance,
                promo == null ? null : describe(promo.getKind(), promo.getPercentBps(), promo.getFlatCents(), promo.getMaxDiscountCents(), promo.isFirstOrderOnly()));
    }

    /** Once the order exists: records the code use and the credit spent. */
    @Transactional
    public void commit(Long brandUserId, Long orderId, String orderPublicId, Applied a) {
        Instant now = clock.instant();
        if (a.codeId() != null && a.promoCents() > 0) {
            PromoRedemption r = new PromoRedemption();
            r.setCodeId(a.codeId());
            r.setBrandUserId(brandUserId);
            r.setOrderId(orderId);
            r.setDiscountCents(a.promoCents());
            r.setStatus("APPLIED");
            r.setCreatedAt(now);
            redemptions.save(r);
        }
        if (a.creditCents() > 0) addCredit(brandUserId, -a.creditCents(), "ORDER_USED", "Used on an order", orderPublicId);
    }

    /**
     * After every order event: an order that ended without the brand paying gives the code and the credit back; a
     * completed order may earn a referral reward. Both are safe to run more than once.
     */
    @EventListener
    public void onOrderChanged(OrderChanged e) {
        if ("CREATE".equals(e.type())) return;
        Settlement o = orders.settlement(e.orderId()).orElse(null);
        if (o == null) return;
        if (o.brandPaidNothing()) {
            for (PromoRedemption r : redemptions.findByOrderIdAndStatus(o.id(), "APPLIED")) r.setStatus("RELEASED");
            long used = -credits.sumForOrder(o.publicId());
            if (used > 0) {
                addCredit(o.brandUserId(), used, "ORDER_RETURNED", "CLOSED".equals(o.status()) ? "Order not accepted — credit returned" : "Order refunded — credit returned",
                        o.publicId());
            }
        }
        if ("COMPLETED".equals(o.status())) rewardReferrals(o);
    }

    // ---------- Referrals ----------

    private String displayName(User u) {
        if (u.getRole() == Role.BRAND) {
            String company = brands.infoOf(u.getId()).companyName();
            return company != null ? company : u.getName();
        }
        if (u.getRole() == Role.CREATOR) {
            CreatorProfile p = creators.profilesOfUsers(List.of(u.getId())).get(u.getId());
            return p != null && p.getDisplayName() != null ? p.getDisplayName() : u.getName();
        }
        return u.getName();
    }

    private static String firstName(User u) {
        return u.getName() == null ? "" : u.getName().split(" ")[0];
    }

    /** A referred brand's or creator's first completed order rewards whoever invited them (once). */
    private void rewardReferrals(Settlement o) {
        for (Long userId : List.of(o.brandUserId(), o.creatorUserId())) {
            User u = users.get(userId);
            if (u.getReferredBy() == null || u.getReferralRewardedAt() != null) continue;
            User ref = users.getAll(List.of(u.getReferredBy())).get(u.getReferredBy());
            if (ref == null || ref.getStatus() != UserStatus.ACTIVE) continue;
            u.setReferralRewardedAt(clock.instant());
            String who = displayName(u);
            if (ref.getRole() == Role.BRAND) {
                addCredit(ref.getId(), BRAND_REWARD_CENTS, "REFERRAL_REWARD", who + " completed their first order", o.publicId());
                notifications.deliver(ref.getId(), "REFERRAL_REWARD", "You earned " + Rupees.format(BRAND_REWARD_CENTS) + " credit",
                        who + " completed their first order. Use the credit on your next booking.", "/referrals", "ACCOUNT");
            } else {
                // One bonus per invited person, so their id alone keys the transaction (the ledger ref is at most 40 characters).
                ledger.post("ref_" + u.getPublicId(), "Referral bonus", LedgerLines.referralBonus(CREATOR_REWARD_CENTS), ref.getId(), null);
                notifications.deliver(ref.getId(), "REFERRAL_REWARD", Rupees.format(CREATOR_REWARD_CENTS) + " referral bonus added",
                        who + " completed their first order. The bonus is in your balance.", "/creator/payouts", "PAYOUTS");
            }
        }
    }

    /** A stable code per person: up to 6 letters of the first name + 4 characters derived from their id (the mock's rule). */
    @Transactional
    public String referralCodeOf(User u) {
        if (u.getReferralCode() != null) return u.getReferralCode();
        String base = firstName(u).toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
        if (base.length() > 6) base = base.substring(0, 6);
        if (base.isEmpty()) base = "WC";
        long h = 7;
        for (int attempt = 0;; attempt++) {
            for (char ch : (u.getPublicId() + attempt).toCharArray()) h = (h * 31 + ch) & 0xFFFFFFFFL;
            StringBuilder tail = new StringBuilder();
            long x = h;
            for (int i = 0; i < 4; i++) {
                tail.append(CODE_CHARS.charAt((int) (x % CODE_CHARS.length())));
                x = x / CODE_CHARS.length();
            }
            String code = base + tail;
            if (!users.referralCodeTaken(code)) {
                u.setReferralCode(code);
                return code;
            }
        }
    }

    private Optional<User> findByReferralCode(String code) {
        if (code == null || code.isBlank()) return Optional.empty();
        return users.findByReferralCode(code.trim().toUpperCase(Locale.ROOT)).filter(u -> u.getStatus() == UserStatus.ACTIVE && u.getRole() != Role.ADMIN);
    }

    private static String plural(Role r) {
        return r == Role.BRAND ? "brands" : "creators";
    }

    /** Sign-up, before the account exists: the inviter for a code (same role only), or empty without a code. */
    @Transactional(readOnly = true)
    public Optional<User> resolveReferral(String code, Role role) {
        if (code == null || code.isBlank()) return Optional.empty();
        User ref = findByReferralCode(code).orElseThrow(() -> ApiException.field(HttpStatus.UNPROCESSABLE_CONTENT, "That referral code doesn’t exist.", "REFERRAL_NOT_FOUND",
                "referralCode", "That referral code doesn’t exist."));
        if (ref.getRole() != role) {
            String one = ref.getRole() == Role.BRAND ? "brand" : "creator";
            throw ApiException.field(HttpStatus.UNPROCESSABLE_CONTENT, "This code is for " + plural(ref.getRole()) + ". Sign up as a " + one + " or remove the code.",
                    "REFERRAL_ROLE_MISMATCH", "referralCode", "This code is for " + plural(ref.getRole()) + ".");
        }
        return Optional.of(ref);
    }

    /** Sign-up, after: links the new account to the inviter; a new brand gets its welcome credit. */
    @Transactional
    public void linkReferral(User newUser, User ref) {
        newUser.setReferredBy(ref.getId());
        if (newUser.getRole() == Role.BRAND) addCredit(newUser.getId(), BRAND_WELCOME_CENTS, "REFERRAL_WELCOME", "Welcome credit — invited by " + firstName(ref), null);
    }

    public record ReferralInvite(String code, String referrerName, String role, long welcomeCreditCents) {}

    /** GET /referrals/{code} (public): who invited you, for the sign-up banner. */
    @Transactional(readOnly = true)
    public ReferralInvite invite(String code) {
        User ref = findByReferralCode(code).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "That referral code doesn’t exist.", "REFERRAL_NOT_FOUND"));
        return new ReferralInvite(ref.getReferralCode(), displayName(ref), ref.getRole().name(), ref.getRole() == Role.BRAND ? BRAND_WELCOME_CENTS : 0);
    }

    public record Referred(String name, Instant joinedAt, String status, Long rewardCents) {}

    public record CreditEntry(String id, long deltaCents, String reason, String note, String orderId, Instant createdAt) {}

    public record ReferralOverview(String code, String shareUrl, String role, long refereeRewardCents, long referrerRewardCents, List<Referred> referred,
            long creditBalanceCents, List<CreditEntry> credits, long earnedCents) {}

    /** GET /me/referrals: my code and link, who joined with it, and (brands) my credit. */
    @Transactional
    public ReferralOverview mine(AuthUser me) {
        if (me.role() == Role.ADMIN) throw new ApiException(HttpStatus.FORBIDDEN, "Referrals are for brands and creators.", "ROLE_NOT_ALLOWED");
        User u = users.get(me.userId());
        String code = referralCodeOf(u);
        boolean brand = me.role() == Role.BRAND;
        long reward = brand ? BRAND_REWARD_CENTS : CREATOR_REWARD_CENTS;
        List<Referred> referred = users.referredBy(u.getId()).stream()
                .map(x -> new Referred(x.getName(), x.getCreatedAt(), x.getReferralRewardedAt() != null ? "REWARDED" : "JOINED", x.getReferralRewardedAt() != null ? reward : null))
                .toList();
        List<CreditEntry> mine = brand ? credits.findByUserIdOrderByCreatedAtDescIdDesc(u.getId()).stream()
                .map(c -> new CreditEntry(c.getPublicId(), c.getDeltaCents(), c.getReason(), c.getNote(), c.getOrderRef(), c.getCreatedAt())).toList() : List.of();
        return new ReferralOverview(code, "/signup?role=" + (brand ? "brand" : "creator") + "&ref=" + code, me.role().name(), brand ? BRAND_WELCOME_CENTS : 0, reward, referred,
                brand ? credits.balanceOf(u.getId()) : 0, mine, referred.stream().filter(r -> "REWARDED".equals(r.status())).count() * reward);
    }

    // ---------- Admin: promo codes ----------

    private static void requireAdmin(AuthUser me) {
        if (me.role() != Role.ADMIN) throw new ApiException(HttpStatus.FORBIDDEN, "Admins only.", "ROLE_NOT_ALLOWED");
    }

    public record PromoDto(String id, String code, String description, String kind, Integer percentBps, Long flatCents, Long maxDiscountCents, Long minOrderCents,
            boolean firstOrderOnly, Integer maxRedemptions, LocalDate validUntil, boolean active, String status, int redemptions, long discountGivenCents, Instant createdAt) {}

    public record PromoList(List<PromoDto> content) {}

    public record PromoInput(String code, String description, String kind, Integer percentBps, Long flatCents, Long maxDiscountCents, Long minOrderCents,
            Boolean firstOrderOnly, Integer maxRedemptions, String validUntil) {}

    private PromoDto toDto(PromoCode p) {
        List<PromoRedemption> used = live(p);
        return new PromoDto(p.getPublicId(), p.getCode(), p.getDescription(), p.getKind(), p.getPercentBps(), p.getFlatCents(), p.getMaxDiscountCents(), p.getMinOrderCents(),
                p.isFirstOrderOnly(), p.getMaxRedemptions(), p.getValidUntil(), p.isActive(), statusOf(p, used.size()), used.size(),
                used.stream().mapToLong(PromoRedemption::getDiscountCents).sum(), p.getCreatedAt());
    }

    /** GET /admin/promo-codes: newest first, with uses and the discount given so far. */
    @Transactional(readOnly = true)
    public PromoList list(AuthUser me) {
        requireAdmin(me);
        return new PromoList(codes.findAllByOrderByCreatedAtDescIdDesc().stream().map(this::toDto).toList());
    }

    private static void positive(FieldCheck c, String field, Number v, long min, String message) {
        if (v != null && v.longValue() < min) c.fail(field, message);
    }

    /** POST /admin/promo-codes. */
    @Transactional
    public PromoDto create(AuthUser me, PromoInput in) {
        requireAdmin(me);
        PromoInput b = in == null ? new PromoInput(null, null, null, null, null, null, null, null, null, null) : in;
        FieldCheck c = new FieldCheck();
        String code = b.code() == null ? null : b.code().trim().toUpperCase(Locale.ROOT);
        c.matches("code", code, PROMO_CODE, "Use 4 to 20 letters and numbers, e.g. DIWALI10.");
        String description = c.text("description", b.description(), 3, 120, "Describe the offer in a few words.", "Use at most 120 characters.");
        String kind = c.oneOf("kind", b.kind(), Set.of("PERCENT", "FLAT"), "Choose a percentage or a flat amount.");
        if (b.percentBps() != null && b.percentBps() < 100) c.fail("percentBps", "At least 1%.");
        else if (b.percentBps() != null && b.percentBps() > 5000) c.fail("percentBps", "At most 50%.");
        positive(c, "flatCents", b.flatCents(), 10_000, "At least ₹100.");
        positive(c, "maxDiscountCents", b.maxDiscountCents(), 10_000, "At least ₹100.");
        positive(c, "minOrderCents", b.minOrderCents(), 0, "Cannot be negative.");
        positive(c, "maxRedemptions", b.maxRedemptions(), 1, "At least 1.");
        LocalDate validUntil = null;
        if (b.validUntil() != null) {
            try {
                validUntil = LocalDate.parse(b.validUntil());
            } catch (DateTimeParseException e) {
                c.fail("validUntil", "Use a date.");
            }
        }
        if (kind != null && !c.has("percentBps") && ("PERCENT".equals(kind) ? b.percentBps() == null : b.flatCents() == null)) c.fail("percentBps", "Enter the discount.");
        c.throwIfAny();
        if (codes.existsByCode(code)) throw ApiException.field(HttpStatus.CONFLICT, "A code with this name already exists.", "PROMO_CODE_TAKEN", "code", "Already exists.");
        Instant now = clock.instant();
        PromoCode p = new PromoCode();
        p.setPublicId("promo_" + Ulid.next(now.toEpochMilli()).substring(16).toLowerCase(Locale.ROOT));
        p.setCode(code);
        p.setDescription(description);
        p.setKind(kind);
        p.setPercentBps("PERCENT".equals(kind) ? b.percentBps() : null);
        p.setFlatCents("FLAT".equals(kind) ? b.flatCents() : null);
        p.setMaxDiscountCents(b.maxDiscountCents());
        p.setMinOrderCents(b.minOrderCents());
        p.setFirstOrderOnly(Boolean.TRUE.equals(b.firstOrderOnly()));
        p.setMaxRedemptions(b.maxRedemptions());
        p.setValidUntil(validUntil);
        p.setActive(true);
        p.setCreatedBy(me.userId());
        p.setCreatedAt(now);
        codes.save(p);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("code", code);
        after.put("description", description);
        after.put("kind", kind);
        after.put("percentBps", p.getPercentBps());
        after.put("flatCents", p.getFlatCents());
        after.put("maxDiscountCents", p.getMaxDiscountCents());
        after.put("minOrderCents", p.getMinOrderCents());
        after.put("firstOrderOnly", p.isFirstOrderOnly());
        after.put("maxRedemptions", p.getMaxRedemptions());
        after.put("validUntil", b.validUntil());
        audit.record(users.get(me.userId()), "PROMO_CHANGED", "PROMO_CODE", code,
                "Promo " + code + " created: " + describe(kind, p.getPercentBps(), p.getFlatCents(), p.getMaxDiscountCents(), p.isFirstOrderOnly()), null, after);
        return toDto(p);
    }

    /** PATCH /admin/promo-codes/{id}: pause or turn on. */
    @Transactional
    public PromoDto setActive(AuthUser me, String id, Map<String, Object> body) {
        requireAdmin(me);
        PromoCode p = codes.findByPublicId(id == null ? "" : id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such promo code.", "NOT_FOUND"));
        Object active = body == null ? null : body.get("active");
        if (!(active instanceof Boolean on)) throw ApiException.field(HttpStatus.UNPROCESSABLE_CONTENT, "Send active: true or false.", "VALIDATION_FAILED", "active", "Required.");
        boolean before = p.isActive();
        p.setActive(on);
        audit.record(users.get(me.userId()), "PROMO_CHANGED", "PROMO_CODE", p.getCode(), "Promo " + p.getCode() + " " + (on ? "turned on" : "paused"),
                Map.of("active", before), Map.of("active", on));
        return toDto(p);
    }

    // ---------- Demo data ----------

    /** Demo codes and referrals, as in the mock's seed/growth.ts. */
    @Transactional
    public void seedDemo(User maya, User leo, User copperleaf, User theo, User ivy, Instant now) {
        seedCode("WELCOME500", "New brands: ₹500 off the first booking", "FLAT", null, 500_00L, null, 2_000_00L, true, null, null, now.minusSeconds(90L * 86_400));
        seedCode("DIWALI10", "Festive season: 10% off, up to ₹2,000", "PERCENT", 1000, null, 2_000_00L, 5_000_00L, false, 500,
                LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(40), now.minusSeconds(6L * 86_400));
        seedCode("MONSOON15", "Monsoon sale: 15% off, up to ₹3,000", "PERCENT", 1500, null, 3_000_00L, null, false, null,
                LocalDate.ofInstant(now, ZoneOffset.UTC).minusDays(12), now.minusSeconds(70L * 86_400));
        // Maya invited Copperleaf (rewarded: ₹1,000 credit) and Theo (₹500 welcome credit); Leo invited Ivy (not rewarded yet).
        maya.setReferralCode("MAYA7K2Q");
        leo.setReferralCode("LEO4XR8M");
        Instant rewarded = now.minusSeconds(20L * 86_400);
        if (copperleaf != null) {
            copperleaf.setReferredBy(maya.getId());
            copperleaf.setReferralRewardedAt(rewarded);
            Credit c = new Credit();
            c.setPublicId(Ulid.next(rewarded.toEpochMilli()));
            c.setUserId(maya.getId());
            c.setDeltaCents(BRAND_REWARD_CENTS);
            c.setReason("REFERRAL_REWARD");
            c.setNote("Copperleaf Candles completed their first order");
            c.setCreatedAt(rewarded);
            credits.save(c);
        }
        theo.setReferredBy(maya.getId());
        Credit w = new Credit();
        w.setPublicId(Ulid.next(theo.getCreatedAt().toEpochMilli()));
        w.setUserId(theo.getId());
        w.setDeltaCents(BRAND_WELCOME_CENTS);
        w.setReason("REFERRAL_WELCOME");
        w.setNote("Welcome credit — invited by Maya");
        w.setCreatedAt(theo.getCreatedAt());
        credits.save(w);
        ivy.setReferredBy(leo.getId());
    }

    private void seedCode(String code, String description, String kind, Integer percentBps, Long flatCents, Long maxDiscountCents, Long minOrderCents, boolean firstOrderOnly,
            Integer maxRedemptions, LocalDate validUntil, Instant createdAt) {
        PromoCode p = new PromoCode();
        p.setPublicId("promo_" + code.toLowerCase(Locale.ROOT));
        p.setCode(code);
        p.setDescription(description);
        p.setKind(kind);
        p.setPercentBps(percentBps);
        p.setFlatCents(flatCents);
        p.setMaxDiscountCents(maxDiscountCents);
        p.setMinOrderCents(minOrderCents);
        p.setFirstOrderOnly(firstOrderOnly);
        p.setMaxRedemptions(maxRedemptions);
        p.setValidUntil(validUntil);
        p.setActive(true);
        p.setCreatedAt(createdAt);
        codes.save(p);
    }
}
