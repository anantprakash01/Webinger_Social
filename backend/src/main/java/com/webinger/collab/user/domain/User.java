package com.webinger.collab.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** users (CLAUDE.md §7). `publicId` is the id the API shows. */
@Entity
@Table(name = "users")
@Getter
@Setter
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false, length = 26)
    private String publicId;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserStatus status;

    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "google_sub")
    private String googleSub;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "avatar_url")
    private String avatarUrl;

    @Column(name = "last_active_at")
    private Instant lastActiveAt;

    @Column(name = "deletion_scheduled_for")
    private Instant deletionScheduledFor;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** v3.3: this person's invite code, given out the first time they open Referrals. */
    @Column(name = "referral_code")
    private String referralCode;

    /** v3.3: who invited them (same role), if anyone. */
    @Column(name = "referred_by")
    private Long referredBy;

    /** v3.3: when their inviter was rewarded for their first completed order (once). */
    @Column(name = "referral_rewarded_at")
    private Instant referralRewardedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }
}
