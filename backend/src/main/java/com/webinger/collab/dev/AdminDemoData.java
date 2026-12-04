package com.webinger.collab.dev;

import com.webinger.collab.admin.domain.Report;
import com.webinger.collab.admin.repository.ReportRepository;
import com.webinger.collab.common.Ulid;
import com.webinger.collab.user.domain.User;
import java.time.Duration;
import java.time.Instant;

/**
 * Demo reports for the admin queue (FR-85), as in the mock's seed/admin.ts: Leo's masked chat message (off-platform
 * payment), a suspected fake creator account, and an older brand report that was dismissed. Invented content only.
 */
class AdminDemoData {
    private final ReportRepository reports;

    AdminDemoData(ReportRepository reports) {
        this.reports = reports;
    }

    void seed(User saltbay, User leo, User admin, String maskedMessageId, String suspiciousUsername, Instant now) {
        if (maskedMessageId != null) {
            save(saltbay, "MESSAGE", maskedMessageId, "OFF_PLATFORM_PAYMENT", "Creator tried to share a phone number to arrange things outside the platform.", now, 10, null, null);
        }
        save(saltbay, "CREATOR", suspiciousUsername, "FAKE_ACCOUNT", "Follower count looks bought — engagement on recent posts is almost zero.", now, 30, null, null);
        save(leo, "BRAND", saltbay.getPublicId(), "SPAM", "Sent the same brief three times.", now, 400, admin, "Duplicate orders were cancelled by the brand; no abuse.");
    }

    private void save(User reporter, String type, String targetId, String reason, String details, Instant now, int hoursAgo, User resolver, String note) {
        Instant at = now.minus(Duration.ofHours(hoursAgo));
        Report r = new Report();
        r.setPublicId(Ulid.next(at.toEpochMilli()));
        r.setReporterId(reporter.getId());
        r.setTargetType(type);
        r.setTargetId(targetId);
        r.setReason(reason);
        r.setDetails(details);
        r.setCreatedAt(at);
        if (resolver == null) {
            r.setStatus("OPEN");
        } else {
            r.setStatus("DISMISSED");
            r.setResolvedAt(at.plus(Duration.ofHours(20)));
            r.setResolvedBy(resolver.getId());
            r.setResolutionNote(note);
        }
        reports.save(r);
    }
}
