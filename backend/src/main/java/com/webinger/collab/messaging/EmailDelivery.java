package com.webinger.collab.messaging;

import com.webinger.collab.common.AppProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.domain.PageRequest;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends queued emails over SMTP with Spring's {@link JavaMailSender}: provider-neutral, so Amazon SES, SendGrid or
 * Mailpit is only configuration. Each email is sent and recorded in its own transaction, so one failure never
 * blocks the rest. Failures are retried with growing waits (1, 2, 4, 8 … minutes) and marked FAILED after the
 * last try. Run by {@link EmailJobs}; add ShedLock before running more than one instance.
 */
@Service
@EnableConfigurationProperties(MailSettings.class)
public class EmailDelivery {
    private static final Logger log = LoggerFactory.getLogger(EmailDelivery.class);

    private final OutboxMessageRepository outbox;
    private final JavaMailSender mail;
    private final MailSettings settings;
    private final AppProperties app;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final com.webinger.collab.common.monitoring.BusinessMetrics metrics;

    public EmailDelivery(OutboxMessageRepository outbox, JavaMailSender mail, MailSettings settings, AppProperties app, TransactionTemplate tx, Clock clock,
            com.webinger.collab.common.monitoring.BusinessMetrics metrics) {
        this.metrics = metrics;
        this.outbox = outbox;
        this.mail = mail;
        this.settings = settings;
        this.app = app;
        this.tx = tx;
        this.clock = clock;
    }

    public record Result(int sent, int failed, int skipped, int expired) {}

    /** RFC 2606 / 6761 reserved names: the demo accounts live there, and real mail to them would only bounce. */
    static boolean reservedDomain(String address) {
        int at = address.lastIndexOf('@');
        if (at < 0) return true;
        String d = address.substring(at + 1).toLowerCase(Locale.ROOT);
        return d.endsWith(".test") || d.endsWith(".invalid") || d.endsWith(".example") || d.endsWith(".localhost") || d.equals("localhost")
                || d.matches("(.+\\.)?example\\.(com|net|org)");
    }

    /** One run: every due email (up to the batch size). */
    public Result deliverDue() {
        if (!settings.enabled()) return new Result(0, 0, 0, 0);
        List<Long> ids = tx.execute(s -> outbox.dueEmails(clock.instant(), PageRequest.of(0, settings.batchSize())).stream().map(OutboxMessage::getId).toList());
        int sent = 0, failed = 0, skipped = 0, expired = 0;
        for (Long id : ids == null ? List.<Long>of() : ids) {
            String outcome = tx.execute(s -> deliverOne(id));
            if (outcome != null && !"GONE".equals(outcome)) metrics.email(outcome.toLowerCase(Locale.ROOT));
            switch (outcome == null ? "" : outcome) {
                case "SENT" -> sent++;
                case "FAILED", "RETRY" -> failed++;
                case "SKIPPED" -> skipped++;
                case "EXPIRED" -> expired++;
                default -> {}
            }
        }
        metrics.setOutboxPending(outbox.countByStatusAndChannel("PENDING", "EMAIL"));
        if (sent + failed + skipped + expired > 0) log.info("Email delivery: {} sent, {} failed, {} skipped, {} expired", sent, failed, skipped, expired);
        return new Result(sent, failed, skipped, expired);
    }

    private String deliverOne(Long id) {
        OutboxMessage m = outbox.findById(id).orElse(null);
        if (m == null || !"PENDING".equals(m.getStatus())) return "GONE";
        Instant now = clock.instant();
        if (m.getCreatedAt().isBefore(now.minus(settings.maxAge()))) {
            m.setStatus("EXPIRED");
            return "EXPIRED";
        }
        if (settings.skipReservedDomains() && reservedDomain(m.getToAddress())) {
            m.setStatus("SKIPPED");
            m.setLastError("Reserved test domain: not sent");
            return "SKIPPED";
        }
        m.setAttempts(m.getAttempts() + 1);
        try {
            mail.send(build(m));
            m.setStatus("SENT");
            m.setSentAt(now);
            m.setLastError(null);
            return "SENT";
        } catch (MailException | MessagingException e) {
            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            m.setLastError(why.length() > 500 ? why.substring(0, 500) : why);
            if (m.getAttempts() >= settings.maxAttempts()) {
                m.setStatus("FAILED");
                log.warn("Email {} to {} failed for good after {} tries: {}", m.getPublicId(), m.getToAddress(), m.getAttempts(), why);
                return "FAILED";
            }
            m.setNextAttemptAt(now.plus(Duration.ofMinutes(1L << (m.getAttempts() - 1))));
            return "RETRY";
        }
    }

    private MimeMessage build(OutboxMessage m) throws MessagingException {
        String url = EmailRenderer.absolute(app.webBaseUrl(), m.getLink());
        MimeMessage msg = mail.createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(msg, true, "UTF-8");
        h.setFrom(settings.from());
        h.setTo(m.getToAddress());
        h.setSubject(m.getSubject());
        h.setText(EmailRenderer.text(m.getBody(), url), EmailRenderer.html(m.getSubject(), m.getBody(), url));
        msg.setHeader("X-Webinger-Message-Id", m.getPublicId());
        return msg;
    }
}
