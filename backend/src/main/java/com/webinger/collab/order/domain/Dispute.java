package com.webinger.collab.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * disputes (FR-35, FR-81): opened when the brand disputes a delivery. The creator may respond once within
 * 48 hours; both sides add evidence (DisputeEvidence); an admin resolves it (v3.1).
 */
@Entity
@Table(name = "disputes")
@Getter
@Setter
public class Dispute {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", updatable = false)
    private String publicId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "opened_by", nullable = false, updatable = false)
    private Long openedBy;

    @Column(nullable = false)
    private String reason;

    @Column(name = "reason_code", nullable = false)
    private String reasonCode;

    /** OPEN or RESOLVED. */
    @Column(nullable = false)
    private String status;

    /** The creator's 48-hour window to respond (v3.1). */
    @Column(name = "respond_by", nullable = false)
    private Instant respondBy;

    private String resolution;

    @Column(name = "refund_cents")
    private Long refundCents;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "creator_response")
    private String creatorResponse;

    @Column(name = "responded_at")
    private Instant respondedAt;

    /** Why the admin decided as they did (RESOLUTION_REASONS in the mock). */
    @Column(name = "resolution_reason")
    private String resolutionReason;

    @Column(name = "resolution_note")
    private String resolutionNote;

    @Column(name = "resolved_by")
    private Long resolvedBy;
}
