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

/** messages: stored already masked while contact details are hidden (FR-51). One optional attachment (v2.5). */
@Entity
@Table(name = "messages")
@Getter
@Setter
public class Message {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private String publicId;

    @Column(name = "conversation_id", nullable = false, updatable = false)
    private Long conversationId;

    @Column(name = "sender_user_id", nullable = false, updatable = false)
    private Long senderUserId;

    @Column(nullable = false, updatable = false)
    private String body;

    @Column(nullable = false, updatable = false)
    private boolean masked;

    @Column(name = "attachment_url", updatable = false)
    private String attachmentUrl;

    @Column(name = "attachment_name", updatable = false)
    private String attachmentName;

    @Column(name = "attachment_type", updatable = false)
    private String attachmentType;

    @Column(name = "attachment_size_bytes", updatable = false)
    private Long attachmentSizeBytes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** When the other participant read it. */
    @Column(name = "read_at")
    private Instant readAt;
}
