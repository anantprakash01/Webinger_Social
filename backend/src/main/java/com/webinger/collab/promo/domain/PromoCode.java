package com.webinger.collab.promo.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** promo_codes (v3.3): a platform-funded discount, a percentage (with an optional cap) or a flat amount. */
@Entity
@Table(name = "promo_codes")
@Getter
@Setter
public class PromoCode {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** promo_… */
    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    /** Upper case, 4–20 letters and numbers. */
    @Column(nullable = false, updatable = false)
    private String code;

    @Column(nullable = false)
    private String description;

    /** PERCENT or FLAT. */
    @Column(nullable = false)
    private String kind;

    @Column(name = "percent_bps")
    private Integer percentBps;

    @Column(name = "flat_cents")
    private Long flatCents;

    @Column(name = "max_discount_cents")
    private Long maxDiscountCents;

    /** On the creator's price (before fees and taxes). */
    @Column(name = "min_order_cents")
    private Long minOrderCents;

    @Column(name = "first_order_only", nullable = false)
    private boolean firstOrderOnly;

    @Column(name = "max_redemptions")
    private Integer maxRedemptions;

    /** Last day the code works (inclusive, UTC). */
    @Column(name = "valid_until")
    private LocalDate validUntil;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
