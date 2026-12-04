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

/** order_extensions (phase C): a request for more time; the due date moves only when the brand accepts. */
@Entity
@Table(name = "order_extensions")
@Getter
@Setter
public class OrderExtension {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "extra_days", nullable = false, updatable = false)
    private int extraDays;

    @Column(nullable = false, updatable = false)
    private String reason;

    /** PENDING, ACCEPTED or DECLINED. */
    @Column(nullable = false)
    private String status;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "new_due_at", nullable = false, updatable = false)
    private Instant newDueAt;
}
