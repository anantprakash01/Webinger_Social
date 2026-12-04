# Rate limiting in the backend (Phase 1, Weeks 16–18, module 7)

> Builds on `account-settings`. Merge that PR first. This completes Weeks 16–18.

## What changes
- **Limits from the requirements** (`frontend/CLAUDE.md` §5):
  - **Sign-in attempts:** 10 per 15 minutes per IP address, for password and Google sign-in, whether they succeed or not.
  - **Signed-in users:** 100 requests a minute each, whichever address they use.
  - **Anonymous callers:** 300 requests a minute per IP (public search and profiles). This one is not in §5; it protects the public pages.
- **Over the limit:** 429 `application/problem+json` with code `RATE_LIMITED`, a `Retry-After` header, and a plain message: "Too many sign-in attempts. Try again in 15 minutes." or "Too many requests. Slow down and try again in 51 seconds."
- **Not counted:** uploaded files (`GET /files/**`), health checks, the WebSocket handshake, Swagger, and the demo-only `/dev` endpoints.
- **How it works:**
  - A filter in the security chain, after the JWT filter so it knows the user.
  - Each counter is a sliding window that keeps the times of recent requests. That is exact, and small at these limits.
  - Quiet callers are forgotten every 5 minutes.
  - No new dependency: Bucket4j isn't in the build.
- **Configuration** (`app.rate-limit.*` in `application.yml`):
  - `enabled`, `per-user-per-minute`, `anonymous-per-minute`, `logins-per-ip`, `login-window`.
  - Off in the `test` profile, because tests sign in many times from one address.
  - 60 sign-ins per 15 minutes in the `h2` and `demo` profiles, because the demo bar's "View as" signs in on every switch.

## Before production
- The counters live in each instance's memory. With more than one instance, move them to Redis (the same step as the chat relay).
- Behind a load balancer, set `server.forward-headers-strategy` so the client's real IP address is used.
- The web app makes several calls per screen. Watch for 429s during the browser check; 100 a minute per user is the §5 figure.

## Checks
- `./mvnw test`: **277 tests pass** (5 new):
  - `SlidingWindowLimiterTest`: the window slides, the wait is rounded up, a refused request doesn't count, keys are independent, and quiet keys are swept.
  - `RateLimitApiTest`, with small limits switched on:
    - Sign-ins are limited per address, including Google sign-in; another address is unaffected; the limit resets after 15 minutes.
    - Each user has their own allowance, which resets after a minute.
    - Anonymous callers are limited per address; files and health checks are not counted.
- No test triggered an unexpected server error.
- **Live check** on the running app: 105 quick `GET /me` calls from one user gave 100 × 200, then 429 with `Retry-After`.

## Next
- Switch the frontend to `VITE_API_MODE=http` and check every screen in the browser against the API.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
