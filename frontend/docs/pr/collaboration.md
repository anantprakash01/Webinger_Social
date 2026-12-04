# Collaboration extras in the backend (Phase 1, Weeks 12–15, module 5)

> Builds on `campaigns`. Merge that PR first. This completes Weeks 12–15.

## What changes
- **Database (Flyway V7):** drafts (with their items), shipments, requests for more time, and post results on delivered items.
- **Endpoints, matching the mock** (launch-readiness phase C, `handlers/collab.ts`):
  - **Drafts before posting:**
    - `POST /orders/{id}/drafts`: the creator, while the order is in progress, one draft waiting at a time.
    - `POST /orders/{id}/drafts/{draftId}/review`: the brand approves, or asks for changes with a note of at least 10 characters. Drafts don't count as revisions.
  - **Product shipping:**
    - `PUT /orders/{id}/shipment`: the brand adds the courier and tracking number, only when the brief needs shipping. It can be corrected until the product arrives.
    - `POST /orders/{id}/shipment/received`: the creator confirms it arrived.
  - **More time:**
    - `POST /orders/{id}/extension`: the creator asks for 1 to 14 more days, one request at a time.
    - `POST /orders/{id}/extension/review`: the due date moves only when the brand accepts.
  - **Post results:** `PUT /orders/{id}/deliveries/{deliveryId}/metrics`: views, likes, comments, and optionally shares and reach, on a delivered post link.
- **The rules:** none of these change the order's status or move money; the state machine stays the only path for that. Each adds a timeline event and notifies the other side, worded as in the mock's `notify.ts`.
- **Order page and dashboard:** the order detail now includes `drafts`, `shipment`, `extension` and post results. The brand dashboard shows post results on delivered posts.

## Checks
- `./mvnw test`: **228 tests pass** (6 new), ported from `collab.test.ts`:
  - drafts approved or sent back, with escrow unchanged;
  - shipping only when needed, corrected until received, receipt confirmed once;
  - the due date moves only on acceptance;
  - post results only on post links, shown on the dashboard;
  - roles, and other people's orders.
- No test triggered an unexpected server error.
- **Live check** on the running app: a creator shared a draft over HTTP.

## Not yet
- Weeks 16–18 (launch readiness) are next: admin tools, the dispute workflow, plans, promo codes and referrals, finance, account settings and rate limiting.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
