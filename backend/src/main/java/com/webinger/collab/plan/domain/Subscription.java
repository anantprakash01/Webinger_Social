package com.webinger.collab.plan.domain;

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
 * subscriptions (FR-66): a brand's paid plan. One per brand; removed when a cancelled plan ends (back to Free).
 * A lower plan or cycle waits in next_plan / next_cycle until the period ends.
 */
@Entity
@Table(name = "subscriptions")
@Getter
@Setter
public class Subscription {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "brand_user_id", nullable = false, updatable = false)
    private Long brandUserId;

    @Column(nullable = false)
    private String plan;

    /** MONTHLY or YEARLY. */
    @Column(nullable = false)
    private String cycle;

    @Column(name = "period_start", nullable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false)
    private Instant periodEnd;

    @Column(name = "cancel_at_period_end", nullable = false)
    private boolean cancelAtPeriodEnd;

    @Column(name = "next_plan")
    private String nextPlan;

    @Column(name = "next_cycle")
    private String nextCycle;

    /** The saved method renewals are charged to, e.g. "UPI · maya@okhdfc". */
    @Column(name = "method_label", nullable = false)
    private String methodLabel;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
