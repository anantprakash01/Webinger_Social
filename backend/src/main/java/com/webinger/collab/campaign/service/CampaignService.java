package com.webinger.collab.campaign.service;

import com.webinger.collab.brand.service.BrandService;
import com.webinger.collab.brand.service.BrandService.BrandInfo;
import com.webinger.collab.campaign.domain.Campaign;
import com.webinger.collab.campaign.domain.CampaignApplication;
import com.webinger.collab.campaign.domain.CampaignInvite;
import com.webinger.collab.campaign.repository.CampaignApplicationRepository;
import com.webinger.collab.campaign.repository.CampaignInviteRepository;
import com.webinger.collab.campaign.repository.CampaignRepository;
import com.webinger.collab.common.Catalog;
import com.webinger.collab.common.Ulid;
import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.common.web.FieldCheck;
import com.webinger.collab.creator.domain.CreatorProfile;
import com.webinger.collab.creator.service.CreatorSearchService;
import com.webinger.collab.creator.service.CreatorService;
import com.webinger.collab.creator.web.CreatorDtos.CreatorCardDto;
import com.webinger.collab.creator.web.CreatorDtos.ReachDto;
import com.webinger.collab.creator.web.CreatorDtos.SocialAccountDto;
import com.webinger.collab.notification.service.NotificationService;
import com.webinger.collab.order.service.IdempotencyService;
import com.webinger.collab.order.service.Money;
import com.webinger.collab.order.service.OrderLookup;
import com.webinger.collab.order.service.OrderService;
import com.webinger.collab.order.web.OrderDtos.Created;
import com.webinger.collab.payment.service.PaymentService.PaymentProof;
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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Campaigns (FR-40 – FR-43), ported from the mock's handlers/campaigns.ts and the invite part of handlers/retention.ts.
 * Brands post campaigns; approved creators apply with a pitch and a price; accepting an application places an order
 * through the same checkout as packages (FR-42); brands can invite creators to apply (FR-43).
 */
@Service
public class CampaignService {
    public static final int MAX_DEADLINE_DAYS = 180;

    private final CampaignRepository campaigns;
    private final CampaignApplicationRepository applications;
    private final CampaignInviteRepository invites;
    private final CreatorService creators;
    private final CreatorSearchService search;
    private final BrandService brands;
    private final UserService users;
    private final OrderService orders;
    private final OrderLookup orderLookup;
    private final IdempotencyService idempotency;
    private final NotificationService notifications;
    private final Clock clock;

    public CampaignService(CampaignRepository campaigns, CampaignApplicationRepository applications, CampaignInviteRepository invites, CreatorService creators,
            CreatorSearchService search, BrandService brands, UserService users, OrderService orders, OrderLookup orderLookup, IdempotencyService idempotency,
            NotificationService notifications, Clock clock) {
        this.campaigns = campaigns;
        this.applications = applications;
        this.invites = invites;
        this.creators = creators;
        this.search = search;
        this.brands = brands;
        this.users = users;
        this.orders = orders;
        this.orderLookup = orderLookup;
        this.idempotency = idempotency;
        this.notifications = notifications;
        this.clock = clock;
    }

    // ---------- DTOs (contract shapes) ----------

    public record Party(String name, String photoUrl, String username) {}

    public record ApplicationDto(String id, String campaignId, Party creator, ReachDto reach, Double ratingAvg, int ratingCount, String pitch, long priceCents,
            String currency, int deliveryDays, String status, String orderId, Instant createdAt) {}

    public record InviteDto(String id, String campaignId, String campaignTitle, Party creator, String message, String status, Instant createdAt) {}

    public record BrandRating(Double ratingAvg, int ratingCount) {}

    public record Summary(String id, Party brand, String title, List<String> platforms, List<String> niches, long budgetPerCreatorCents, String currency, LocalDate deadline,
            String status, boolean open, int applicationCount, ApplicationDto myApplication, InviteDto myInvite, BrandRating brandRating, String brandPlan,
            Instant createdAt) {}

    public record Detail(String id, Party brand, String title, List<String> platforms, List<String> niches, long budgetPerCreatorCents, String currency,
            LocalDate deadline, String status, boolean open, int applicationCount, ApplicationDto myApplication, InviteDto myInvite, BrandRating brandRating,
            String brandPlan, Instant createdAt, String brief, List<String> deliverables, List<ApplicationDto> applications, List<InviteDto> invites) {}

    public record Page(List<Summary> content, int page, int size, long totalElements, int totalPages) {}

    public record CampaignInput(String title, String brief, List<String> platforms, List<String> niches, List<String> deliverables, Long budgetPerCreatorCents,
            String deadline) {}

    public record ApplicationInput(String pitch, Long priceCents, Integer deliveryDays) {}

    public record AcceptInput(String note, PaymentProof payment) {}

    public record ReasonInput(String reason) {}

    public record InviteInput(String username, String message) {}

    // ---------- Helpers ----------

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private Party brandParty(Long brandUserId, Map<Long, BrandInfo> info) {
        BrandInfo b = info.get(brandUserId);
        String name = b != null && b.companyName() != null ? b.companyName() : users.get(brandUserId).getName();
        return new Party(name, b == null ? null : b.logoUrl(), null);
    }

    private static Party creatorParty(CreatorProfile p) {
        return p == null ? new Party("Creator", null, null) : new Party(p.getDisplayName(), p.getPhotoUrl(), p.getUsername());
    }

    /** What a page of campaigns needs, loaded in a few queries. */
    private final class View {
        final AuthUser viewer;
        final LocalDate today = today();
        final Map<Long, BrandInfo> brandInfo;
        final Map<Long, OrderLookup.BrandRating> ratings;
        final Map<Long, List<CampaignApplication>> appsByCampaign;
        final Map<Long, CampaignInvite> myInvites = new HashMap<>();
        final Map<Long, CreatorProfile> creatorProfiles;
        final Map<Long, CreatorCardDto> cards;
        final Map<Long, Campaign> campaignsById;

        View(AuthUser viewer, List<Campaign> list) {
            this.viewer = viewer;
            Set<Long> brandIds = list.stream().map(Campaign::getBrandUserId).collect(Collectors.toSet());
            brandInfo = brands.infoOf(brandIds);
            ratings = orderLookup.brandRatings(brandIds);
            List<Long> ids = list.stream().map(Campaign::getId).toList();
            appsByCampaign = ids.isEmpty() ? Map.of() : applications.findByCampaignIdIn(ids).stream().collect(Collectors.groupingBy(CampaignApplication::getCampaignId));
            if (viewer.role() == Role.CREATOR) invites.findByCreatorUserId(viewer.userId()).forEach(i -> myInvites.put(i.getCampaignId(), i));
            Set<Long> people = new HashSet<>();
            appsByCampaign.values().forEach(l -> l.forEach(a -> people.add(a.getCreatorUserId())));
            myInvites.values().forEach(i -> people.add(i.getCreatorUserId()));
            if (viewer.role() == Role.CREATOR) people.add(viewer.userId());
            creatorProfiles = new HashMap<>(creators.profilesOfUsers(people));
            cards = search.cardsOfUsers(people);
            campaignsById = list.stream().collect(Collectors.toMap(Campaign::getId, c -> c));
        }

        ApplicationDto application(CampaignApplication a, Campaign c) {
            CreatorCardDto card = cards.get(a.getCreatorUserId());
            return new ApplicationDto(a.getPublicId(), c.getPublicId(), creatorParty(creatorProfiles.get(a.getCreatorUserId())), card == null ? null : card.reach(),
                    card == null ? null : card.ratingAvg(), card == null ? 0 : card.ratingCount(), a.getPitch(), a.getPriceCents(), Catalog.CURRENCY, a.getDeliveryDays(),
                    a.getStatus(), a.getOrderPublicId(), a.getCreatedAt());
        }

        InviteDto invite(CampaignInvite i, Campaign c) {
            boolean applied = appsByCampaign.getOrDefault(c.getId(), List.of()).stream()
                    .anyMatch(a -> a.getCreatorUserId().equals(i.getCreatorUserId()) && !"WITHDRAWN".equals(a.getStatus()));
            return new InviteDto(i.getPublicId(), c.getPublicId(), c.getTitle(), creatorParty(creatorProfiles.get(i.getCreatorUserId())), i.getMessage(),
                    applied ? "APPLIED" : i.getStatus(), i.getCreatedAt());
        }

        Summary summary(Campaign c) {
            List<CampaignApplication> apps = appsByCampaign.getOrDefault(c.getId(), List.of());
            CampaignApplication mine = viewer.role() == Role.CREATOR ? apps.stream().filter(a -> a.getCreatorUserId().equals(viewer.userId())).findFirst().orElse(null) : null;
            CampaignInvite inv = viewer.role() == Role.CREATOR ? myInvites.get(c.getId()) : null;
            OrderLookup.BrandRating r = ratings.getOrDefault(c.getBrandUserId(), OrderLookup.BrandRating.NONE);
            BrandInfo b = brandInfo.get(c.getBrandUserId());
            int count = viewer.userId().equals(c.getBrandUserId()) ? (int) apps.stream().filter(a -> !"WITHDRAWN".equals(a.getStatus())).count() : 0;
            return new Summary(c.getPublicId(), brandParty(c.getBrandUserId(), brandInfo), c.getTitle(), List.copyOf(c.getPlatforms()), List.copyOf(c.getNiches()),
                    c.getBudgetPerCreatorCents(), Catalog.CURRENCY, c.getDeadline(), c.getStatus(), c.isOpenOn(today), count, mine == null ? null : application(mine, c),
                    inv == null ? null : invite(inv, c), new BrandRating(r.ratingAvg(), r.ratingCount()), b == null ? "FREE" : b.plan(), c.getCreatedAt());
        }

        Detail detail(Campaign c) {
            Summary s = summary(c);
            boolean owner = viewer.userId().equals(c.getBrandUserId()) || viewer.role() == Role.ADMIN;
            List<ApplicationDto> apps = !owner ? List.of()
                    : appsByCampaign.getOrDefault(c.getId(), List.of()).stream().filter(a -> !"WITHDRAWN".equals(a.getStatus()))
                            .sorted(Comparator.comparing((CampaignApplication a) -> !"PENDING".equals(a.getStatus()))
                                    .thenComparing(Comparator.comparing(CampaignApplication::getCreatedAt).reversed()))
                            .map(a -> application(a, c)).toList();
            List<InviteDto> invs = !owner ? List.of() : invites.findByCampaignIdOrderByCreatedAtDesc(c.getId()).stream().map(i -> {
                creatorProfiles.putIfAbsent(i.getCreatorUserId(), creators.profilesOfUsers(List.of(i.getCreatorUserId())).get(i.getCreatorUserId()));
                return invite(i, c);
            }).toList();
            return new Detail(s.id(), s.brand(), s.title(), s.platforms(), s.niches(), s.budgetPerCreatorCents(), s.currency(), s.deadline(), s.status(), s.open(),
                    s.applicationCount(), s.myApplication(), s.myInvite(), s.brandRating(), s.brandPlan(), s.createdAt(), c.getBrief(), List.copyOf(c.getDeliverables()), apps,
                    invs);
        }
    }

    private Detail detailOf(AuthUser me, Campaign c) {
        return new View(me, List.of(c)).detail(c);
    }

    /** Brands see their own campaigns; creators see open ones and ones they applied to; others 404. */
    private Campaign visible(AuthUser me, String id) {
        Campaign c = campaigns.findByPublicId(id == null ? "" : id).orElse(null);
        boolean ok = c != null && (me.role() == Role.ADMIN || (me.role() == Role.BRAND && c.getBrandUserId().equals(me.userId()))
                || (me.role() == Role.CREATOR && (c.isOpenOn(today()) || applications.findByCampaignIdAndCreatorUserId(c.getId(), me.userId()).isPresent())));
        if (!ok) throw new ApiException(HttpStatus.NOT_FOUND, "No such campaign.", "CAMPAIGN_NOT_FOUND");
        return c;
    }

    private void notify(Long userId, String type, String title, String body, String link) {
        notifications.deliver(userId, type, title, body, link, "CAMPAIGNS");
    }

    private static int parseIntOr(String s, int fallback) {
        try {
            return s == null ? fallback : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ---------- Campaigns (FR-40) ----------

    @Transactional(readOnly = true)
    public Page list(AuthUser me, Map<String, String> q) {
        String platform = q.get("platform");
        String niche = q.get("niche");
        int page = Math.max(0, parseIntOr(q.get("page"), 0));
        int size = Math.min(50, Math.max(1, parseIntOr(q.get("size"), 20)));
        LocalDate today = today();
        List<Campaign> rows;
        if (me.role() == Role.BRAND) rows = campaigns.findByBrandUserIdOrderByCreatedAtDesc(me.userId());
        else if (me.role() == Role.CREATOR && "true".equals(q.get("applied"))) {
            Set<Long> ids = applications.findByCreatorUserId(me.userId()).stream().filter(a -> !"WITHDRAWN".equals(a.getStatus())).map(CampaignApplication::getCampaignId)
                    .collect(Collectors.toSet());
            rows = ids.isEmpty() ? List.of() : campaigns.findByIdInOrderByCreatedAtDesc(ids);
        } else if (me.role() == Role.CREATOR && "true".equals(q.get("invited"))) {
            Set<Long> ids = invites.findByCreatorUserId(me.userId()).stream().filter(i -> "INVITED".equals(i.getStatus())).map(CampaignInvite::getCampaignId)
                    .collect(Collectors.toSet());
            rows = ids.isEmpty() ? List.of() : campaigns.findByIdInOrderByCreatedAtDesc(ids).stream().filter(c -> c.isOpenOn(today)).toList();
        } else if (me.role() == Role.CREATOR) rows = campaigns.findByStatusOrderByCreatedAtDesc("OPEN").stream().filter(c -> c.isOpenOn(today)).toList();
        else rows = campaigns.findAll().stream().sorted(Comparator.comparing(Campaign::getCreatedAt).reversed()).toList();
        List<Campaign> filtered = rows.stream().filter(c -> (platform == null || platform.isBlank() || c.getPlatforms().contains(platform))
                && (niche == null || niche.isBlank() || c.getNiches().contains(niche))).toList();
        int from = Math.min(page * size, filtered.size());
        List<Campaign> slice = filtered.subList(from, Math.min(from + size, filtered.size()));
        View view = new View(me, slice);
        return new Page(slice.stream().map(view::summary).toList(), page, size, filtered.size(), (filtered.size() + size - 1) / size);
    }

    @Transactional
    public Detail create(AuthUser me, CampaignInput in) {
        if (me.role() != Role.BRAND) throw new ApiException(HttpStatus.FORBIDDEN, "Only brand accounts can post campaigns.", "ROLE_NOT_ALLOWED");
        if (!users.get(me.userId()).isEmailVerified()) throw new ApiException(HttpStatus.FORBIDDEN, "Verify your email before posting campaigns.", "EMAIL_NOT_VERIFIED");
        FieldCheck c = new FieldCheck();
        String title = c.text("title", in.title(), 5, 100, "Give the campaign a title (at least 5 characters).", "Use at most 100 characters.");
        String brief = c.text("brief", in.brief(), 30, 4000, "Describe the campaign in at least 30 characters.", "Use at most 4000 characters.");
        List<String> platforms = in.platforms() == null ? List.of() : in.platforms();
        if (platforms.isEmpty()) c.fail("platforms", "Choose at least one platform.");
        else if (!Catalog.PLATFORMS.containsAll(platforms)) c.fail("platforms", "Choose platforms from the list.");
        else if (new HashSet<>(platforms).size() != platforms.size()) c.fail("platforms", "Each platform only once.");
        List<String> niches = in.niches() == null ? List.of() : in.niches();
        if (niches.isEmpty()) c.fail("niches", "Choose at least one niche.");
        else if (!Catalog.NICHES.keySet().containsAll(niches)) c.fail("niches", "Choose niches from the list.");
        else if (niches.size() > 3) c.fail("niches", "Choose up to 3 niches.");
        else if (new HashSet<>(niches).size() != niches.size()) c.fail("niches", "Each niche only once.");
        List<String> deliverables = new ArrayList<>();
        if (in.deliverables() == null || in.deliverables().isEmpty()) c.fail("deliverables", "List at least one deliverable.");
        else {
            if (in.deliverables().size() > 10) c.fail("deliverables", "List up to 10 deliverables.");
            for (int i = 0; i < in.deliverables().size(); i++)
                deliverables.add(c.text("deliverables." + i, in.deliverables().get(i), 2, 120, "Too short.", "Use at most 120 characters."));
        }
        c.whole("budgetPerCreatorCents", in.budgetPerCreatorCents(), Money.MIN_PRICE_CENTS, 500_000_000L, "Enter a budget per creator.", "The minimum is ₹500.",
                "The maximum is ₹50,00,000.");
        LocalDate deadline = null;
        String deadlineMessage = "Choose a date between tomorrow and " + MAX_DEADLINE_DAYS + " days from now.";
        if (in.deadline() == null || !in.deadline().matches("^\\d{4}-\\d{2}-\\d{2}$")) c.fail("deadline", "Choose a date.");
        else {
            try {
                deadline = LocalDate.parse(in.deadline());
                long days = ChronoUnit.DAYS.between(today(), deadline);
                if (days < 1 || days > MAX_DEADLINE_DAYS) c.fail("deadline", deadlineMessage);
            } catch (DateTimeParseException e) {
                c.fail("deadline", deadlineMessage);
            }
        }
        c.throwIfAny();
        Campaign row = new Campaign();
        row.setPublicId(Ulid.next(clock.instant().toEpochMilli()));
        row.setBrandUserId(me.userId());
        row.setTitle(title);
        row.setBrief(brief);
        row.setPlatforms(new ArrayList<>(platforms));
        row.setNiches(new ArrayList<>(niches));
        row.setDeliverables(deliverables);
        row.setBudgetPerCreatorCents(in.budgetPerCreatorCents());
        row.setDeadline(deadline);
        row.setStatus("OPEN");
        row.setCreatedAt(clock.instant());
        campaigns.save(row);
        return detailOf(me, row);
    }

    @Transactional(readOnly = true)
    public Detail get(AuthUser me, String id) {
        return detailOf(me, visible(me, id));
    }

    /** Closing declines the pending applications; orders already placed continue. */
    @Transactional
    public Detail close(AuthUser me, String id) {
        Campaign c = visible(me, id);
        if (!c.getBrandUserId().equals(me.userId())) throw new ApiException(HttpStatus.NOT_FOUND, "No such campaign.", "CAMPAIGN_NOT_FOUND");
        if ("CLOSED".equals(c.getStatus())) throw new ApiException(HttpStatus.CONFLICT, "This campaign is already closed.", "CAMPAIGN_CLOSED");
        Instant now = clock.instant();
        c.setStatus("CLOSED");
        c.setClosedAt(now);
        for (CampaignApplication a : applications.findByCampaignId(c.getId())) {
            if (!"PENDING".equals(a.getStatus())) continue;
            a.setStatus("REJECTED");
            a.setDecidedAt(now);
            notify(a.getCreatorUserId(), "APPLICATION_REJECTED", "“" + c.getTitle() + "” has closed", "The brand closed the campaign before choosing your application.",
                    "/creator/campaigns/" + c.getPublicId());
        }
        return detailOf(me, c);
    }

    // ---------- Applications (FR-41, FR-42) ----------

    @Transactional
    public ApplicationDto apply(AuthUser me, String id, ApplicationInput in) {
        if (me.role() != Role.CREATOR) throw new ApiException(HttpStatus.FORBIDDEN, "Only creators can apply to campaigns.", "ROLE_NOT_ALLOWED");
        CreatorProfile profile = creators.ownProfile(me);
        if (!profile.isApproved()) throw new ApiException(HttpStatus.FORBIDDEN, "Your profile needs to be approved before you can apply.", "CREATOR_NOT_APPROVED");
        Campaign c = visible(me, id);
        if (!c.isOpenOn(today())) throw new ApiException(HttpStatus.CONFLICT, "This campaign is no longer taking applications.", "CAMPAIGN_CLOSED");
        CampaignApplication existing = applications.findByCampaignIdAndCreatorUserId(c.getId(), me.userId()).orElse(null);
        if (existing != null && !"WITHDRAWN".equals(existing.getStatus())) throw new ApiException(HttpStatus.CONFLICT, "You already applied to this campaign.", "ALREADY_APPLIED");
        FieldCheck f = new FieldCheck();
        String pitch = f.text("pitch", in.pitch(), 30, 1000, "Tell the brand why you are a good fit (at least 30 characters).", "Use at most 1000 characters.");
        f.whole("priceCents", in.priceCents(), Money.MIN_PRICE_CENTS, 500_000_000L, "Enter your price.", "The minimum is ₹500.", "The maximum is ₹50,00,000.");
        f.whole("deliveryDays", in.deliveryDays(), 1, 60, "Enter the number of days.", "Delivery must be 1 to 60 days.", "Delivery must be 1 to 60 days.");
        f.throwIfAny();
        Instant now = clock.instant();
        // One application per creator per campaign: a withdrawn one is re-sent.
        CampaignApplication a = existing != null ? existing : new CampaignApplication();
        if (existing == null) {
            a.setPublicId(Ulid.next(now.toEpochMilli()));
            a.setCampaignId(c.getId());
            a.setCreatorUserId(me.userId());
        }
        a.setPitch(pitch);
        a.setPriceCents(in.priceCents());
        a.setDeliveryDays(in.deliveryDays());
        a.setStatus("PENDING");
        a.setOrderPublicId(null);
        a.setCreatedAt(now);
        a.setDecidedAt(null);
        applications.save(a);
        notify(c.getBrandUserId(), "NEW_APPLICATION", "New application for “" + c.getTitle() + "”", profile.getDisplayName() + " applied.", "/brand/campaigns/" + c.getPublicId());
        return new View(me, List.of(c)).application(a, c);
    }

    private record Owned(CampaignApplication a, Campaign c) {}

    private Owned ownApplication(AuthUser me, String id) {
        CampaignApplication a = applications.findByPublicId(id == null ? "" : id).orElse(null);
        Campaign c = a == null ? null : campaigns.findById(a.getCampaignId()).orElse(null);
        boolean allowed = c != null && ((me.role() == Role.BRAND && c.getBrandUserId().equals(me.userId())) || (me.role() == Role.CREATOR && a.getCreatorUserId().equals(me.userId())));
        if (!allowed) throw new ApiException(HttpStatus.NOT_FOUND, "No such application.", "APPLICATION_NOT_FOUND");
        return new Owned(a, c);
    }

    private static void requirePending(CampaignApplication a) {
        if (!"PENDING".equals(a.getStatus()))
            throw new ApiException(HttpStatus.CONFLICT, "This application is already " + a.getStatus().toLowerCase(Locale.ROOT) + ".", "APPLICATION_DECIDED");
    }

    /** FR-42: accepting places an order (payment authorised; the creator still accepts within 72 hours). Idempotent. */
    @Transactional
    public Created accept(AuthUser me, String key, String id, AcceptInput in) {
        String orderId = idempotency.once(me, key, "POST", "/applications/" + id + "/accept", 201, () -> {
            Owned o = ownApplication(me, id);
            if (me.role() != Role.BRAND) throw new ApiException(HttpStatus.FORBIDDEN, "Only the brand can accept an application.", "ROLE_NOT_ALLOWED");
            requirePending(o.a());
            String note = in == null || in.note() == null ? null : in.note().trim();
            if (note != null && note.length() > 2000) throw FieldCheck.invalid("note", "Use at most 2000 characters.");
            CreatorProfile creator = creators.profilesOfUsers(List.of(o.a().getCreatorUserId())).get(o.a().getCreatorUserId());
            if (creator == null || !creator.isApproved()) throw new ApiException(HttpStatus.CONFLICT, "This creator can no longer take orders.", "CREATOR_UNAVAILABLE");
            Campaign c = o.c();
            // The creator's biggest account on one of the campaign's platforms, else the campaign's first platform.
            String platform = creators.socialsOfUser(creator.getUserId()).stream().map(SocialAccountDto::platform).filter(c.getPlatforms()::contains).findFirst()
                    .orElse(c.getPlatforms().getFirst());
            String requirements = note == null || note.isEmpty() ? c.getBrief() : c.getBrief() + "\n\n" + note;
            String placed = orders.placeCampaignOrder(me, creator, c.getId(), c.getTitle(), platform, List.copyOf(c.getDeliverables()), o.a().getPriceCents(),
                    o.a().getDeliveryDays(), requirements, in == null ? null : in.payment());
            o.a().setStatus("ACCEPTED");
            o.a().setOrderPublicId(placed);
            o.a().setDecidedAt(clock.instant());
            notify(creator.getUserId(), "APPLICATION_ACCEPTED", brandParty(c.getBrandUserId(), brands.infoOf(List.of(c.getBrandUserId()))).name() + " chose you for “" + c.getTitle() + "”",
                    "An order is waiting for you to accept within 72 hours.", "/creator/orders/" + placed);
            return placed;
        });
        return orders.created(orderId);
    }

    @Transactional
    public ApplicationDto reject(AuthUser me, String id, ReasonInput in) {
        Owned o = ownApplication(me, id);
        if (me.role() != Role.BRAND) throw new ApiException(HttpStatus.FORBIDDEN, "Only the brand can decline an application.", "ROLE_NOT_ALLOWED");
        requirePending(o.a());
        if (in != null && in.reason() != null && in.reason().trim().length() > 500) throw FieldCheck.invalid("reason", "Use at most 500 characters.");
        o.a().setStatus("REJECTED");
        o.a().setDecidedAt(clock.instant());
        Campaign c = o.c();
        notify(o.a().getCreatorUserId(), "APPLICATION_REJECTED", brandParty(c.getBrandUserId(), brands.infoOf(List.of(c.getBrandUserId()))).name() + " chose other creators",
                "Your application to “" + c.getTitle() + "” was not selected.", "/creator/campaigns/" + c.getPublicId());
        return new View(me, List.of(c)).application(o.a(), c);
    }

    @Transactional
    public ApplicationDto withdraw(AuthUser me, String id) {
        Owned o = ownApplication(me, id);
        if (me.role() != Role.CREATOR) throw new ApiException(HttpStatus.FORBIDDEN, "Only the creator can withdraw an application.", "ROLE_NOT_ALLOWED");
        requirePending(o.a());
        o.a().setStatus("WITHDRAWN");
        o.a().setDecidedAt(clock.instant());
        return new View(me, List.of(o.c())).application(o.a(), o.c());
    }

    // ---------- Invites (FR-43) ----------

    @Transactional
    public InviteDto invite(AuthUser me, String campaignId, InviteInput in) {
        if (me.role() != Role.BRAND) throw new ApiException(HttpStatus.FORBIDDEN, "Only brands can invite creators.", "ROLE_NOT_ALLOWED");
        Campaign c = campaigns.findByPublicId(campaignId == null ? "" : campaignId).filter(x -> x.getBrandUserId().equals(me.userId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such campaign.", "CAMPAIGN_NOT_FOUND"));
        if (!c.isOpenOn(today())) throw new ApiException(HttpStatus.CONFLICT, "This campaign is closed.", "CAMPAIGN_CLOSED");
        FieldCheck f = new FieldCheck();
        String username = f.text("username", in.username(), 1, 60, "Choose a creator.", "Choose a creator.");
        String message = f.optionalText("message", in.message(), 500, "Use at most 500 characters.");
        f.throwIfAny();
        CreatorProfile p = creators.approvedCreator(username);
        User u = users.get(p.getUserId());
        if (u.getStatus() != UserStatus.ACTIVE) throw new ApiException(HttpStatus.NOT_FOUND, "No creator with that username.", "CREATOR_NOT_FOUND");
        if (p.isAwayOn(today())) {
            String until = p.getAwayUntil() == null ? "" : " until " + p.getAwayUntil();
            throw new ApiException(HttpStatus.CONFLICT, p.getDisplayName() + " is away" + until + " and not taking new orders.", "CREATOR_AWAY");
        }
        if (invites.findByCampaignIdAndCreatorUserId(c.getId(), p.getUserId()).isPresent())
            throw new ApiException(HttpStatus.CONFLICT, p.getDisplayName() + " is already invited.", "ALREADY_INVITED");
        if (applications.findByCampaignIdAndCreatorUserId(c.getId(), p.getUserId()).filter(a -> !"WITHDRAWN".equals(a.getStatus())).isPresent())
            throw new ApiException(HttpStatus.CONFLICT, p.getDisplayName() + " already applied.", "ALREADY_APPLIED");
        CampaignInvite i = new CampaignInvite();
        i.setPublicId(Ulid.next(clock.instant().toEpochMilli()));
        i.setCampaignId(c.getId());
        i.setCreatorUserId(p.getUserId());
        i.setMessage(message == null || message.isEmpty() ? null : message);
        i.setStatus("INVITED");
        i.setCreatedAt(clock.instant());
        invites.save(i);
        String brand = brandParty(me.userId(), brands.infoOf(List.of(me.userId()))).name();
        notify(p.getUserId(), "CAMPAIGN_INVITE", brand + " invited you to a campaign",
                "“" + c.getTitle() + "”" + (i.getMessage() == null ? "" : " — “" + i.getMessage() + "”") + ". Apply with your pitch and price.", "/creator/campaigns/" + c.getPublicId());
        return new View(me, List.of(c)).invite(i, c);
    }

    @Transactional
    public InviteDto declineInvite(AuthUser me, String id) {
        CampaignInvite i = invites.findByPublicId(id == null ? "" : id).filter(x -> x.getCreatorUserId().equals(me.userId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such invitation.", "NOT_FOUND"));
        Campaign c = campaigns.findById(i.getCampaignId()).orElseThrow();
        View view = new View(me, List.of(c));
        if ("APPLIED".equals(view.invite(i, c).status())) throw new ApiException(HttpStatus.CONFLICT, "You already applied.", "ALREADY_APPLIED");
        i.setStatus("DECLINED");
        return view.invite(i, c);
    }
}
