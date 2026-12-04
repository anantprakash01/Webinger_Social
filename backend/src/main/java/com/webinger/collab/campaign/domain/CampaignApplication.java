package com.webinger.collab.campaign.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** campaign_applications (FR-41): one per creator per campaign; PENDING → ACCEPTED / REJECTED / WITHDRAWN. */
@Entity
@Table(name = "campaign_applications")
@Getter
@Setter
public class CampaignApplication {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private Long campaignId;

    @Column(name = "creator_user_id", nullable = false, updatable = false)
    private Long creatorUserId;

    @Column(nullable = false)
    private String pitch;

    @Column(name = "price_cents", nullable = false)
    private long priceCents;

    @Column(name = "delivery_days", nullable = false)
    private int deliveryDays;

    @Column(nullable = false)
    private String status;

    /** Set once accepted: the order it became (FR-42). */
    @Column(name = "order_public_id")
    private String orderPublicId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "decided_at")
    private Instant decidedAt;
}
