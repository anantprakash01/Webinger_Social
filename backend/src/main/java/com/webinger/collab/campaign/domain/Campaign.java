package com.webinger.collab.campaign.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

/** campaigns (FR-40): a brand's open call; creators apply with a pitch and a price until the deadline. */
@Entity
@Table(name = "campaigns")
@Getter
@Setter
public class Campaign {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    @Column(name = "brand_user_id", nullable = false, updatable = false)
    private Long brandUserId;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private String brief;

    @ElementCollection
    @CollectionTable(name = "campaign_platforms", joinColumns = @JoinColumn(name = "campaign_id"))
    @OrderColumn(name = "idx")
    @Column(name = "platform")
    @BatchSize(size = 50)
    private List<String> platforms = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "campaign_niches", joinColumns = @JoinColumn(name = "campaign_id"))
    @OrderColumn(name = "idx")
    @Column(name = "niche")
    @BatchSize(size = 50)
    private List<String> niches = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "campaign_deliverables", joinColumns = @JoinColumn(name = "campaign_id"))
    @OrderColumn(name = "idx")
    @Column(name = "deliverable")
    @BatchSize(size = 50)
    private List<String> deliverables = new ArrayList<>();

    @Column(name = "budget_per_creator_cents", nullable = false)
    private long budgetPerCreatorCents;

    /** Last day to apply (inclusive). */
    @Column(nullable = false)
    private LocalDate deadline;

    /** OPEN or CLOSED. */
    @Column(nullable = false)
    private String status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    /** Open: status OPEN and the deadline has not passed. */
    public boolean isOpenOn(LocalDate today) {
        return "OPEN".equals(status) && !deadline.isBefore(today);
    }
}
