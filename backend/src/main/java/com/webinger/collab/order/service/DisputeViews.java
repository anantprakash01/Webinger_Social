package com.webinger.collab.order.service;

import com.webinger.collab.order.domain.Dispute;
import com.webinger.collab.order.domain.DisputeEvidence;
import com.webinger.collab.order.repository.DisputeEvidenceRepository;
import com.webinger.collab.order.repository.DisputeRepository;
import com.webinger.collab.order.web.OrderDtos;
import com.webinger.collab.user.domain.Role;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The dispute as both sides and the admin see it (the mock's toDisputeView), and what the viewer may still do on an
 * open dispute (the mock's disputeActionsFor). Shared by the order detail and the dispute workflow.
 */
@Component
public class DisputeViews {
    public static final int MAX_EVIDENCE_PER_SIDE = 5;

    private final DisputeRepository disputes;
    private final DisputeEvidenceRepository evidence;

    public DisputeViews(DisputeRepository disputes, DisputeEvidenceRepository evidence) {
        this.disputes = disputes;
        this.evidence = evidence;
    }

    public record EvidenceDto(String id, String by, String kind, String url, String name, String note, Instant at) {}

    static EvidenceDto toEvidence(DisputeEvidence e) {
        return new EvidenceDto(e.getPublicId(), e.getSide(), e.getKind(), e.getUrl(), e.getName(), e.getNote(), e.getCreatedAt());
    }

    OrderDtos.DisputeView view(Dispute d, List<DisputeEvidence> items) {
        return new OrderDtos.DisputeView(d.getReason(), d.getStatus(), d.getCreatedAt(), d.getResolution(), d.getRefundCents(),
                d.getReasonCode() == null ? "OTHER" : d.getReasonCode(), d.getRespondBy(), d.getCreatorResponse(), d.getRespondedAt(),
                items.stream().map(e -> (Object) toEvidence(e)).toList(), d.getResolutionReason(), d.getResolutionNote());
    }

    Optional<OrderDtos.DisputeView> ofOrder(Long orderId) {
        return disputes.findByOrderId(orderId).map(d -> view(d, evidence.findByDisputeIdOrderByIdAsc(d.getId())));
    }

    static String sideOf(Role role) {
        return role == Role.BRAND ? "BRAND" : "CREATOR";
    }

    /** DISPUTE_RESPOND (the creator, once, within 48 hours) and ADD_EVIDENCE (either side, up to 5 each) while open. */
    List<String> actionsFor(Long orderId, Role role, Instant now) {
        Dispute d = disputes.findByOrderId(orderId).orElse(null);
        if (d == null || !"OPEN".equals(d.getStatus()) || role == Role.ADMIN) return List.of();
        List<String> out = new ArrayList<>();
        if (role == Role.CREATOR && d.getCreatorResponse() == null && now.isBefore(d.getRespondBy())) out.add("DISPUTE_RESPOND");
        if (evidence.countByDisputeIdAndSide(d.getId(), sideOf(role)) < MAX_EVIDENCE_PER_SIDE) out.add("ADD_EVIDENCE");
        return out;
    }
}
