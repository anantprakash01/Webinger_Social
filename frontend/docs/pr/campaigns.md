# Campaigns in the backend (Phase 1, Weeks 12–15, module 4)

> Builds on `chat-notifications`. Merge that PR first.

## What changes
- **Database (Flyway V6):** campaigns (with their platforms, niches and deliverables), applications (one per creator per campaign), invites (one per creator per campaign), and creators' reviews of brands.
- **Endpoints, matching the mock (FR-40 – FR-43):**
  - **Campaigns:**
    - `GET /campaigns`: brands see their own; creators see open ones, or the ones they applied to (`applied=true`) or were invited to (`invited=true`). Filters by platform and niche.
    - `POST /campaigns`: brands with a verified email. The deadline is 1 to 180 days ahead and the budget at least ₹500. Field messages are the same as the form's.
    - `GET /campaigns/{id}`: only the owning brand sees the applications and invites.
    - `POST /campaigns/{id}/close`: pending applications are declined; orders already placed continue.
  - **Applications:**
    - `POST /campaigns/{id}/applications`: approved creators only, one per campaign. A withdrawn application is re-sent rather than duplicated.
    - `POST /applications/{id}/accept`, with an `Idempotency-Key`: **places a CAMPAIGN order through the same checkout as packages (FR-42)**. The payment is checked for the exact total, and the creator still has 72 hours to accept. The order's platform is the creator's biggest account among the campaign's platforms. The brand's note is added to the brief.
    - `POST /applications/{id}/reject` and `/withdraw`.
  - **Invites (FR-43):** `POST /campaigns/{id}/invites` (once per creator, open campaigns only, not to creators who are away or have already applied) and `POST /invites/{id}/decline`. An invite shows as APPLIED once the creator applies.
  - **Creators rate brands (v2.5):** `POST /orders/{id}/brand-review`, once per completed order. The order page shows the review and the brand's rating; campaign cards show the brand's rating and plan ("Pro brand" badge).
- **Notifications:** new application, accepted, declined (also when a campaign closes), invited, and rated.
- **Demo:** three more invented brands (Copperleaf on Pro, Tidewell on Premium, Orbitfit on Free) and the mock's six campaigns, including Saltbay's open "Spring home refresh" with four applications (one from Leo) and a closed one.

## Checks
- `./mvnw test`: **222 tests pass** (11 new).
  - Ported from the campaign cases in `engagement.test.ts` and the invite and brand-review cases in `retention.test.ts`.
  - Plus: a retried hire with the same key returns the same order, a wrong payment changes nothing, campaigns are hidden from other brands, declining applications, declining invites, and invites need an open campaign.
- The full test run is also checked for unexpected server errors. This caught a 500 when closing a campaign that had invites but no applications; it is fixed and covered by a test.
- **Live check** on the running app: campaign lists for a creator (with plan badges) and for the brand (with application counts).

## Not yet
- Notifications by SMS or WhatsApp still only reach the outbox (no provider yet).
- **Next:** collaboration extras: drafts before posting, product shipping, deadline extensions and post metrics.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
