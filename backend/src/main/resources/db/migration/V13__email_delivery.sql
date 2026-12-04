-- Email delivery (SMTP through JavaMailSender): each outbox row tracks its delivery.
-- PENDING → SENT, or FAILED after the last retry; SKIPPED (reserved test domain, or not email) and EXPIRED (too old to send).
ALTER TABLE message_outbox ADD COLUMN status VARCHAR(10) NOT NULL DEFAULT 'PENDING';
ALTER TABLE message_outbox ADD COLUMN attempts INT NOT NULL DEFAULT 0;
ALTER TABLE message_outbox ADD COLUMN last_error VARCHAR(500);
ALTER TABLE message_outbox ADD COLUMN next_attempt_at DATETIME(6);
-- Rows written before delivery existed are history, not a backlog to send now.
UPDATE message_outbox SET status = 'SKIPPED';
CREATE INDEX ix_message_outbox_due ON message_outbox (status, channel, next_attempt_at);
