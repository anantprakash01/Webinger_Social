package com.webinger.collab.chat.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** conversations: one per order (FR-50), or a pre-booking inquiry when `orderId` is null (v3.0). */
@Entity
@Table(name = "conversations")
@Getter
@Setter
public class Conversation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    @Column(name = "order_id", updatable = false)
    private Long orderId;

    @Column(name = "brand_user_id", nullable = false, updatable = false)
    private Long brandUserId;

    @Column(name = "creator_user_id", nullable = false, updatable = false)
    private Long creatorUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public boolean inquiry() {
        return orderId == null;
    }
}
