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

/** campaign_invites (FR-43): a brand asks a creator to apply. Shown as APPLIED once the creator has applied. */
@Entity
@Table(name = "campaign_invites")
@Getter
@Setter
public class CampaignInvite {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private Long campaignId;

    @Column(name = "creator_user_id", nullable = false, updatable = false)
    private Long creatorUserId;

    @Column(updatable = false)
    private String message;

    /** INVITED or DECLINED. */
    @Column(nullable = false)
    private String status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
