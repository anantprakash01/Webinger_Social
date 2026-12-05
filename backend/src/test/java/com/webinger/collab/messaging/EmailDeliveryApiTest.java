package com.webinger.collab.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import com.webinger.collab.support.ApiTest;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.TestPropertySource;

/** Email delivery over SMTP: a recording JavaMailSender stands in for the SMTP server. */
@TestPropertySource(properties = { "app.mail.enabled=true", "app.mail.from=Webinger Collab <no-reply@webinger.example>" })
class EmailDeliveryApiTest extends ApiTest {

    /** Records what would go to the SMTP server; addresses in `failFor` get an SMTP error instead. */
    static class RecordingMailSender implements JavaMailSender {
        final List<MimeMessage> sent = new ArrayList<>();
        final Set<String> failFor = new HashSet<>();
        private final Session session = Session.getInstance(new Properties());

        @Override
        public MimeMessage createMimeMessage() {
            return new MimeMessage(session);
        }

        @Override
        public MimeMessage createMimeMessage(InputStream contentStream) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void send(MimeMessage... messages) {
            for (MimeMessage m : messages) {
                try {
                    String to = ((InternetAddress) m.getAllRecipients()[0]).getAddress();
                    if (failFor.contains(to)) throw new MailSendException("421 Service not available, try again later");
                    m.saveChanges(); // as a real SMTP send does: sets the parts' content types
                } catch (jakarta.mail.MessagingException e) {
                    throw new MailSendException("bad message", e);
                }
                sent.add(m);
            }
        }

        @Override
        public void send(SimpleMailMessage... simpleMessages) {
            throw new UnsupportedOperationException();
        }
    }

    @TestConfiguration
    static class Smtp {
        @Bean
        @Primary
        RecordingMailSender recordingMailSender() {
            return new RecordingMailSender();
        }
    }

    @Autowired
    RecordingMailSender smtp;

    @Autowired
    EmailDelivery delivery;

    @Autowired
    OutboxMessageRepository outbox;

    @BeforeEach
    void clearSmtp() {
        smtp.sent.clear();
        smtp.failFor.clear();
        // Seeded demo messages are history; start every test from an empty queue (they go out in batches of 50).
        for (int i = 0; i < 20; i++) {
            var r = delivery.deliverDue();
            if (r.sent() + r.failed() + r.skipped() + r.expired() == 0) break;
        }
        smtp.sent.clear();
    }

    Res register(String email) throws Exception {
        return call("POST", "/auth/register", "{\"role\":\"BRAND\",\"name\":\"Asha Rao\",\"email\":\"" + email + "\",\"password\":\"Strongpass1!\",\"acceptTerms\":true}");
    }

    OutboxMessage lastTo(String email) {
        return outbox.findTop50ByToAddressOrderByIdDesc(email).getFirst();
    }

    static String partOf(MimeMessage m, String type) throws Exception {
        return find(m.getContent(), type);
    }

    private static String find(Object content, String type) throws Exception {
        if (content instanceof Multipart mp) {
            for (int i = 0; i < mp.getCount(); i++) {
                var part = mp.getBodyPart(i);
                if (part.isMimeType(type)) return part.getContent().toString();
                String inner = find(part.getContent(), type);
                if (inner != null) return inner;
            }
        }
        return null;
    }

    @Test
    void aSignUpSendsTheVerificationEmailWithAFullLinkInTextAndHtml() throws Exception {
        assertThat(register("asha@saltbay-new.in").status()).isEqualTo(201);
        var r = delivery.deliverDue();
        assertThat(r.sent()).isEqualTo(1);
        MimeMessage m = smtp.sent.getFirst();
        assertThat(((InternetAddress) m.getAllRecipients()[0]).getAddress()).isEqualTo("asha@saltbay-new.in");
        assertThat(((InternetAddress) m.getFrom()[0]).getAddress()).isEqualTo("no-reply@webinger.example");
        assertThat(m.getSubject()).isEqualTo("Confirm your email address");
        String text = partOf(m, "text/plain");
        String html = partOf(m, "text/html");
        assertThat(text).contains("Hi Asha Rao, confirm your email").containsPattern("Open: http://localhost:5173/verify-email\\?token=\\S+");
        assertThat(html).contains("href=\"http://localhost:5173/verify-email?token=").contains("Open Webinger Collab");
        OutboxMessage row = lastTo("asha@saltbay-new.in");
        assertThat(row.getStatus()).isEqualTo("SENT");
        assertThat(row.getSentAt()).isNotNull();
        assertThat(row.getAttempts()).isEqualTo(1);
        // Sent once only.
        assertThat(delivery.deliverDue().sent()).isZero();
    }

    @Test
    void htmlIsEscapedSoUserTextCannotInjectMarkup() {
        String html = EmailRenderer.html("Hi <b>", "Tom & Jerry <script>alert(1)</script>", "https://app.example/x?a=1&b=2");
        assertThat(html).doesNotContain("<script>").contains("&lt;script&gt;").contains("Tom &amp; Jerry").contains("href=\"https://app.example/x?a=1&amp;b=2\"");
        assertThat(EmailRenderer.absolute("https://collab.webinger.in/", "/orders/1")).isEqualTo("https://collab.webinger.in/orders/1");
        assertThat(EmailRenderer.absolute("https://collab.webinger.in", "https://elsewhere.in/x")).isEqualTo("https://elsewhere.in/x");
        assertThat(EmailRenderer.absolute("https://collab.webinger.in", null)).isNull();
    }

    @Test
    void reservedTestDomainsAreNeverSent() throws Exception {
        assertThat(register("someone@brand.test").status()).isEqualTo(201);
        long pending = outbox.countByStatusAndChannel("PENDING", "EMAIL");
        OutboxMessage queued = lastTo("someone@brand.test");
        var r = delivery.deliverDue();
        assertThat(r.skipped()).as("%s, pending before %d, row %s %s %s now %s", r, pending, queued.getStatus(), queued.getCreatedAt(), queued.getNextAttemptAt(),
                appClock.instant()).isEqualTo(1);
        assertThat(smtp.sent).isEmpty();
        assertThat(lastTo("someone@brand.test").getStatus()).isEqualTo("SKIPPED");
        assertThat(EmailDelivery.reservedDomain("a@example.com")).isTrue();
        assertThat(EmailDelivery.reservedDomain("a@mail.example.org")).isTrue();
        assertThat(EmailDelivery.reservedDomain("a@deleted.invalid")).isTrue();
        assertThat(EmailDelivery.reservedDomain("a@gmail.com")).isFalse();
        assertThat(EmailDelivery.reservedDomain("a@myexample.com")).isFalse();
    }

    @Test
    void aFailedSendIsRetriedWithGrowingWaitsThenMarkedFailed() throws Exception {
        smtp.failFor.add("flaky@saltbay-new.in");
        assertThat(register("flaky@saltbay-new.in").status()).isEqualTo(201);
        assertThat(delivery.deliverDue().failed()).isEqualTo(1);
        OutboxMessage row = lastTo("flaky@saltbay-new.in");
        assertThat(row.getStatus()).isEqualTo("PENDING");
        assertThat(row.getAttempts()).isEqualTo(1);
        assertThat(row.getLastError()).contains("421");
        assertThat(Duration.between(appClock.instant(), row.getNextAttemptAt())).isBetween(Duration.ofSeconds(59), Duration.ofSeconds(61));
        // Not again before the wait is over.
        assertThat(delivery.deliverDue().failed()).isZero();
        // 1, 2, 4, 8 minutes later: tries 2–5; the fifth failure is final.
        for (int wait : new int[] { 1, 2, 4, 8 }) {
            clock.advance(Duration.ofMinutes(wait).plusSeconds(1));
            assertThat(delivery.deliverDue().failed()).isEqualTo(1);
        }
        assertThat(row.getAttempts()).isEqualTo(5);
        assertThat(row.getStatus()).isEqualTo("FAILED");
        clock.advance(Duration.ofMinutes(30));
        assertThat(delivery.deliverDue().failed()).isZero();
        assertThat(smtp.sent).isEmpty();
    }

    @Test
    void aRecoveredServerDeliversOnTheNextTry() throws Exception {
        smtp.failFor.add("later@saltbay-new.in");
        register("later@saltbay-new.in");
        delivery.deliverDue();
        smtp.failFor.clear();
        clock.advance(Duration.ofMinutes(1).plusSeconds(1));
        assertThat(delivery.deliverDue().sent()).isEqualTo(1);
        assertThat(lastTo("later@saltbay-new.in").getStatus()).isEqualTo("SENT");
        assertThat(lastTo("later@saltbay-new.in").getLastError()).isNull();
    }

    @Test
    void emailsOlderThanADayExpireInsteadOfGoingOutLate() throws Exception {
        smtp.failFor.add("old@saltbay-new.in");
        register("old@saltbay-new.in");
        delivery.deliverDue();
        smtp.failFor.clear();
        clock.advance(Duration.ofHours(25));
        var r = delivery.deliverDue();
        assertThat(r.expired()).isGreaterThanOrEqualTo(1);
        assertThat(lastTo("old@saltbay-new.in").getStatus()).isEqualTo("EXPIRED");
        assertThat(smtp.sent).isEmpty();
    }
}
