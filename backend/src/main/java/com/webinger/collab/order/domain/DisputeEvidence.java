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

/** dispute_evidence (v3.1): a file or https link added by the brand or the creator, up to 5 per side. */
@Entity
@Table(name = "dispute_evidence")
@Getter
@Setter
public class DisputeEvidence {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    @Column(name = "dispute_id", nullable = false, updatable = false)
    private Long disputeId;

    /** BRAND or CREATOR. */
    @Column(nullable = false, updatable = false)
    private String side;

    /** FILE or LINK. */
    @Column(nullable = false, updatable = false)
    private String kind;

    @Column(nullable = false, updatable = false)
    private String url;

    private String name;

    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
