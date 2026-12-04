# Brand plans and subscriptions in the backend (Phase 1, Weeks 16–18, module 3)

> Builds on `disputes`. Merge that PR first.

## What changes
- **Database (Flyway V10):**
  - `subscriptions`: one per brand on a paid plan.
  - `subscription_invoices`: one tax invoice per charge, numbered `WC/2026-27/S0001`.
  - The brand's current plan stays on `brand_profiles.plan`, so fees and inquiry limits keep reading it.
- **Endpoints, matching the mock** (`handlers/plans.ts`):
  - `GET /brands/me/subscription`: plan, cycle, status (FREE, ACTIVE or CANCELLING), current period, scheduled change, renewal amount with GST, payment method, current service fee, inquiry allowance and invoices.
  - `POST /brands/me/subscription` takes an Idempotency-Key.
    - **Subscribe or upgrade:** paid now through a `SUBSCRIPTION` payment session for price + 18% GST, and the payment is verified (409 `AMOUNT_MISMATCH`, 409 `SESSION_USED`). An upgrade starts a new period today, with no proration.
    - **A lower plan, or yearly to monthly:** nothing is charged now. The change takes effect at the period end.
    - **Asking for the current plan again:** undoes a scheduled change, or answers 409 `ALREADY_ON_PLAN` if there is none.
    - **Going to Free:** 422 `USE_CANCEL`; use cancel instead.
    - Unverified brands get 403 `EMAIL_NOT_VERIFIED`.
  - `POST /brands/me/subscription/cancel`: the plan ends at the period end.
  - `POST /brands/me/subscription/resume`: undoes a cancellation or a scheduled change.
  - Only brands can use these (403 `ROLE_NOT_ALLOWED`).
- **Renewals:** a job every 5 minutes, also run by Simulate time.
  - At each period end, a cancelled plan ends and the brand goes back to Free.
  - Otherwise the plan renews, switching to the scheduled plan or cycle, and the saved method is charged. Missed periods are caught up.
- **Money:** each charge is one balanced ledger transaction, `sub_<invoiceId>`: BRAND_CHARGE → PLATFORM_REVENUE (price) + GST_PAYABLE (GST). It is audited as a `SUBSCRIPTION` money movement, dated at the start of its period.
- **Notifications:** `PLAN_CHANGED` when a plan starts, renews or ends, with the mock's wording.
- **Demo data:**
  - Copperleaf is on Pro, monthly. It has two invoices and renews in about 6 days.
  - Tidewell is on Premium, yearly.

## Checks
- `./mvnw test`: **254 tests pass** (8 new in `PlanApiTest`), ported from `plans.test.ts`:
  - the public plan catalogue;
  - an upgrade paid with GST, the lower fee in quotes, and the ledger;
  - a retry with the same key is not charged twice, and a payment can't be reused;
  - downgrades, cancelling, undoing and renewals, using Simulate time;
  - yearly to monthly, then an upgrade within the period;
  - brands only, and per-plan fee edits by admins;
  - unverified brands are refused;
  - the demo brands renew on time.
- No test triggered an unexpected server error.
- **Live check** on the running app: Copperleaf's plan and invoices over HTTP.

## Not yet
- Still to come in Weeks 16–18: promo codes and referrals, finance, account settings and rate limiting.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
