package com.webinger.collab.plan.service;

import com.webinger.collab.brand.service.BrandService;
import com.webinger.collab.chat.service.ChatService;
import com.webinger.collab.chat.service.ChatService.InquiryAllowance;
import com.webinger.collab.common.Rupees;
import com.webinger.collab.common.Ulid;
import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.common.web.FieldCheck;
import com.webinger.collab.ledger.service.LedgerLines;
import com.webinger.collab.ledger.service.LedgerService;
import com.webinger.collab.notification.service.NotificationService;
import com.webinger.collab.order.service.FeeService;
import com.webinger.collab.order.service.IdempotencyService;
import com.webinger.collab.order.service.Money;
import com.webinger.collab.payment.service.PaymentService;
import com.webinger.collab.payment.service.PaymentService.PaymentProof;
import com.webinger.collab.plan.domain.Subscription;
import com.webinger.collab.plan.domain.SubscriptionInvoice;
import com.webinger.collab.plan.repository.SubscriptionInvoiceRepository;
import com.webinger.collab.plan.repository.SubscriptionRepository;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.domain.Role;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.service.UserService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Brand plans and subscriptions (FR-66, contract v3.2), ported from the mock's handlers/plans.ts. Fees per plan come
 * from fee_configs (FR-83); prices, limits and features from {@link FeeService#PLANS}. Stands in for Razorpay
 * Subscriptions: the first charge and upgrades are paid in Checkout; renewals charge the saved method.
 *
 * <p>Money: each charge is one ledger transaction BRAND_CHARGE → PLATFORM_REVENUE (plan price) + GST_PAYABLE (18%
 * GST), referenced as {@code sub_<invoiceId>}. No proration in the MVP: an upgrade starts a new period today; a lower
 * plan, a switch from yearly to monthly, or a cancellation takes effect at the end of the period.
 */
@Service
public class PlanService {
    private static final List<String> ORDER = List.of("FREE", "PRO", "PREMIUM");
    private static final Set<String> CYCLES = Set.of("MONTHLY", "YEARLY");

    private final SubscriptionRepository subscriptions;
    private final SubscriptionInvoiceRepository invoices;
    private final BrandService brands;
    private final FeeService fees;
    private final ChatService chat;
    private final PaymentService payments;
    private final LedgerService ledger;
    private final NotificationService notifications;
    private final IdempotencyService idempotency;
    private final UserService users;
    private final Clock clock;

    public PlanService(SubscriptionRepository subscriptions, SubscriptionInvoiceRepository invoices, BrandService brands, FeeService fees, ChatService chat,
            PaymentService payments, LedgerService ledger, NotificationService notifications, IdempotencyService idempotency, UserService users, Clock clock) {
        this.subscriptions = subscriptions;
        this.invoices = invoices;
        this.brands = brands;
        this.fees = fees;
        this.chat = chat;
        this.payments = payments;
        this.ledger = ledger;
        this.notifications = notifications;
        this.idempotency = idempotency;
        this.users = users;
        this.clock = clock;
    }

    public record SubscriptionRequest(String plan, String cycle, PaymentProof payment) {}

    public record InvoiceDto(String id, String number, String plan, String cycle, Instant periodStart, Instant periodEnd, long priceCents, long gstCents, long totalCents,
            boolean intraState, String methodLabel, String kind, Instant createdAt) {}

    public record SubscriptionView(String plan, String cycle, String status, Instant currentPeriodStart, Instant currentPeriodEnd, boolean cancelAtPeriodEnd, String nextPlan,
            String nextCycle, Long renewalCents, String methodLabel, int brandFeeBps, InquiryAllowance inquiries, List<InvoiceDto> invoices) {}

    // ---------- Catalogue ----------

    static FeeService.Plan info(String plan) {
        return FeeService.PLANS.stream().filter(p -> p.plan().equals(plan)).findFirst().orElseThrow();
    }

    /** Price excluding GST, in paise. Yearly is ten months. */
    public static long priceCents(String plan, String cycle) {
        FeeService.Plan p = info(plan);
        return "YEARLY".equals(cycle) ? p.yearlyCents() : p.monthlyCents();
    }

    static long gstOn(long cents) {
        return Money.applyBps(cents, Money.GST_BPS);
    }

    private static int rank(String plan) {
        return ORDER.indexOf(plan);
    }

    static Instant addPeriod(Instant from, String cycle) {
        ZonedDateTime z = from.atZone(ZoneOffset.UTC);
        return ("YEARLY".equals(cycle) ? z.plusYears(1) : z.plusMonths(1)).toInstant();
    }

    /** Indian financial year label (April to March), e.g. 2026-27. */
    static String financialYear(Instant at) {
        ZonedDateTime z = at.atZone(ZoneOffset.UTC);
        int y = z.getMonthValue() >= 4 ? z.getYear() : z.getYear() - 1;
        return y + "-" + String.format("%02d", (y + 1) % 100);
    }

    private static String pct(int bps) {
        return bps % 100 == 0 ? String.valueOf(bps / 100) : String.valueOf(bps / 100.0);
    }

    private static void requireBrand(AuthUser me) {
        if (me.role() != Role.BRAND) throw new ApiException(HttpStatus.FORBIDDEN, "Plans are for brand accounts.", "ROLE_NOT_ALLOWED");
    }

    private String planOf(Long brandUserId) {
        String p = brands.infoOf(brandUserId).plan();
        return p == null ? "FREE" : p;
    }

    // ---------- Charging ----------

    /** One plan period: the invoice, its ledger transaction (audited as a money movement). */
    private SubscriptionInvoice charge(User actor, Long brandUserId, String plan, String cycle, String kind, String methodLabel, Instant start) {
        long price = priceCents(plan, cycle);
        long gst = gstOn(price);
        String state = brands.infoOf(brandUserId).state();
        SubscriptionInvoice inv = new SubscriptionInvoice();
        inv.setPublicId("sinv_" + Ulid.next(start.toEpochMilli()).substring(14).toLowerCase(Locale.ROOT));
        inv.setNumber("WC/" + financialYear(start) + "/S" + String.format("%04d", invoices.count() + 1));
        inv.setBrandUserId(brandUserId);
        inv.setPlan(plan);
        inv.setCycle(cycle);
        inv.setPeriodStart(start);
        inv.setPeriodEnd(addPeriod(start, cycle));
        inv.setPriceCents(price);
        inv.setGstCents(gst);
        inv.setIntraState(state == null || state.equals(Money.PLATFORM_STATE));
        inv.setMethodLabel(methodLabel);
        inv.setKind(kind);
        inv.setCreatedAt(start);
        invoices.saveAndFlush(inv);
        ledger.post("sub_" + inv.getPublicId(), info(plan).name() + " plan (" + cycle.toLowerCase(Locale.ROOT) + ")", LedgerLines.subscription(price, gst), null, actor, start);
        return inv;
    }

    private static InvoiceDto toInvoice(SubscriptionInvoice i) {
        return new InvoiceDto(i.getPublicId(), i.getNumber(), i.getPlan(), i.getCycle(), i.getPeriodStart(), i.getPeriodEnd(), i.getPriceCents(), i.getGstCents(),
                i.getPriceCents() + i.getGstCents(), i.isIntraState(), i.getMethodLabel(), i.getKind(), i.getCreatedAt());
    }

    private SubscriptionView view(Long brandUserId) {
        Subscription s = subscriptions.findByBrandUserId(brandUserId).orElse(null);
        String plan = planOf(brandUserId);
        String nextPlan = s != null && !s.isCancelAtPeriodEnd() ? (s.getNextPlan() != null ? s.getNextPlan() : s.getPlan()) : null;
        String nextCycle = s != null && !s.isCancelAtPeriodEnd() ? (s.getNextCycle() != null ? s.getNextCycle() : s.getCycle()) : null;
        Long renewal = nextPlan != null && nextCycle != null ? priceCents(nextPlan, nextCycle) : null;
        return new SubscriptionView(plan, s == null ? null : s.getCycle(), s == null ? "FREE" : s.isCancelAtPeriodEnd() ? "CANCELLING" : "ACTIVE",
                s == null ? null : s.getPeriodStart(), s == null ? null : s.getPeriodEnd(), s != null && s.isCancelAtPeriodEnd(),
                s != null && s.getNextPlan() != null && !s.getNextPlan().equals(s.getPlan()) ? s.getNextPlan() : null,
                s != null && s.getNextCycle() != null && !s.getNextCycle().equals(s.getCycle()) ? s.getNextCycle() : null,
                renewal == null ? null : renewal + gstOn(renewal), s == null ? null : s.getMethodLabel(), fees.ratesFor(plan).brandFeeBps(),
                chat.inquiryAllowanceOf(brandUserId), invoices.findByBrandUserIdOrderByCreatedAtDescIdDesc(brandUserId).stream().map(PlanService::toInvoice).toList());
    }

    // ---------- The brand's plan page ----------

    /** GET /brands/me/subscription. */
    @Transactional(readOnly = true)
    public SubscriptionView mine(AuthUser me) {
        requireBrand(me);
        return view(me.userId());
    }

    /** POST /brands/me/subscription (Idempotency-Key): subscribe, upgrade (paid now), or schedule a lower plan or cycle. */
    @Transactional
    public SubscriptionView change(AuthUser me, String key, SubscriptionRequest in) {
        requireBrand(me);
        idempotency.once(me, key, "POST", "/brands/me/subscription", 200, () -> {
            apply(me, in == null ? new SubscriptionRequest(null, null, null) : in);
            return "sub";
        });
        return view(me.userId());
    }

    private void apply(AuthUser me, SubscriptionRequest body) {
        FieldCheck c = new FieldCheck();
        String plan = c.oneOf("plan", body.plan(), Set.copyOf(ORDER), "Choose a plan.");
        String cycle = c.oneOf("cycle", body.cycle(), CYCLES, "Choose monthly or yearly billing.");
        c.throwIfAny();
        if ("FREE".equals(plan)) {
            throw ApiException.field(HttpStatus.UNPROCESSABLE_CONTENT, "To go back to Free, cancel your plan; it stays active until the period ends.", "USE_CANCEL", "plan",
                    "Cancel instead.");
        }
        Subscription s = subscriptions.findByBrandUserId(me.userId()).orElse(null);
        String current = planOf(me.userId());
        Instant now = clock.instant();

        // A lower plan, or monthly instead of yearly, waits for the end of the period (nothing is charged now).
        boolean lower = s != null && (rank(plan) < rank(current) || (plan.equals(current) && "MONTHLY".equals(cycle) && "YEARLY".equals(s.getCycle())));
        if (lower) {
            s.setNextPlan(plan);
            s.setNextCycle(cycle);
            s.setCancelAtPeriodEnd(false);
            s.setUpdatedAt(now);
            return;
        }
        if (s != null && plan.equals(current) && cycle.equals(s.getCycle())) {
            if (!s.isCancelAtPeriodEnd() && s.getNextPlan() == null && s.getNextCycle() == null) {
                throw new ApiException(HttpStatus.CONFLICT, "You are already on " + info(current).name() + " (" + cycle.toLowerCase(Locale.ROOT) + ").", "ALREADY_ON_PLAN");
            }
            clearScheduled(s, now);
            return;
        }

        // New subscription or upgrade: paid now, a new period from today.
        User user = users.get(me.userId());
        if (!user.isEmailVerified()) throw new ApiException(HttpStatus.FORBIDDEN, "Verify your email before subscribing.", "EMAIL_NOT_VERIFIED");
        long price = priceCents(plan, cycle);
        PaymentService.Verified paid = payments.verify(me, body.payment(), price + gstOn(price), "SUBSCRIPTION");
        SubscriptionInvoice inv = charge(user, me.userId(), plan, cycle, s == null ? "NEW" : "UPGRADE", paid.methodLabel(), now);
        payments.markUsed(paid, inv.getPublicId());
        if (s == null) {
            s = new Subscription();
            s.setBrandUserId(me.userId());
            s.setCreatedAt(now);
        }
        s.setPlan(plan);
        s.setCycle(cycle);
        s.setPeriodStart(inv.getPeriodStart());
        s.setPeriodEnd(inv.getPeriodEnd());
        s.setCancelAtPeriodEnd(false);
        s.setNextPlan(null);
        s.setNextCycle(null);
        s.setMethodLabel(paid.methodLabel());
        s.setUpdatedAt(now);
        subscriptions.save(s);
        brands.setPlan(me.userId(), plan);
        notifications.deliver(me.userId(), "PLAN_CHANGED", "You're on " + info(plan).name(),
                "Service fee on new orders is now " + pct(fees.ratesFor(plan).brandFeeBps()) + "%. Invoice " + inv.getNumber() + ".", "/brand/plan", "ACCOUNT");
    }

    private static void clearScheduled(Subscription s, Instant now) {
        s.setCancelAtPeriodEnd(false);
        s.setNextPlan(null);
        s.setNextCycle(null);
        s.setUpdatedAt(now);
    }

    /** POST /brands/me/subscription/cancel: the plan ends at the period end (back to Free). */
    @Transactional
    public SubscriptionView cancel(AuthUser me) {
        requireBrand(me);
        Subscription s = subscriptions.findByBrandUserId(me.userId())
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "You are on the Free plan.", "NO_SUBSCRIPTION"));
        if (s.isCancelAtPeriodEnd()) throw new ApiException(HttpStatus.CONFLICT, "Your plan is already set to end.", "ALREADY_CANCELLING");
        s.setCancelAtPeriodEnd(true);
        s.setNextPlan(null);
        s.setNextCycle(null);
        s.setUpdatedAt(clock.instant());
        return view(me.userId());
    }

    /** POST /brands/me/subscription/resume: undo a cancellation or a scheduled change. */
    @Transactional
    public SubscriptionView resume(AuthUser me) {
        requireBrand(me);
        Subscription s = subscriptions.findByBrandUserId(me.userId()).orElse(null);
        if (s == null || (!s.isCancelAtPeriodEnd() && s.getNextPlan() == null && s.getNextCycle() == null)) {
            throw new ApiException(HttpStatus.CONFLICT, "There is nothing to undo.", "NOTHING_TO_RESUME");
        }
        clearScheduled(s, clock.instant());
        return view(me.userId());
    }

    // ---------- Scheduled job ----------

    /**
     * At the end of each period: end cancelled plans (back to Free), or renew — switching to a scheduled lower plan or
     * cycle — and charge the saved method. Catches up on missed periods (at most 36 per run). Returns the number of changes.
     */
    @Transactional
    public int runRenewals() {
        Instant now = clock.instant();
        int changed = 0;
        for (Subscription s : subscriptions.findByPeriodEndLessThanEqual(now)) {
            int guard = 0;
            while (!s.getPeriodEnd().isAfter(now) && guard++ < 36) {
                changed++;
                if (s.isCancelAtPeriodEnd()) {
                    String ended = s.getPlan();
                    subscriptions.delete(s);
                    brands.setPlan(s.getBrandUserId(), "FREE");
                    notifications.deliver(s.getBrandUserId(), "PLAN_CHANGED", "You are back on the Free plan", "Your " + info(ended).name()
                            + " plan ended. The service fee on new orders is " + pct(fees.ratesFor("FREE").brandFeeBps()) + "% again.", "/brand/plan", "ACCOUNT");
                    break;
                }
                String plan = s.getNextPlan() != null ? s.getNextPlan() : s.getPlan();
                String cycle = s.getNextCycle() != null ? s.getNextCycle() : s.getCycle();
                SubscriptionInvoice inv = charge(null, s.getBrandUserId(), plan, cycle, "RENEWAL", s.getMethodLabel(), s.getPeriodEnd());
                s.setPlan(plan);
                s.setCycle(cycle);
                s.setPeriodStart(inv.getPeriodStart());
                s.setPeriodEnd(inv.getPeriodEnd());
                s.setNextPlan(null);
                s.setNextCycle(null);
                s.setUpdatedAt(now);
                brands.setPlan(s.getBrandUserId(), plan);
                notifications.deliver(s.getBrandUserId(), "PLAN_CHANGED", info(plan).name() + " plan renewed",
                        "Charged " + Rupees.format(inv.getPriceCents() + inv.getGstCents()) + " to " + s.getMethodLabel() + ". Invoice " + inv.getNumber() + ".", "/brand/plan",
                        "ACCOUNT");
            }
        }
        return changed;
    }

    /** Every plan invoice (admin finance reconciliation, v3.4). */
    @Transactional(readOnly = true)
    public List<InvoiceDto> allInvoices() {
        return invoices.findAll().stream().map(PlanService::toInvoice).toList();
    }

    // ---------- Demo data ----------

    /** A paid plan started `periods` periods ago (demo seed, as in the mock's seed/growth.ts): invoices, ledger, subscription. */
    @Transactional
    public void seedSubscription(Long brandUserId, String plan, String cycle, Instant firstStart, int periods, String methodLabel) {
        Instant start = firstStart;
        SubscriptionInvoice last = null;
        for (int i = 0; i < periods; i++) {
            last = charge(null, brandUserId, plan, cycle, i == 0 ? "NEW" : "RENEWAL", methodLabel, start);
            start = last.getPeriodEnd();
        }
        Subscription s = new Subscription();
        s.setBrandUserId(brandUserId);
        s.setPlan(plan);
        s.setCycle(cycle);
        s.setPeriodStart(last.getPeriodStart());
        s.setPeriodEnd(last.getPeriodEnd());
        s.setCancelAtPeriodEnd(false);
        s.setMethodLabel(methodLabel);
        s.setCreatedAt(firstStart);
        s.setUpdatedAt(firstStart);
        subscriptions.save(s);
        brands.setPlan(brandUserId, plan);
    }
}
