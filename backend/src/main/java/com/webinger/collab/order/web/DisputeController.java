package com.webinger.collab.order.web;

import com.webinger.collab.order.service.DisputeService;
import com.webinger.collab.order.service.DisputeService.AdminDispute;
import com.webinger.collab.order.service.DisputeService.AdminDisputeList;
import com.webinger.collab.order.service.DisputeService.EvidenceInput;
import com.webinger.collab.order.service.DisputeService.Report;
import com.webinger.collab.order.service.DisputeService.ResolveInput;
import com.webinger.collab.order.service.DisputeService.ResponseInput;
import com.webinger.collab.order.web.OrderDtos.Detail;
import com.webinger.collab.security.AuthUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The dispute workflow (v3.1, FR-81): the creator's response, evidence, and the admin's list, decision and report. */
@RestController
public class DisputeController {
    private final DisputeService disputes;

    public DisputeController(DisputeService disputes) {
        this.disputes = disputes;
    }

    @PostMapping("/orders/{id}/dispute/response")
    public Detail respond(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestBody(required = false) ResponseInput body) {
        return disputes.respond(me, id, body);
    }

    @PostMapping("/orders/{id}/dispute/evidence")
    public Detail addEvidence(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestBody(required = false) EvidenceInput body) {
        return disputes.addEvidence(me, id, body);
    }

    @GetMapping("/admin/disputes")
    public AdminDisputeList list(@AuthenticationPrincipal AuthUser me, @RequestParam(required = false) String status) {
        return disputes.list(me, status);
    }

    @GetMapping("/admin/disputes/report")
    public Report report(@AuthenticationPrincipal AuthUser me, @RequestParam(required = false) String days) {
        return disputes.report(me, days);
    }

    @PostMapping("/admin/disputes/{id}/resolve")
    public AdminDispute resolve(@AuthenticationPrincipal AuthUser me, @RequestHeader(name = "Idempotency-Key", required = false) String key, @PathVariable String id,
            @RequestBody(required = false) ResolveInput body) {
        return disputes.resolve(me, key, id, body);
    }
}
