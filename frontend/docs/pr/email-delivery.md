# Email delivery over SMTP in the backend

> Builds on `frontend-http`. Merge that PR first.

## Why
Until now emails only went into the database outbox (`message_outbox`) and never left the server. Spring's `JavaMailSender` is an SMTP client; it still needs an SMTP server to deliver to real inboxes. This adds the sender and keeps the provider a configuration choice:
- **Locally:** Mailpit, which shows every email in a local web inbox and delivers nothing.
- **Production:** Amazon SES (Mumbai region) or SendGrid. Only configuration changes, not code.

## What changes
- **Dependency:** `spring-boot-starter-mail`.
- **Database (Flyway V13):** the outbox gets `status`, `attempts`, `last_error` and `next_attempt_at`. Rows written before this are marked SKIPPED, so they are history, not a backlog to send.
- **`EmailDelivery`:** every 10 seconds (`EmailJobs`), sends due emails with `JavaMailSender`.
  - **Format:** each email has a plain-text and an HTML part. App links (`/verify-email?token=…`) become full links using `WEB_BASE_URL`. User text is HTML-escaped.
  - **Isolation:** each email is sent and recorded in its own transaction, so one failure never blocks the rest.
  - **Retries:** after 1, 2, 4 and 8 minutes; after the 5th failure the email is marked FAILED, with the last error kept.
  - **Never sent late:** emails older than 24 hours are EXPIRED, because a stale verification link helps no one.
  - **Reserved test domains** (`.test`, `.invalid`, `.example`, `example.com/.net/.org`, which the demo accounts use) are SKIPPED, unless `MAIL_SKIP_RESERVED_DOMAINS=false`.
- **Off by default** (`MAIL_ENABLED=false`), so a dev machine never sends by accident.
- **Settings:** the SMTP server comes from the environment: `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_SMTP_AUTH`, `MAIL_STARTTLS` and `MAIL_FROM`.
- **`docker-compose.yml`:** a `mailpit` service (SMTP on 1025, inbox at http://localhost:8025).
- **Also:** the plan-renewal and account-deletion jobs now honour `app.jobs-enabled`, like the other jobs.

## Settings for production (Amazon SES example)
```
MAIL_ENABLED=true
MAIL_HOST=email-smtp.ap-south-1.amazonaws.com
MAIL_PORT=587
MAIL_USERNAME=<SES SMTP username>
MAIL_PASSWORD=<SES SMTP password>
MAIL_SMTP_AUTH=true
MAIL_STARTTLS=true
MAIL_FROM=Webinger Collab <no-reply@your-domain>
WEB_BASE_URL=https://your-domain
```
Before going live:
- Verify the sending domain in SES and add the SPF, DKIM and DMARC DNS records.
- Request production access; a new SES account can only send to verified addresses.

## Checks
- `./mvnw test`: **283 tests pass** (6 new in `EmailDeliveryApiTest`, with a recording `JavaMailSender` in place of the SMTP server):
  - a sign-up's verification email: text and HTML, full link, From address, sent once;
  - HTML escaping and absolute links;
  - reserved domains are skipped;
  - retries with growing waits, then FAILED;
  - a recovered server delivers on the next try;
  - emails older than a day expire.
- **Real SMTP check:** a second backend with `MAIL_ENABLED=true` sent to a local SMTP catcher.
  - The first run sent 42 emails (the demo data's notification emails plus a new sign-up's verification email).
  - The verification email arrived as multipart text + HTML with the full link.
  - Docker Desktop wasn't running, so Mailpit itself wasn't tried; it speaks the same SMTP.

## Not yet
- **SMS and WhatsApp** still wait in the outbox: they need a provider (MSG91, Gupshup or Twilio; Meta for WhatsApp) and DLT template registration.
- **Bounce and complaint handling** (SES notifications to suppress bad addresses).
- **ShedLock** before running more than one instance.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
