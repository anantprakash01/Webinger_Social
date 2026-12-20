# Webinger Collab — repository guide for Claude

One repository, two apps (decided 22 Nov 2026):

- `frontend/` — React app and in-browser mock API. **Read `frontend/CLAUDE.md` first**: it holds every product decision, requirement (FR ids), the order state machine, money rules and the current state.
- `backend/` — Spring Boot backend (Java 21, Spring Boot 4.2, MySQL 8, Flyway). Package `com.webinger.collab`.

## Rules for the backend

1. **Match the frontend exactly.** `frontend/docs/api/openapi.yaml` is the contract. The mock handlers in `frontend/src/api/mock/` are the reference behaviour: same paths under `/api/v1`, same JSON field names and nullability, same status codes, same problem+json `code` values, same validation messages where the UI shows them. When in doubt, read the mock handler and its `*.test.ts`, and port those tests.
2. Build module by module in the order of `frontend/CLAUDE.md` §11: foundation + auth → creators/search/vetting → orders/payments/ledger/payouts/chat/notifications/campaigns → admin, disputes, plans, promos, finance. Each module: Flyway migration → entities/repositories → service → controller → tests ported from the mock tests.
3. Money is `long` paise everywhere (fields keep the `Cents` suffix). Never `double`. Fees and taxes are copied onto the order at checkout. Every money movement is a balanced ledger transaction.
4. Errors are RFC 7807 `application/problem+json` with `type`, `title`, `status`, `detail`, `code` and, for 422, `errors: [{field, message}]` (see `common/web/ApiException` and `GlobalExceptionHandler`).
5. Module layout: `com.webinger.collab.<module>.{web,service,domain,repository}`. A module calls another module's service, never its repository.
6. Tests: JUnit 5 + MockMvc against H2 in MySQL mode (`test` profile); they must not need Docker. Keep migrations portable between MySQL 8 and H2.
7. Secrets never in code: `application.yml` reads them from the environment; dev defaults are clearly marked.

## Branches and pull requests

- Branch from the latest `main`; one module or feature per branch; open a PR with a full description (template: `frontend/docs/pr/*.md`), never a bare push. Ask before pushing.
- Commit messages reference FR ids; end with the Co-Authored-By line.

## Commands

- Backend: `cd backend && ./mvnw test` · run `./mvnw spring-boot:run -Dspring-boot.run.profiles=h2` (in-memory DB + demo accounts) or with MySQL via `docker compose up -d` (then set `APP_ALLOW_DEV_SECRETS=true`: outside the h2 and test profiles the API refuses to start with the development JWT/Razorpay/DB secrets or `COOKIE_SECURE=false` — `SecretsCheck`).
- UAT on a single VM: `deploy/uat/` (Docker Compose: Caddy with HTTPS and a site password, web app, API in demo mode, MySQL, Mailpit, monitoring). Runbook `deploy/uat/README.md`; after each deploy `node deploy/uat/smoke.mjs https://<domain> user:password`; full journey against it: `cd frontend && E2E_BASE_URL=https://<domain> E2E_BASIC_AUTH=user:password npx playwright test`. Images: `backend/Dockerfile`, `frontend/Dockerfile` (`npm run build:http`).
- Monitoring: `/actuator/health` (public; details for admins), `/actuator/info` (build), `/actuator/prometheus` (Basic auth `prometheus` / `METRICS_PASSWORD`, or an admin). Locally: `docker compose up -d prometheus alertmanager grafana` with the backend on the host (h2 profile) → Prometheus http://localhost:9090, alerts http://localhost:9093, Grafana http://localhost:3000 (admin / admin). JSON logs: `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`. Errors to Sentry: set `SENTRY_DSN`. Every response has `X-Request-Id`; the same id is on every log line of that request.
- Email: off by default. To see real emails locally: `docker compose up -d mailpit`, then run the backend with `MAIL_ENABLED=true` (add `MAIL_SKIP_RESERVED_DOMAINS=false` to include the demo accounts) and open http://localhost:8025. Production sets `MAIL_HOST/PORT/USERNAME/PASSWORD`, `MAIL_SMTP_AUTH=true`, `MAIL_STARTTLS=true` and `MAIL_FROM` (Amazon SES or SendGrid SMTP).
- CI: `.github/workflows/ci.yml` runs on every PR and push to `main`. Its four jobs must be green before merging: backend `mvnw verify`, frontend lint/contract/tests/`build:http`, both E2E journeys (mock, then the API JAR with the h2 profile), and the Docker image builds. On `main` it also uploads the images to `ghcr.io/anantprakash01/collab-{api,web}:<sha>` and, when green, deploys to UAT over SSH (`deploy/uat/deploy.sh`, then the smoke checks). The deploy is skipped until the repository variable `UAT_DEPLOY=true`. Setup and rollback: `deploy/uat/README.md` §3.
- Frontend: see `frontend/CLAUDE.md` (`npm test`, `npm run build`, `npm run check:contract`, …).
