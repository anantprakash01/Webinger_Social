package com.webinger.collab.admin.service;

import com.webinger.collab.admin.domain.Report;
import com.webinger.collab.admin.repository.ReportRepository;
import com.webinger.collab.audit.AuditLog;
import com.webinger.collab.audit.AuditLogRepository;
import com.webinger.collab.audit.AuditService;
import com.webinger.collab.auth.service.SessionService;
import com.webinger.collab.brand.service.BrandService;
import com.webinger.collab.chat.service.ChatService;
import com.webinger.collab.common.Rupees;
import com.webinger.collab.common.Ulid;
import com.webinger.collab.common.web.ApiException;
import com.webinger.collab.common.web.FieldCheck;
import com.webinger.collab.creator.service.CreatorService;
import com.webinger.collab.order.service.FeeService;
import com.webinger.collab.order.service.IdempotencyService;
import com.webinger.collab.order.service.OrderLookup;
import com.webinger.collab.order.service.OrderService;
import com.webinger.collab.order.service.OrderStateMachine.EventType;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.domain.Role;
import com.webinger.collab.user.domain.User;
import com.webinger.collab.user.domain.UserStatus;
import com.webinger.collab.user.service.UserService;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Admin tools (FR-80 – FR-85), ported from the mock's handlers/admin.ts: the summary, users (suspend, ban, reactivate,
 * read-only "view as"), fees, the audit log, reports and cancelling an accepted order (FR-37). Every change is audited.
 * The vetting queue lives with the creators module; dispute resolution comes with the disputes module.
 */
@Service
public class AdminService {
    private static final Set<String> REPORT_TARGETS = Set.of("CREATOR", "BRAND", "MESSAGE", "REVIEW");
    private static final Set<String> REPORT_REASONS = Set.of("SPAM", "FAKE_ACCOUNT", "INAPPROPRIATE", "SCAM", "OFF_PLATFORM_PAYMENT", "OTHER");

    private final UserService users;
    private final CreatorService creators;
    private final BrandService brands;
    private final ChatService chat;
    private final OrderService orders;
    private final OrderLookup orderLookup;
    private final FeeService fees;
    private final SessionService sessions;
    private final IdempotencyService idempotency;
    private final AuditService audit;
    private final AuditLogRepository auditLogs;
    private final ReportRepository reports;
    private final ObjectMapper json;
    private final Clock clock;

    public AdminService(UserService users, CreatorService creators, BrandService brands, ChatService chat, OrderService orders,
            OrderLookup orderLookup, FeeService fees, SessionService sessions, IdempotencyService idempotency, AuditService audit, AuditLogRepository auditLogs,
            ReportRepository reports, ObjectMapper json, Clock clock) {
        this.users = users;
        this.creators = creators;
        this.brands = brands;
        this.chat = chat;
        this.orders = orders;
        this.orderLookup = orderLookup;
        this.fees = fees;
        this.sessions = sessions;
        this.idempotency = idempotency;
        this.audit = audit;
        this.auditLogs = auditLogs;
        this.reports = reports;
        this.json = json;
        this.clock = clock;
    }

    // ---------- DTOs (contract shapes) ----------

    public record Summary(long pendingVetting, long openDisputes, long openReports) {}

    public record AdminUser(String id, String name, String email, String role, String status, boolean emailVerified, Instant createdAt, Instant lastActiveAt,
            int orderCount, String label) {}

    public record UserPage(List<AdminUser> content, int page, int size, long totalElements, int totalPages) {}

    public record StatusChange(String status, String reason) {}

    public record AuditEntry(String id, String actorName, String action, String entityType, String entityId, String summary, Object before, Object after, String ip,
            Instant at) {}

    public record AuditPage(List<AuditEntry> content, int page, int size, long totalElements, int totalPages) {}

    public record ReportDto(String id, String targetType, String targetId, String targetLabel, String targetLink, String reason, String details, String reporterName,
            String status, Instant createdAt, Instant resolvedAt, String resolutionNote) {}

    public record ReportList(List<ReportDto> content) {}

    public record ReportInput(String targetType, String targetId, String reason, String details) {}

    public record ReportResolve(String status, String note) {}

    public record CancelResult(String orderId, String status, long refundedCents) {}

    // ---------- Helpers ----------

    static void requireAdmin(AuthUser me) {
        if (me.role() != Role.ADMIN) throw new ApiException(HttpStatus.FORBIDDEN, "Admins only.", "ROLE_NOT_ALLOWED");
    }

    private static int parseIntOr(String s, int fallback) {
        try {
            return s == null ? fallback : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String reason(FieldCheck c, String raw) {
        return c.text("reason", raw, 10, 500, "Give a reason of at least 10 characters.", "Use at most 500 characters.");
    }

    // ---------- Summary ----------

    @Transactional(readOnly = true)
    public Summary summary(AuthUser me) {
        requireAdmin(me);
        return new Summary(creators.pendingVettingCount(), orderLookup.openDisputes(), reports.countByStatus("OPEN"));
    }

    // ---------- Users (FR-82) ----------

    private Map<Long, String> labels(List<User> list) {
        Map<Long, String> out = new HashMap<>();
        List<Long> ids = list.stream().map(User::getId).toList();
        brands.infoOf(ids).forEach((id, b) -> out.put(id, b.companyName()));
        creators.profilesOfUsers(ids).forEach((id, p) -> out.put(id, p.getUsername()));
        return out;
    }

    private AdminUser toAdminUser(User u, String label) {
        return new AdminUser(u.getPublicId(), u.getName(), u.getEmail(), u.getRole().name(), u.getStatus().name(), u.isEmailVerified(), u.getCreatedAt(), u.getLastActiveAt(),
                orderLookup.idsOf(u.getId()).size(), label);
    }

    /** GET /admin/users: search name, email or label; filter by role and status; newest first. */
    @Transactional(readOnly = true)
    public UserPage users(AuthUser me, Map<String, String> q) {
        requireAdmin(me);
        String text = q.get("q") == null ? "" : q.get("q").trim().toLowerCase(Locale.ROOT);
        String role = q.get("role");
        String status = q.get("status");
        int page = Math.max(0, parseIntOr(q.get("page"), 0));
        int size = Math.min(50, Math.max(1, parseIntOr(q.get("size"), 20)));
        List<User> all = users.all();
        Map<Long, String> labels = labels(all);
        List<User> rows = all.stream()
                .filter(u -> text.isEmpty() || (u.getName() + " " + u.getEmail() + " " + labels.getOrDefault(u.getId(), "")).toLowerCase(Locale.ROOT).contains(text))
                .filter(u -> role == null || role.isBlank() || u.getRole().name().equals(role))
                .filter(u -> status == null || status.isBlank() || u.getStatus().name().equals(status))
                .sorted(Comparator.comparing(User::getCreatedAt).reversed().thenComparing(User::getName))
                .toList();
        int from = Math.min(page * size, rows.size());
        List<AdminUser> content = rows.subList(from, Math.min(from + size, rows.size())).stream().map(u -> toAdminUser(u, labels.get(u.getId()))).toList();
        return new UserPage(content, page, size, rows.size(), (rows.size() + size - 1) / size);
    }

    private User target(String id) {
        return users.findByPublicId(id == null ? "" : id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such user.", "USER_NOT_FOUND"));
    }

    /** PATCH /admin/users/{id}: suspend, ban or reactivate. Anything but ACTIVE signs the person out everywhere. */
    @Transactional
    public AdminUser changeStatus(AuthUser me, String id, StatusChange in) {
        requireAdmin(me);
        User t = target(id);
        if (t.getId().equals(me.userId())) throw new ApiException(HttpStatus.FORBIDDEN, "You cannot change your own status.", "SELF_CHANGE");
        FieldCheck c = new FieldCheck();
        c.oneOf("status", in.status(), Set.of("ACTIVE", "SUSPENDED", "BANNED"), "Choose a status.");
        String why = reason(c, in.reason());
        c.throwIfAny();
        String before = t.getStatus().name();
        t.setStatus(UserStatus.valueOf(in.status()));
        t.setUpdatedAt(clock.instant());
        if (t.getStatus() != UserStatus.ACTIVE) sessions.revokeAll(t.getId());
        audit.record(users.get(me.userId()), "USER_STATUS_CHANGED", "USER", t.getPublicId(), t.getName() + ": " + before + " → " + in.status() + " (" + why + ")",
                Map.of("status", before), Map.of("status", in.status(), "reason", why));
        return toAdminUser(t, labels(List.of(t)).get(t.getId()));
    }

    /** POST /admin/users/{id}/impersonate: a read-only session as a brand or creator (FR-82). Audited. */
    @Transactional
    public SessionService.Issued impersonate(AuthUser me, String id) {
        requireAdmin(me);
        User t = target(id);
        if (t.getRole() == Role.ADMIN) throw new ApiException(HttpStatus.FORBIDDEN, "Admins cannot be impersonated.", "ROLE_NOT_ALLOWED");
        User admin = users.get(me.userId());
        audit.record(admin, "IMPERSONATION_STARTED", "USER", t.getPublicId(), "Read-only view as " + t.getName() + " (" + t.getEmail() + ")", null, null);
        return sessions.openImpersonation(t, admin);
    }

    // ---------- Fees (FR-83) ----------

    private Map<Long, String> namesOf(java.util.Collection<Long> ids) {
        return users.getAll(ids).values().stream().collect(Collectors.toMap(User::getId, User::getName));
    }

    @Transactional(readOnly = true)
    public FeeService.FeeSettings fees(AuthUser me) {
        requireAdmin(me);
        return fees.settings(this::namesOf);
    }

    @Transactional
    public FeeService.FeeSettings updateFees(AuthUser me, FeeService.FeeUpdate in) {
        requireAdmin(me);
        var before = fees.update(me.userId(), in, clock.instant());
        String plan = in.plan() == null ? "FREE" : in.plan();
        String name = FeeService.PLANS.stream().filter(p -> p.plan().equals(plan)).findFirst().map(FeeService.Plan::name).orElse(plan);
        audit.record(users.get(me.userId()), "FEES_CHANGED", "FEE_CONFIG", plan,
                name + " plan fees: brand " + pct(before.brandFeeBps()) + "% → " + pct(in.brandFeeBps()) + "%, creator " + pct(before.creatorFeeBps()) + "% → "
                        + pct(in.creatorFeeBps()) + "%",
                Map.of("brandFeeBps", before.brandFeeBps(), "creatorFeeBps", before.creatorFeeBps()),
                Map.of("plan", plan, "brandFeeBps", in.brandFeeBps(), "creatorFeeBps", in.creatorFeeBps()));
        return fees.settings(this::namesOf);
    }

    /** 1000 bps → "10", 250 → "2.5", like the mock's bps / 100. */
    private static String pct(int bps) {
        return bps % 100 == 0 ? String.valueOf(bps / 100) : String.valueOf(bps / 100.0);
    }

    // ---------- Audit log (FR-84) ----------

    private Object parse(String s) {
        if (s == null) return null;
        try {
            return json.readTree(s);
        } catch (RuntimeException e) {
            return s;
        }
    }

    @Transactional(readOnly = true)
    public AuditPage auditLog(AuthUser me, Map<String, String> q) {
        requireAdmin(me);
        int page = Math.max(0, parseIntOr(q.get("page"), 0));
        int size = Math.min(100, Math.max(1, parseIntOr(q.get("size"), 50)));
        String action = q.get("action");
        Page<AuditLog> p = action == null || action.isBlank() ? auditLogs.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(page, size))
                : auditLogs.findByActionOrderByCreatedAtDescIdDesc(action, PageRequest.of(page, size));
        List<AuditEntry> content = p.getContent().stream().map(a -> new AuditEntry(a.getPublicId(), a.getActorName(), a.getAction(), a.getEntityType(), a.getEntityId(),
                a.getSummary(), parse(a.getBeforeJson()), parse(a.getAfterJson()), a.getIp(), a.getCreatedAt())).toList();
        return new AuditPage(content, page, size, p.getTotalElements(), p.getTotalPages());
    }

    // ---------- Reports (FR-85) ----------

    private record Target(String label, String link) {}

    private Optional<Target> targetOf(String type, String id) {
        return switch (type) {
            case "CREATOR" -> creators.profileByUsername(id).map(p -> new Target("Creator " + p.getDisplayName() + " (@" + p.getUsername() + ")", "/u/" + p.getUsername()));
            case "BRAND" -> users.findByPublicId(id).filter(u -> u.getRole() == Role.BRAND).map(u -> {
                String company = brands.infoOf(u.getId()).companyName();
                return new Target("Brand " + (company == null ? u.getName() : company), null);
            });
            case "MESSAGE" -> chat.message(id).map(m -> new Target("Message: “" + cut(m.body()) + "”", "/messages/" + m.conversationId()));
            case "REVIEW" -> orderLookup.review(id).map(r -> new Target("Review by " + r.brandName() + ": “" + cut(r.comment() == null ? "" : r.comment()) + "”", null));
            default -> Optional.empty();
        };
    }

    private static String cut(String s) {
        return s.length() <= 80 ? s : s.substring(0, 80);
    }

    private ReportDto toReport(Report r) {
        Optional<Target> t = targetOf(r.getTargetType(), r.getTargetId());
        return new ReportDto(r.getPublicId(), r.getTargetType(), r.getTargetId(), t.map(Target::label).orElse("Deleted content"), t.map(Target::link).orElse(null),
                r.getReason(), r.getDetails(), users.getAll(List.of(r.getReporterId())).values().stream().findFirst().map(User::getName).orElse("Unknown"), r.getStatus(), r.getCreatedAt(), r.getResolvedAt(),
                r.getResolutionNote());
    }

    /** POST /reports: anyone signed in; one open report per person and target. Reporters stay anonymous to the reported. */
    @Transactional
    public ReportDto report(AuthUser me, ReportInput in) {
        FieldCheck c = new FieldCheck();
        c.oneOf("targetType", in.targetType(), REPORT_TARGETS, "Choose what you are reporting.");
        String targetId = c.text("targetId", in.targetId(), 1, 100, "Choose what you are reporting.", "Choose what you are reporting.");
        c.oneOf("reason", in.reason(), REPORT_REASONS, "Choose a reason.");
        String details = c.optionalText("details", in.details(), 1000, "Use at most 1000 characters.");
        c.throwIfAny();
        if (targetOf(in.targetType(), targetId).isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "We could not find what you are reporting.", "TARGET_NOT_FOUND");
        if (reports.existsByReporterIdAndTargetTypeAndTargetIdAndStatus(me.userId(), in.targetType(), targetId, "OPEN"))
            throw new ApiException(HttpStatus.CONFLICT, "You already reported this. Our team will look at it.", "ALREADY_REPORTED");
        Instant now = clock.instant();
        Report r = new Report();
        r.setPublicId(Ulid.next(now.toEpochMilli()));
        r.setReporterId(me.userId());
        r.setTargetType(in.targetType());
        r.setTargetId(targetId);
        r.setReason(in.reason());
        r.setDetails(details == null || details.isEmpty() ? null : details);
        r.setStatus("OPEN");
        r.setCreatedAt(now);
        reports.save(r);
        return toReport(r);
    }

    /** GET /admin/reports: open ones first, newest first. */
    @Transactional(readOnly = true)
    public ReportList reports(AuthUser me, String status) {
        requireAdmin(me);
        List<ReportDto> rows = reports.findAllByOrderByCreatedAtDesc().stream().filter(r -> status == null || status.isBlank() || r.getStatus().equals(status))
                .sorted(Comparator.comparing((Report r) -> !"OPEN".equals(r.getStatus())).thenComparing(Comparator.comparing(Report::getCreatedAt).reversed()))
                .map(this::toReport).toList();
        return new ReportList(rows);
    }

    @Transactional
    public ReportDto resolveReport(AuthUser me, String id, ReportResolve in) {
        requireAdmin(me);
        Report r = reports.findByPublicId(id == null ? "" : id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No such report.", "REPORT_NOT_FOUND"));
        if (!"OPEN".equals(r.getStatus())) throw new ApiException(HttpStatus.CONFLICT, "This report is already closed.", "REPORT_CLOSED");
        FieldCheck c = new FieldCheck();
        c.oneOf("status", in.status(), Set.of("DISMISSED", "ACTION_TAKEN"), "Dismiss or record the action taken.");
        String note = c.text("note", in.note(), 5, 1000, "Add a short note (at least 5 characters).", "Use at most 1000 characters.");
        c.throwIfAny();
        r.setStatus(in.status());
        r.setResolutionNote(note);
        r.setResolvedAt(clock.instant());
        r.setResolvedBy(me.userId());
        audit.record(users.get(me.userId()), "REPORT_RESOLVED", "REPORT", r.getPublicId(),
                "Report " + ("DISMISSED".equals(in.status()) ? "dismissed" : "actioned") + ": " + note, Map.of("status", "OPEN"), Map.of("status", in.status()));
        return toReport(r);
    }

    // ---------- FR-37: cancel an accepted order ----------

    /** POST /admin/orders/{id}/cancel: an accepted order is cancelled and the brand refunded in full. Idempotent; audited. */
    @Transactional
    public CancelResult cancelOrder(AuthUser me, String key, String id, String rawReason) {
        requireAdmin(me);
        FieldCheck c = new FieldCheck();
        String why = reason(c, rawReason);
        c.throwIfAny();
        String ref = idempotency.once(me, key, "POST", "/admin/orders/" + id + "/cancel", 200, () -> {
            String before = orders.detail(me, id).status();
            orders.act(me, id, EventType.ADMIN_CANCEL, why, null);
            var after = orders.detail(me, id);
            audit.record(users.get(me.userId()), "ORDER_CANCELLED", "ORDER", id,
                    "Order cancelled after acceptance, " + Rupees.format(after.payment().refundedCents()) + " refunded", Map.of("status", before),
                    Map.of("status", after.status(), "refundedCents", after.payment().refundedCents(), "reason", why));
            return id;
        });
        var o = orders.detail(me, ref);
        return new CancelResult(o.id(), o.status(), o.payment().refundedCents());
    }
}
