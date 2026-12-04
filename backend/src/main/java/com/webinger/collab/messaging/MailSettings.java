package com.webinger.collab.messaging;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Email delivery (app.mail.*). The SMTP server itself is Spring's spring.mail.* (host, port, username, password),
 * read from the environment: Amazon SES or SendGrid in production, Mailpit locally.
 *
 * @param enabled             send at all (MAIL_ENABLED); off by default, so nothing leaves a dev machine by accident
 * @param from                the From header, e.g. "Webinger Collab &lt;no-reply@yourdomain&gt;" (a verified sender)
 * @param batchSize           emails per run
 * @param maxAttempts         tries before an email is marked FAILED
 * @param maxAge              older pending emails are EXPIRED instead of sent late (a stale link helps no one)
 * @param skipReservedDomains never send to .test, .invalid, .example or example.com/.net/.org (demo accounts)
 */
@ConfigurationProperties(prefix = "app.mail")
public record MailSettings(Boolean enabled, String from, Integer batchSize, Integer maxAttempts, Duration maxAge, Boolean skipReservedDomains) {
    public MailSettings {
        if (enabled == null) enabled = false;
        if (from == null || from.isBlank()) from = "Webinger Collab <no-reply@webinger.example>";
        if (batchSize == null) batchSize = 50;
        if (maxAttempts == null) maxAttempts = 5;
        if (maxAge == null) maxAge = Duration.ofHours(24);
        if (skipReservedDomains == null) skipReservedDomains = true;
    }
}
