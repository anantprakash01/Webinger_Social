package com.webinger.collab.admin.web;

import com.webinger.collab.admin.service.AdminService;
import com.webinger.collab.admin.service.AdminService.AdminUser;
import com.webinger.collab.admin.service.AdminService.AuditPage;
import com.webinger.collab.admin.service.AdminService.CancelResult;
import com.webinger.collab.admin.service.AdminService.ReportDto;
import com.webinger.collab.admin.service.AdminService.ReportInput;
import com.webinger.collab.admin.service.AdminService.ReportList;
import com.webinger.collab.admin.service.AdminService.ReportResolve;
import com.webinger.collab.admin.service.AdminService.StatusChange;
import com.webinger.collab.admin.service.AdminService.Summary;
import com.webinger.collab.admin.service.AdminService.UserPage;
import com.webinger.collab.auth.service.SessionService;
import com.webinger.collab.auth.web.AuthDtos.AuthSessionDto;
import com.webinger.collab.order.service.FeeService;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.service.UserService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin tools (FR-80 – FR-85) and POST /reports. Every /admin endpoint is admins only (403 ROLE_NOT_ALLOWED). */
@RestController
public class AdminController {
    private final AdminService admin;
    private final UserService users;

    public AdminController(AdminService admin, UserService users) {
        this.admin = admin;
        this.users = users;
    }

    @GetMapping("/admin/summary")
    public Summary summary(@AuthenticationPrincipal AuthUser me) {
        return admin.summary(me);
    }

    @GetMapping("/admin/users")
    public UserPage users(@AuthenticationPrincipal AuthUser me, @RequestParam Map<String, String> q) {
        return admin.users(me, q);
    }

    @PatchMapping("/admin/users/{id}")
    public AdminUser changeStatus(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestBody StatusChange body) {
        return admin.changeStatus(me, id, body);
    }

    /** A read-only session as that user: the access token only (no refresh cookie, so the admin's own stays). */
    @PostMapping("/admin/users/{id}/impersonate")
    public AuthSessionDto impersonate(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        SessionService.Issued s = admin.impersonate(me, id);
        return new AuthSessionDto(s.accessToken(), s.expiresInSeconds(), users.toMe(s.user(), users.get(me.userId()).getName()));
    }

    @GetMapping("/admin/fees")
    public FeeService.FeeSettings fees(@AuthenticationPrincipal AuthUser me) {
        return admin.fees(me);
    }

    @PutMapping("/admin/fees")
    public FeeService.FeeSettings updateFees(@AuthenticationPrincipal AuthUser me, @RequestBody FeeService.FeeUpdate body) {
        return admin.updateFees(me, body);
    }

    @GetMapping("/admin/audit-logs")
    public AuditPage auditLog(@AuthenticationPrincipal AuthUser me, @RequestParam Map<String, String> q) {
        return admin.auditLog(me, q);
    }

    @PostMapping("/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public ReportDto report(@AuthenticationPrincipal AuthUser me, @RequestBody ReportInput body) {
        return admin.report(me, body);
    }

    @GetMapping("/admin/reports")
    public ReportList reports(@AuthenticationPrincipal AuthUser me, @RequestParam(required = false) String status) {
        return admin.reports(me, status);
    }

    @PostMapping("/admin/reports/{id}/resolve")
    public ReportDto resolveReport(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestBody ReportResolve body) {
        return admin.resolveReport(me, id, body);
    }

    public record Reason(String reason) {}

    @PostMapping("/admin/orders/{id}/cancel")
    public CancelResult cancelOrder(@AuthenticationPrincipal AuthUser me, @RequestHeader(name = "Idempotency-Key", required = false) String key, @PathVariable String id,
            @RequestBody(required = false) Reason body) {
        return admin.cancelOrder(me, key, id, body == null ? null : body.reason());
    }
}
