package com.webinger.collab.dev;

import com.webinger.collab.common.Ulid;
import com.webinger.collab.order.domain.Dispute;
import com.webinger.collab.order.domain.DisputeEvidence;
import com.webinger.collab.order.repository.DisputeEvidenceRepository;
import com.webinger.collab.order.repository.DisputeRepository;
import java.time.Duration;
import java.time.Instant;

/**
 * Dispute details for the demo (v3.1), as in the mock's seed/growth.ts: the open dispute has the brand's evidence and
 * waits for the creator; the resolved one has both sides' input and the admin's reason, for the refund-reason report.
 */
class DisputeDemoData {
    private final DisputeRepository disputes;
    private final DisputeEvidenceRepository evidence;

    DisputeDemoData(DisputeRepository disputes, DisputeEvidenceRepository evidence) {
        this.disputes = disputes;
        this.evidence = evidence;
    }

    void seed() {
        for (Dispute d : disputes.findAll()) {
            Instant opened = d.getCreatedAt();
            if ("OPEN".equals(d.getStatus())) {
                d.setReasonCode("NOT_AS_BRIEFED");
                add(d, "BRAND", "LINK", "https://example.com/brief-section-2", "Brief, section 2: “no other brands in frame”",
                        "The competitor bottle is visible from 0:04 to 0:21.", opened.plus(Duration.ofHours(1)));
            } else {
                d.setReasonCode("LOW_QUALITY");
                d.setCreatorResponse("Two clips were shot in low light because the product arrived late; I offered a reshoot in chat.");
                d.setRespondedAt(opened.plus(Duration.ofHours(20)));
                add(d, "BRAND", "FILE", "/demo/work-07.svg", "Frame from clip 2", "Too dark to see the label.", opened);
                add(d, "CREATOR", "FILE", "/demo/work-12.svg", "Courier receipt", "Product delivered two days before the due date.", d.getRespondedAt());
                d.setResolutionReason("RELEASE".equals(d.getResolution()) ? "WORK_MATCHES_BRIEF" : "QUALITY_BELOW_STANDARD");
                if (d.getResolutionNote() == null) d.setResolutionNote("One of three clips was unusable; refunded that share from the creator’s payout.");
            }
            disputes.save(d);
        }
    }

    private void add(Dispute d, String side, String kind, String url, String name, String note, Instant at) {
        DisputeEvidence e = new DisputeEvidence();
        e.setPublicId(Ulid.next(at.toEpochMilli()));
        e.setDisputeId(d.getId());
        e.setSide(side);
        e.setKind(kind);
        e.setUrl(url);
        e.setName(name);
        e.setNote(note);
        e.setCreatedAt(at);
        evidence.save(e);
    }
}
