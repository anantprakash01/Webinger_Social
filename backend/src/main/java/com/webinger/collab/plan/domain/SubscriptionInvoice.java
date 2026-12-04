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

/** subscription_invoices (FR-66): one tax invoice per plan charge. Its ledger reference is sub_&lt;publicId&gt;. */
@Entity
@Table(name = "subscription_invoices")
@Getter
@Setter
public class SubscriptionInvoice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** sinv_… */
    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    /** WC/2026-27/S0001 */
    @Column(nullable = false, updatable = false)
    private String number;

    @Column(name = "brand_user_id", nullable = false, updatable = false)
    private Long brandUserId;

    @Column(nullable = false, updatable = false)
    private String plan;

    @Column(nullable = false, updatable = false)
    private String cycle;

    @Column(name = "period_start", nullable = false, updatable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private Instant periodEnd;

    @Column(name = "price_cents", nullable = false, updatable = false)
    private long priceCents;

    @Column(name = "gst_cents", nullable = false, updatable = false)
    private long gstCents;

    @Column(name = "intra_state", nullable = false, updatable = false)
    private boolean intraState;

    @Column(name = "method_label", nullable = false, updatable = false)
    private String methodLabel;

    /** NEW, UPGRADE or RENEWAL. */
    @Column(nullable = false, updatable = false)
    private String kind;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
