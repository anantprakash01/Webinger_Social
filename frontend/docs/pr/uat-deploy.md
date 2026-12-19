# UAT on a single VM: Docker images, Compose stack, HTTPS, site password, noindex

> Builds on `seo-discovery`. Merge that PR first. UAT then deploys from `main` (runbook: `deploy/uat/README.md`).

## Why
The app was complete and tested, but nothing could run it on a server: no images, no proxy, no deployment config. Nothing stopped a server from starting with the development secrets from `application.yml`. And a public test site would have been indexed by Google.

## What changes

### Images
- **`backend/Dockerfile`:** builds the JAR with Maven, using a BuildKit cache for the Maven repository. Runs on `eclipse-temurin:21-jre` as a non-root user, with uploads in `/data/uploads` and the heap following the container's memory limit.
- **`frontend/Dockerfile`:** runs `npm run build:http`, a new script that builds against the real API and never the in-browser mock. The runtime image has production dependencies only and serves with `react-router-serve` on 3000 as the `node` user.

### `deploy/uat/` (one VM, Docker Compose)
- **`docker-compose.yml`:** Caddy, frontend, backend (demo profile), MySQL 8.4, Mailpit, Prometheus, Alertmanager and Grafana.
  - Only Caddy is published.
  - Monitoring listens on the VM's `127.0.0.1` (SSH tunnel).
  - Memory limits suit a 4 GB VM.
  - Every required setting fails fast with a clear message if missing.
- **`Caddyfile`:**
  - automatic HTTPS;
  - a site password (basic auth) on every page and on `/mailpit/`;
  - `/api/*` and `/ws` have no site password, because the app sends its own `Authorization` header; `/ws` is rewritten to `/api/v1/ws`;
  - `/api/v1/actuator/prometheus` answers 404 from outside;
  - `X-Robots-Tag: noindex, nofollow` on everything.
- **`prometheus.yml`:** scrapes `backend:8080`. The password comes from `METRICS_PASSWORD`, written to a file at start, because Prometheus can't read environment variables.
- **`.env.example`:** every setting, with how to generate it. The real `.env` is gitignored.
- **`smoke.mjs`:** 8 checks to run after each deploy:
  - the site password;
  - noindex and robots;
  - API health;
  - metrics hidden;
  - sign-in and a Secure cookie;
  - server-rendered pages with the right address;
  - Mailpit;
  - the WebSocket route.
- **`README.md`:** the runbook. It covers VM size and DNS, first deploy, updates, testers' links, monitoring tunnel, logs, backup and restore, resetting demo data, and what production needs beyond UAT.

### Code
- **Backend `SecretsCheck`:** the API refuses to start when any of these is still a development value: `JWT_SECRET` (dev key, or under 32 characters), `RAZORPAY_KEY_SECRET`, `DB_PASSWORD`, or `COOKIE_SECURE=false`. The error lists every problem. The h2 and test profiles allow them; a local MySQL run sets `APP_ALLOW_DEV_SECRETS=true`.
- **`SITE_NOINDEX=true` (frontend server):** `robots.txt` becomes `Disallow: /` with no sitemap line, and every server-rendered page sends `X-Robots-Tag: noindex, nofollow`, even without Caddy.
- **`routeDiscovery: { mode: 'initial' }`:** found by running the E2E journey against the production build. After signing out of a workspace, React Router's on-demand route discovery looped on `/__manifest?paths=/login` (thousands of cancelled requests), and the page never left the loading screen. The route list is small, so it now ships with the first page. The dev server doesn't work this way, which is why every earlier test passed.
- **Playwright against a deployed site:** with `E2E_BASE_URL`, no local server starts, `E2E_BASIC_AUTH` passes the site password, and the spec uses the real-API path.

## Checks
- **The UAT stack locally** (`UAT_DOMAIN=localhost`; Caddy's local certificate):
  - **Startup:** the images build; all 8 services start; the API passes `SecretsCheck`, applies all 13 migrations on MySQL 8.4 and loads the demo data.
  - **`node deploy/uat/smoke.mjs https://localhost tester:…`:** all 8 checks pass.
  - **Full E2E journey through Caddy on MySQL** (sign-up → verification email → onboarding with a real upload → approval → UPI payment → accept → deliver → approve → instant withdrawal): passes in 26 s.
  - **After the journey:** the admin finance reconciliation is OK with 0 mismatches; 51 emails are in Mailpit; Prometheus target `collab-api` is up; Grafana answers on the VM's localhost.
- **Backend: 296 tests pass** (4 new in `SecretsCheckTest`).
- **Frontend: 310 tests pass** (1 new: robots on a noindex site). `tsc` and ESLint clean. E2E passes in mock mode and against the dev API.
- **Two failures on this machine were network, not code:** a Maven Central download was cut off mid-file, and Docker Hub had one DNS failure. Retrying fixed both.

## Before using it
1. **Merge into `main`**, in order: `monitoring`, `seo-ssr`, `seo-landing-legal`, `pricing-page`, `seo-discovery`, then this.
2. **Create the VM** (2 vCPU / 4 GB), point a DNS name at it, and open ports 22, 80 and 443.
3. **Follow `deploy/uat/README.md` §2**, then run `smoke.mjs` and the E2E journey against the real address.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
