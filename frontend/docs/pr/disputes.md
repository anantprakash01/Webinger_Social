# Dispute workflow in the backend (Phase 1, Weeks 16–18, module 2)

> Builds on `admin-tools`. Merge that PR first.

## What changes
- **Database (Flyway V9):**
  - Disputes gain a public id, the creator's response, the admin's reason and note, and who resolved them. Existing rows get a stable id.
  - A new `dispute_evidence` table.
- **Endpoints, matching the mock** (`handlers/disputes.ts` and the dispute part of `handlers/admin.ts`):
  - **Creator's response:** `POST /orders/{id}/dispute/response`.
    - Only the creator, once, within 48 hours of the dispute being opened.
    - 409 `ALREADY_RESPONDED` or `RESPONSE_WINDOW_PASSED` otherwise.
    - The brand gets a `DISPUTE_UPDATE` notification: "Leo Fernandes responded to your dispute".
  - **Evidence:** `POST /orders/{id}/dispute/evidence`.
    - The brand or the creator can add a link or an uploaded file, up to 5 each (409 `EVIDENCE_LIMIT`).
    - Only while the dispute is open (409 `DISPUTE_RESOLVED`).
  - **Order detail:** `allowedActions` now includes `DISPUTE_RESPOND` and `ADD_EVIDENCE`, and the dispute shows the response and the evidence.
  - **Admin list (FR-81):** `GET /admin/disputes?status=`.
    - Open disputes come first: Premium brands first, then the oldest. Resolved ones follow, newest first.
    - Each dispute shows the order, both sides, the money and the evidence.
  - **Admin decision (FR-81, FR-64):** `POST /admin/disputes/{id}/resolve` takes an Idempotency-Key.
    - Outcomes: release to the creator, a full refund, or a partial refund. A partial refund comes out of the creator's share and is capped at their payout (422 `INVALID_REFUND_AMOUNT`).
    - A reason and a note are required.
    - The money moves only through the order state machine (`ADMIN_RELEASE` / `ADMIN_REFUND`). The decision is audited as `DISPUTE_RESOLVED`.
  - **Refund report:** `GET /admin/disputes/report?days=` (1–365, default 90): decisions by reason, amounts refunded, the brands' complaint reasons and the average time to resolve.
- **Demo data:** the open dispute has the brand's evidence; the resolved one has both sides' evidence, the creator's response and the admin's reason, as in the mock.

## Different from the mock, on purpose
- Evidence files must be an app path or an https URL, at most 2048 characters (no `data:` URLs), as for profile pictures.

## Checks
- `./mvnw test`: **246 tests pass** (9 new in `DisputeApiTest`), ported from `disputes.test.ts` and the dispute cases in `admin.test.ts`:
  - response once and within the window, with the brand notified;
  - evidence limits and links;
  - release, full refund and partial refund, with the escrow back at zero and the ledger balanced;
  - a retry is safe and a second decision is refused;
  - the report, and access for non-admins.
- No test triggered an unexpected server error.
- **Live check** on the running app: the dispute list and the report over HTTP.

## Not yet
- Still to come in Weeks 16–18: plans and subscriptions, promo codes and referrals, finance, account settings and rate limiting.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
