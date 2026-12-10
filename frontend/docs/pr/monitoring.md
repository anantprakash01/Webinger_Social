# Monitoring in the backend: logs, metrics, errors and alerts

> Builds on `email-delivery`. Merge that PR first.

## What changes

### Logs (SLF4J + Logback, Spring Boot's built-in structured logging)
- **Request ids:** `RequestIdFilter` gives every request an id and returns it in the `X-Request-Id` header. A well-formed id from a load balancer is kept; anything else is replaced.
- **On every log line:** the id goes into the SLF4J MDC, and the JWT filter adds the signed-in user's public id (`userId`). Both appear on every line logged while handling that request.
- **Text logs** (default): `logging.pattern.correlation` prints `[requestId]` on each line.
- **JSON logs** (production): set `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs` (or `logstash`). Each line becomes one JSON object, with `requestId` and `userId` as fields and the stack trace inside. No extra library is needed.

### Metrics (Micrometer + Actuator)
- **`/actuator/prometheus`:** readable with HTTP Basic auth (`prometheus` / `METRICS_PASSWORD`) or by a signed-in admin (`MetricsAccess`). Without a password, only admins can read it. The `h2` profile uses a dev-only default password that matches the local Prometheus.
- **Automatic metrics:** requests per endpoint with p95/p99 histograms, JVM memory and threads, and the database connection pool.
- **Our own `collab_*` metrics** (`BusinessMetrics`):
  - order events by type;
  - refunds (paise);
  - failed payments by reason (declined, signature, amount mismatch);
  - email outcomes, and the pending-email backlog;
  - rate-limited requests by kind;
  - unexpected errors;
  - reconciliation mismatches (`FinanceJobs` runs the 7 checks every 5 minutes and logs each mismatch);
  - when each scheduled job last finished.
- **No personal data in metrics:** tag values are fixed words only, never ids, emails or amounts.
- **`/actuator/health`:** public status, with details (database, disk, mail) for admins only. Liveness and readiness probes are on. The SMTP check only runs when email is on.
- **`/actuator/info`:** build version and time (Maven `build-info`).

### Errors (Sentry)
- `sentry-spring-boot-4`. Nothing is sent until `SENTRY_DSN` is set, and no personal data is sent.
- Unexpected errors are sent with the request id as a tag. They are also logged and counted.

### Alerts and dashboards (local stack, `backend/monitoring/`)
- `docker compose up -d prometheus alertmanager grafana` runs:
  - **Prometheus** at http://localhost:9090, scraping the API on the host;
  - **Alertmanager** at http://localhost:9093, which logs alerts only until an email or Slack receiver is added in `alertmanager.yml`;
  - **Grafana** at http://localhost:3000 (dev login admin / admin), with the "Webinger Collab — API" dashboard already set up.
- **10 alert rules:**
  - API down;
  - 5xx rate above 1%;
  - unexpected errors;
  - slow checkout (p95 above 2 s) and slow search (p95 above 500 ms, CLAUDE.md §5);
  - ledger mismatch (the launch gate);
  - a spike in payment verification failures;
  - emails failing or piling up;
  - a scheduled job that stopped;
  - a sign-in rate-limiting spike.
- **Dashboard (14 panels):**
  - error rate, ledger mismatches, emails waiting and unexpected errors;
  - requests by status and the slowest endpoints;
  - orders, failed payments, emails and refunds per hour;
  - job freshness and rate limiting;
  - JVM heap and database connections.

### Also
- The plan-renewal and account-deletion jobs, like the others, report when they last ran.

## Checks
- `./mvnw test`: **290 tests pass** (7 new in `MonitoringApiTest`):
  - a malformed `Accept` header answers 406 and doesn't count as an unexpected error;
  - request ids are set, kept when well-formed, and replaced when not;
  - health is public, and only admins see the details; liveness, readiness and info work;
  - metrics access: anonymous 401, brand 403, admin 200, Prometheus with the password 200;
  - the scrape contains the HTTP histograms, JVM, connection pool and `collab_*` metrics, and endpoints appear without `/api/v1` (`uri="/fees"`), as the alert rules expect;
  - declined payments and order events are counted;
  - a 500 is counted and gets a plain answer;
  - job timestamps are published.
- **JSON logs:** checked by running with `logging.structured.format.console=ecs`. The ECS JSON line carried the request and user ids, and the 500's stack trace sat inside the JSON. I didn't keep that as an automated test, because Spring Boot sets up logging once per JVM, so its result depended on which test class ran first.
- **The stack, run locally** (`docker compose up -d prometheus alertmanager grafana`, backend on the h2 profile):
  - the Prometheus target is up;
  - all 10 alert rules load and evaluate, and none fire;
  - `collab_*` metrics, job timestamps and per-endpoint request rates can be queried;
  - Alertmanager is ready;
  - Grafana has the Prometheus data source and the dashboard, and its queries return data.
- **Found by running it:** Prometheus 3.1's default `Accept` header repeats `escaping=allow-utf-8` on one entry. Spring rejects that, so every scrape failed with a 500 and `ApiDown` went pending.
  - `prometheus.yml` now sets `scrape_protocols` (OpenMetrics 1.0.0, then the classic text format), so that header is never sent.
  - The backend answers a bad `Accept` header with 406 instead of an unexpected 500, so it no longer goes to Sentry or raises `UnexpectedErrors`.
  - A test sends the exact header Prometheus sent.
- **One intermittent failure:** `EmailDeliveryApiTest.reservedTestDomainsAreNeverSent` failed once in a full run and passed in the next. The setup now drains the whole email queue, and the assertion prints the queue state if it fails again.

## Before production
- Set `METRICS_PASSWORD`, and keep `/actuator/prometheus` off the public internet (Prometheus on the internal network).
- Set `SENTRY_DSN` and `SENTRY_ENVIRONMENT`, and `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`. Ship the logs to CloudWatch or Loki.
- Add a receiver (email, Slack or PagerDuty) in `alertmanager.yml`, or use Grafana alerting.
- Frontend errors in Sentry (the React SDK) are a separate small step.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
