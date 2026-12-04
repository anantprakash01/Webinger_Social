package com.webinger.collab.order.domain;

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
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** order_drafts (phase C): a draft the creator shares before posting; PENDING → APPROVED / CHANGES_REQUESTED. */
@Entity
@Table(name = "order_drafts")
@Getter
@Setter
public class OrderDraft {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @ElementCollection
    @CollectionTable(name = "order_draft_items", joinColumns = @JoinColumn(name = "draft_id"))
    @OrderColumn(name = "idx")
    private List<DraftItem> items = new ArrayList<>();

    @Column(updatable = false)
    private String note;

    @Column(nullable = false)
    private String status;

    private String feedback;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @jakarta.persistence.Embeddable
    @Getter
    @Setter
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class DraftItem {
        @Column(nullable = false)
        private String type;

        @Column(nullable = false)
        private String url;

        private String name;
    }
}
