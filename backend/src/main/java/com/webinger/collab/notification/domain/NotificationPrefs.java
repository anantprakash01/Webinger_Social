package com.webinger.collab.notification.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** notification_prefs (FR-53): a phone number and, per category, which channels to use. */
@Entity
@Table(name = "notification_prefs")
@Getter
@Setter
public class NotificationPrefs {
    @Id
    @Column(name = "user_id")
    private Long userId;

    /** +91 and 10 digits; needed for SMS and WhatsApp. */
    private String phone;

    @ElementCollection
    @CollectionTable(name = "notification_pref_channels", joinColumns = @JoinColumn(name = "user_id"))
    private List<Channels> channels = new ArrayList<>();

    @Embeddable
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Channels {
        @Column(nullable = false)
        private String category;

        @Column(nullable = false)
        private boolean email;

        @Column(nullable = false)
        private boolean sms;

        @Column(nullable = false)
        private boolean whatsapp;
    }
}
