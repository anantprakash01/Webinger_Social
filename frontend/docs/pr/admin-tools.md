# Admin tools in the backend (Phase 1, Weeks 16–18, module 1)

> Builds on `collaboration`. Merge that PR first.

## What changes
- **Database (Flyway V8):** a `reports` table (who reported what, why, and how it was resolved).
- **Endpoints, matching the mock** (`handlers/admin.ts`). Every `/admin` call is for admins only; anyone else gets 403 `ROLE_NOT_ALLOWED`.
  - `GET /admin/summary`: counts of creators waiting for vetting, open disputes and open reports.
  - **Users (FR-82):**
    - `GET /admin/users`: search by name or email, filter by role and status, newest first. Each row shows the company or username and the number of orders.
    - `PATCH /admin/users/{id}`: suspend, ban or reactivate, with a reason. Suspending or banning ends the person's sessions and removes a creator from search and from their public profile. Admins cannot change their own status (`SELF_CHANGE`).
  - **View as (FR-82):** `POST /admin/users/{id}/impersonate` returns a read-only session: an access token only, with `impersonatedBy` set to the admin's name.
    - Every change made through it answers 403 `READ_ONLY_IMPERSONATION`.
    - Admin accounts cannot be viewed this way.
    - The admin's own sign-in cookie is left alone, so the frontend can switch back without signing in again.
  - **Fees (FR-83):** `GET` / `PUT /admin/fees` show and change fees by plan, with history and who made each change. Each fee is capped at 3000 bps (30%). New orders use the new fees; existing orders keep the fees copied onto them at checkout.
  - **Audit log (FR-84):** `GET /admin/audit-logs` is paged and can be filtered by action. `before` and `after` come back as JSON. It covers every ledger transaction (`MONEY_MOVEMENT`) and every admin action.
  - **Reports (FR-85):**
    - `POST /reports`: anyone signed in can report a creator, brand, message or review.
      - 404 `TARGET_NOT_FOUND` when the target does not exist.
      - 409 `ALREADY_REPORTED` when this person already has an open report on the same target.
    - `GET /admin/reports`: open reports first.
    - `POST /admin/reports/{id}/resolve`: dismiss the report or record the action taken, with a note.
  - **Admin cancel (FR-37):** `POST /admin/orders/{id}/cancel` takes an Idempotency-Key and a reason. It refunds the brand in full; the order ends `REFUNDED`, as in the mock's state machine.
- **Demo data:** the mock's three reports (Leo's masked chat message, a suspected fake account, and a dismissed brand report).
- **Seed fix:** the seeded order that was refunded after a dispute now closes that dispute, so the summary shows 1 open dispute, as the mock does.

## Checks
- `./mvnw test`: **237 tests pass** (9 new in `AdminApiTest`), ported from `admin.test.ts`:
  - the summary, and access for non-admins;
  - the user list and its filters;
  - suspending and reactivating, banning, and changing yourself;
  - read-only view-as;
  - fee changes and limits, with old orders unchanged;
  - money movements in the audit log;
  - reporting and resolving;
  - admin cancel, with the ledger balanced and a retry safe.
- No test triggered an unexpected server error.
- **Live check** on the running app: summary, users, fees and the seeded reports over HTTP.

## Not yet
- The dispute workflow (creator response, admin resolution with RELEASE, FULL_REFUND or PARTIAL_REFUND) is the next module. The `admin.test.ts` dispute cases will be ported there.
- Still to come in Weeks 16–18: plans and subscriptions, promo codes and referrals, finance, account settings and rate limiting.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
