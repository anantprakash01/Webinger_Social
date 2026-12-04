package com.webinger.collab.promo.domain;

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
 * credits (v3.3): one change to a brand's promotional credit (welcome, reward, used on an order, returned). The
 * balance is the sum. Credits only lower order prices; they cannot be bought, withdrawn or transferred.
 */
@Entity
@Table(name = "credits")
@Getter
@Setter
public class Credit {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "delta_cents", nullable = false, updatable = false)
    private long deltaCents;

    /** REFERRAL_WELCOME, REFERRAL_REWARD, ORDER_USED, ORDER_RETURNED or ADMIN_GRANT. */
    @Column(nullable = false, updatable = false)
    private String reason;

    @Column(nullable = false, updatable = false)
    private String note;

    /** The order's public id, when the change belongs to one. */
    @Column(name = "order_ref", updatable = false)
    private String orderRef;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
