package com.webinger.collab.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** order_shipments (phase C): the product the brand ships to the creator, and when it arrived. */
@Entity
@Table(name = "order_shipments")
@Getter
@Setter
public class OrderShipment {
    @Id
    @Column(name = "order_id")
    private Long orderId;

    @Column(nullable = false)
    private String courier;

    @Column(name = "tracking_number", nullable = false)
    private String trackingNumber;

    @Column(name = "shipped_at", nullable = false)
    private Instant shippedAt;

    @Column(name = "received_at")
    private Instant receivedAt;
}
