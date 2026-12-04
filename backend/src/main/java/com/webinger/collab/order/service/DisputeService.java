package com.webinger.collab.order.service;

import com.webinger.collab.audit.AuditService;
import com.webinger.collab.common.Rupees;
import com.webinger.collab.common.Ulid;
import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.common.web.FieldCheck;
import com.webinger.collab.order.domain.Dispute;
import com.webinger.collab.order.domain.DisputeEvidence;
import com.webinger.collab.order.domain.Order;
import com.webinger.collab.order.repository.DisputeEvidenceRepository;
import com.webinger.collab.order.repository.DisputeRepository;
import com.webinger.collab.order.repository.OrderRepository;
import com.webinger.collab.order.service.OrderStateMachine.Event;
import com.webinger.collab.order.service.OrderStateMachine.EventType;
import com.webinger.collab.order.web.OrderDtos;
import com.webinger.collab.order.web.OrderDtos.Detail;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.domain.Role;
import com.webinger.collab.user.service.UserService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The dispute workflow (v3.1, FR-81, FR-64), ported from the mock's handlers/disputes.ts and the dispute part of
 * handlers/admin.ts: the creator's response within 48 hours, evidence from both sides, the admin's list and decision,
 * and the refund-reason report. Opening (DISPUTE) and resolving (ADMIN_RELEASE / ADMIN_REFUND) go through the order
 * state machine, so the money moves only there; nothing else here touches the ledger.
 */
@Service
public class DisputeService {
    public static final Set<String> RESOLUTIONS = Set.of("RELEASE", "FULL_REFUND", "PARTIAL_REFUND");
    public static final Set<String> RESOLUTION_REASONS = Set.of("WORK_NOT_DELIVERED", "BRIEF_NOT_FOLLOWED", "QUALITY_BELOW_STANDARD", "DELIVERED_LATE",
            "POST_TAKEN_DOWN", "WORK_MATCHES_BRIEF", "BRAND_UNRESPONSIVE", "CREATOR_UNRESPONSIVE", "SETTLED_BY_PARTIES", "OTHER");
    private static final Pattern HTTPS_LINK = Pattern.compile("^https://\\S+\\.\\S+.*", Pattern.DOTALL);
    /** An uploaded file is an app path (/files/…, /demo/…) or an https URL; never data: or javascript: (as for pictures). */
    private static final Pattern FILE_URL = Pattern.compile("^(/[A-Za-z0-9._~/%-]+|https://\\S+)$");

    private final OrderService orders;
    private final OrderRepository orderRepo;
    private final DisputeRepository disputes;
    private final DisputeEvidenceRepository evidence;
    private final DisputeViews views;
    private final IdempotencyService idempotency;
    private final UserService users;
    private final AuditService audit;
    private final Clock clock;

    public DisputeService(OrderService orders, OrderRepository orderRepo, DisputeRepository disputes, DisputeEvidenceRepository evidence, DisputeViews views,
            IdempotencyService idempotency, UserService users, AuditService audit, Clock clock) {
        this.orders = orders;
        this.orderRepo = orderRepo;
        this.disputes = disputes;
        this.evidence = evidence;
        this.views = views;
        this.idempotency = idempotency;
        this.users = users;
        this.audit = audit;
        this.clock = clock;
    }

    public record ResponseInput(String response) {}

    public record EvidenceInput(String kind, String url, String name, String note) {}

    public record ResolveInput(String resolution, String resolutionReason, Long refundCents, String note) {}

    public record AdminDispute(String id, String orderId, String orderTitle, OrderDtos.Party brand, OrderDtos.Party creator, OrderDtos.MoneyDto money, String reason,
            String status, Instant openedAt, String resolution, Long refundCents, String reasonCode, Instant respondBy, String creatorResponse, Instant respondedAt,
            List<Object> evidence, String resolutionReason, String resolutionNote, Instant resolvedAt, String brandPlan) {}

    public record AdminDisputeList(List<AdminDispute> content) {}

    public record ReasonCount(String reason, long count, long refundedCents) {}

    public record BrandReasonCount(String reasonCode, long count) {}

    public record Report(int days, long resolved, long open, long released, long fullRefunds, long partialRefunds, long refundedCents, Double avgHoursToResolve,
            List<ReasonCount> byReason, List<BrandReasonCount> byBrandReason) {}

    private static void requireAdmin(AuthUser me) {
        if (me.role() != Role.ADMIN) throw new ApiException(HttpStatus.FORBIDDEN, "Admins only.", "ROLE_NOT_ALLOWED");
    }

    private record Open(Order order, Dispute dispute) {}

    private Open openDisputeFor(AuthUser me, String orderId) {
        Order o = orders.visibleOrder(me, orderId);
        Dispute d = disputes.findByOrderId(o.getId()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "This order has no dispute.", "DISPUTE_NOT_FOUND"));
        if (!"OPEN".equals(d.getStatus())) throw new ApiException(HttpStatus.CONFLICT, "This dispute is already resolved.", "DISPUTE_RESOLVED");
        return new Open(o, d);
    }

    // ---------- Both sides ----------

    /** POST /orders/{id}/dispute/response: the creator, once, within 48 hours. Notifies the brand (DISPUTE_UPDATE). */
    @Transactional
    public Detail respond(AuthUser me, String orderId, ResponseInput in) {
        if (me.role() != Role.CREATOR) throw new ApiException(HttpStatus.FORBIDDEN, "Only the creator can respond to a dispute.", "ROLE_NOT_ALLOWED");
        Open x = openDisputeFor(me, orderId);
        Dispute d = x.dispute();
        if (d.getCreatorResponse() != null) throw new ApiException(HttpStatus.CONFLICT, "You already responded to this dispute.", "ALREADY_RESPONDED");
        Instant now = clock.instant();
        if (!now.isBefore(d.getRespondBy())) {
            throw new ApiException(HttpStatus.CONFLICT, "The 48-hour window to respond has passed. Our team will decide with what it has.", "RESPONSE_WINDOW_PASSED");
        }
        FieldCheck c = new FieldCheck();
        String response = c.text("response", in == null ? null : in.response(), 20, 2000, "Explain your side in at least 20 characters.", "Use at most 2000 characters.");
        c.throwIfAny();
        d.setCreatorResponse(response);
        d.setRespondedAt(now);
        orders.publish(x.order(), "DISPUTE_RESPONSE", me.userId(), response);
        return orders.detail(me, orderId);
    }

    /** POST /orders/{id}/dispute/evidence: the brand or the creator, up to 5 items each, while the dispute is open. */
    @Transactional
    public Detail addEvidence(AuthUser me, String orderId, EvidenceInput in) {
        if (me.role() != Role.BRAND && me.role() != Role.CREATOR) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Only the brand and the creator can add evidence.", "ROLE_NOT_ALLOWED");
        }
        Open x = openDisputeFor(me, orderId);
        String side = DisputeViews.sideOf(me.role());
        if (evidence.countByDisputeIdAndSide(x.dispute().getId(), side) >= DisputeViews.MAX_EVIDENCE_PER_SIDE) {
            throw new ApiException(HttpStatus.CONFLICT, "You can add up to " + DisputeViews.MAX_EVIDENCE_PER_SIDE + " items of evidence.", "EVIDENCE_LIMIT");
        }
        EvidenceInput body = in == null ? new EvidenceInput(null, null, null, null) : in;
        FieldCheck c = new FieldCheck();
        String kind = c.oneOf("kind", body.kind(), Set.of("FILE", "LINK"), "Choose a file or a link.");
        String url = c.text("url", body.url(), 1, 2048, "Add a file or a link.", "Use a shorter link (at most 2048 characters).");
        if (url != null && "LINK".equals(kind)) c.matches("url", url, HTTPS_LINK, "Use a full https:// link.");
        if (url != null && "FILE".equals(kind)) c.matches("url", url, FILE_URL, "Upload the file again.");
        String name = c.optionalText("name", body.name(), 200, "Use at most 200 characters.");
        String note = c.optionalText("note", body.note(), 500, "Use at most 500 characters.");
        c.throwIfAny();
        Instant now = clock.instant();
        DisputeEvidence e = new DisputeEvidence();
        e.setPublicId(Ulid.next(now.toEpochMilli()));
        e.setDisputeId(x.dispute().getId());
        e.setSide(side);
        e.setKind(kind);
        e.setUrl(url);
        e.setName(name == null || name.isEmpty() ? null : name);
        e.setNote(note == null || note.isEmpty() ? null : note);
        e.setCreatedAt(now);
        evidence.save(e);
        return orders.detail(me, orderId);
    }

    // ---------- Admin (FR-81) ----------

    private List<AdminDispute> toAdmin(List<Dispute> rows) {
        if (rows.isEmpty()) return List.of();
        Map<Long, Order> byId = orderRepo.findAllById(rows.stream().map(Dispute::getOrderId).toList()).stream()
                .collect(Collectors.toMap(Order::getId, Function.identity()));
        Map<Long, List<DisputeEvidence>> items = evidence.findByDisputeIdInOrderByIdAsc(rows.stream().map(Dispute::getId).toList()).stream()
                .collect(Collectors.groupingBy(DisputeEvidence::getDisputeId, LinkedHashMap::new, Collectors.toList()));
        List<AdminDispute> out = new ArrayList<>();
        for (Dispute d : rows) {
            Order o = byId.get(d.getOrderId());
            OrderDtos.DisputeView v = views.view(d, items.getOrDefault(d.getId(), List.of()));
            out.add(new AdminDispute(d.getPublicId(), o.getPublicId(), o.getTitle(), orders.brandPartyOf(o), orders.creatorPartyOf(o), OrderService.moneyOf(o),
                    v.reason(), v.status(), v.openedAt(), v.resolution(), v.refundCents(), v.reasonCode(), v.respondBy(), v.creatorResponse(), v.respondedAt(),
                    v.evidence(), v.resolutionReason(), v.resolutionNote(), d.getResolvedAt(), orders.brandPlanOf(o)));
        }
        return out;
    }

    /** GET /admin/disputes: open first (Premium brands first, then oldest); resolved ones newest first. */
    @Transactional(readOnly = true)
    public AdminDisputeList list(AuthUser me, String status) {
        requireAdmin(me);
        List<Dispute> rows = status == null || status.isBlank() ? disputes.findAllByOrderByIdAsc() : disputes.findByStatusOrderByIdAsc(status);
        List<AdminDispute> all = new ArrayList<>(toAdmin(rows));
        Comparator<AdminDispute> order = Comparator.comparing((AdminDispute a) -> "RESOLVED".equals(a.status()));
        order = order.thenComparing((a, b) -> {
            if (!"OPEN".equals(a.status())) {
                Instant ra = a.resolvedAt() == null ? Instant.EPOCH : a.resolvedAt();
                Instant rb = b.resolvedAt() == null ? Instant.EPOCH : b.resolvedAt();
                return rb.compareTo(ra);
            }
            int premium = Boolean.compare("PREMIUM".equals(b.brandPlan()), "PREMIUM".equals(a.brandPlan()));
            return premium != 0 ? premium : a.openedAt().compareTo(b.openedAt());
        });
        all.sort(order);
        return new AdminDisputeList(all);
    }

    /** POST /admin/disputes/{id}/resolve (Idempotency-Key): release to the creator, or refund the brand in full or in part. */
    @Transactional
    public AdminDispute resolve(AuthUser me, String key, String id, ResolveInput in) {
        requireAdmin(me);
        String ref = idempotency.once(me, key, "POST", "/admin/disputes/" + id + "/resolve", 200, () -> {
            Dispute d = disputes.findByPublicId(id == null ? "" : id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such dispute.", "DISPUTE_NOT_FOUND"));
            if (!"OPEN".equals(d.getStatus())) throw new ApiException(HttpStatus.CONFLICT, "This dispute is already resolved.", "DISPUTE_RESOLVED");
            ResolveInput body = in == null ? new ResolveInput(null, null, null, null) : in;
            FieldCheck c = new FieldCheck();
            String resolution = c.oneOf("resolution", body.resolution(), RESOLUTIONS, "Choose an outcome.");
            String reason = c.oneOf("resolutionReason", body.resolutionReason(), RESOLUTION_REASONS, "Choose the reason for the decision.");
            if (body.refundCents() != null && body.refundCents() <= 0) c.fail("refundCents", "Enter the refund amount.");
            String note = c.text("note", body.note(), 10, 1000, "Explain the decision in at least 10 characters.", "Use at most 1000 characters.");
            if ("PARTIAL_REFUND".equals(resolution) && (body.refundCents() == null || body.refundCents() <= 0) && !c.has("refundCents")) {
                c.fail("refundCents", "Enter the refund amount.");
            }
            c.throwIfAny();
            Order o = orderRepo.findById(d.getOrderId()).orElseThrow();
            // A full refund returns what the brand paid (after any promo or credit, v3.3).
            long refund = switch (resolution) {
                case "FULL_REFUND" -> o.amounts().paidCents();
                case "PARTIAL_REFUND" -> body.refundCents();
                default -> 0L;
            };
            Instant now = clock.instant();
            // The state machine checks the amount (1 paisa up to the creator's payout, or the full amount paid).
            Event e = "RELEASE".equals(resolution) ? Event.withNote(EventType.ADMIN_RELEASE, note) : Event.refund(refund, note);
            orders.applyTransition(o, e, orders.actorOf(me), now);
            d.setStatus("RESOLVED");
            d.setResolution(resolution);
            d.setResolutionReason(reason);
            d.setRefundCents(refund);
            d.setResolvedBy(me.userId());
            d.setResolvedAt(now);
            d.setResolutionNote(note);
            String outcome = resolution.toLowerCase().replaceFirst("_", " ");
            Map<String, Object> after = new LinkedHashMap<>();
            after.put("resolution", resolution);
            after.put("resolutionReason", reason);
            after.put("refundCents", refund);
            after.put("note", note);
            audit.record(users.get(me.userId()), "DISPUTE_RESOLVED", "ORDER", o.getPublicId(),
                    "Dispute resolved: " + outcome + (refund > 0 ? ", " + Rupees.format(refund) + " refunded" : ""), Map.of("status", "DISPUTED"), after);
            return d.getPublicId();
        });
        return toAdmin(List.of(disputes.findByPublicId(ref).orElseThrow())).getFirst();
    }

    /** GET /admin/disputes/report?days=: decisions by reason and what brands complained about, over the last N days (1–365, default 90). */
    @Transactional(readOnly = true)
    public Report report(AuthUser me, String daysParam) {
        requireAdmin(me);
        int days;
        try {
            days = daysParam == null || daysParam.isBlank() ? 90 : (int) Double.parseDouble(daysParam);
        } catch (NumberFormatException e) {
            days = 90;
        }
        if (days == 0) days = 90;
        days = Math.min(365, Math.max(1, days));
        Instant since = clock.instant().minus(Duration.ofDays(days));
        List<Dispute> resolved = disputes.findByStatusAndResolvedAtGreaterThanEqual("RESOLVED", since);
        List<Dispute> opened = disputes.findByCreatedAtGreaterThanEqual(since);
        Map<String, long[]> byReason = new LinkedHashMap<>();
        for (Dispute d : resolved) {
            long[] cur = byReason.computeIfAbsent(d.getResolutionReason() == null ? "OTHER" : d.getResolutionReason(), k -> new long[2]);
            cur[0]++;
            cur[1] += d.getRefundCents() == null ? 0 : d.getRefundCents();
        }
        Map<String, Long> byBrand = new LinkedHashMap<>();
        for (Dispute d : opened) byBrand.merge(d.getReasonCode() == null ? "OTHER" : d.getReasonCode(), 1L, Long::sum);
        List<Double> hours = resolved.stream().filter(d -> d.getResolvedAt() != null)
                .map(d -> Duration.between(d.getCreatedAt(), d.getResolvedAt()).toMillis() / 3_600_000.0).toList();
        Double avg = hours.isEmpty() ? null : Math.round(hours.stream().mapToDouble(Double::doubleValue).average().orElse(0) * 10) / 10.0;
        List<ReasonCount> reasons = new ArrayList<>(byReason.entrySet().stream().map(x -> new ReasonCount(x.getKey(), x.getValue()[0], x.getValue()[1])).toList());
        reasons.sort(Comparator.comparingLong(ReasonCount::count).reversed().thenComparing(Comparator.comparingLong(ReasonCount::refundedCents).reversed()));
        List<BrandReasonCount> brandReasons = new ArrayList<>(byBrand.entrySet().stream().map(x -> new BrandReasonCount(x.getKey(), x.getValue())).toList());
        brandReasons.sort(Comparator.comparingLong(BrandReasonCount::count).reversed());
        return new Report(days, resolved.size(), disputes.countByStatus("OPEN"), count(resolved, "RELEASE"), count(resolved, "FULL_REFUND"),
                count(resolved, "PARTIAL_REFUND"), resolved.stream().mapToLong(d -> d.getRefundCents() == null ? 0 : d.getRefundCents()).sum(), avg, reasons, brandReasons);
    }

    private static long count(List<Dispute> rows, String resolution) {
        return rows.stream().filter(d -> resolution.equals(d.getResolution())).count();
    }
}
