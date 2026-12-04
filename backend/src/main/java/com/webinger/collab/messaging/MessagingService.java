package com.webinger.collab.messaging;

import com.webinger.collab.common.Ulid;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Queues outgoing messages in the outbox, inside the caller's transaction, so a message exists only if the change
 * that caused it was saved. {@link EmailDelivery} sends the emails over SMTP; SMS/WhatsApp wait for a provider
 * (CLAUDE.md §16). The demo outbox (GET /dev/outbox) shows the same rows.
 */
@Service
public class MessagingService {
    private final OutboxMessageRepository outbox;
    private final Clock clock;

    public MessagingService(OutboxMessageRepository outbox, Clock clock) {
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void email(String to, String subject, String body, String link) {
        queue("EMAIL", to, subject, body, link);
    }

    /** SMS or WhatsApp (FR-53). No provider yet (CLAUDE.md §16): they wait in the outbox like the mock's demo inbox. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void send(String channel, String to, String subject, String body, String link) {
        queue(channel, to, subject, body, link);
    }

    private void queue(String channel, String to, String subject, String body, String link) {
        Instant now = clock.instant();
        OutboxMessage m = new OutboxMessage();
        m.setPublicId(Ulid.next(now.toEpochMilli()));
        m.setChannel(channel);
        m.setToAddress(to);
        m.setSubject(subject);
        m.setBody(body);
        m.setLink(link);
        m.setCreatedAt(now);
        m.setStatus("PENDING");
        m.setNextAttemptAt(now);
        outbox.save(m);
    }
}
