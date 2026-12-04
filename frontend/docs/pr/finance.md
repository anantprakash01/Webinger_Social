# Admin finance in the backend (Phase 1, Weeks 16–18, module 5)

> Builds on `promos`. Merge that PR first.

## What changes
- **Database (Flyway V12):** `payouts.retried_as`, so a failed payout points to the payout that replaced it.
- **Endpoints, matching the mock** (`handlers/finance.ts`). Admins only; anyone else gets 403 `ROLE_NOT_ALLOWED`.
  - `GET /admin/finance?days=` (1–365, default 30), worked out from the double-entry ledger:
    - **Flows over the window:** order value captured into escrow, number of orders captured, plan income, platform revenue, refunds, promotions, GST collected, tax withheld, amounts paid out and payout fees.
    - **Balances now:** escrow, creator balances, GST payable, tax withheld, and card holds not yet captured.
    - **The last 6 months:** order value, revenue and refunds per month.
    - **Payouts needing attention:** failed bank transfers, with the creator, their account status and whether the payout was already retried.
    - **Payouts in transit:** count and amount.
    - **Reconciliation, the mock's 7 checks:**
      - every ledger transaction balances;
      - captured payments match the brand charges in the ledger;
      - escrow holds exactly the accepted, unfinished orders;
      - payouts match the ledger;
      - plan invoices match their charges;
      - Razorpay amounts match their orders;
      - no hold is older than 5 days (Razorpay would refund it on its own).
  - `POST /admin/payouts/{id}/retry` takes an Idempotency-Key and re-sends a failed payout.
    - It goes to the creator's verified account and is paid from their balance.
    - It can be retried only once: 409 `NOT_FAILED`, `ALREADY_RETRIED`, `PAYOUT_ACCOUNT_NOT_VERIFIED` or `INSUFFICIENT_BALANCE` otherwise.
    - It is audited as `PAYOUT_RETRIED`.
- **Money:** a payout the bank rejects is marked FAILED and posts PAYOUT → CREATOR_BALANCE, returning any fee. The money is back in the creator's balance and the ledger still balances.
- **Demo data,** as in the mock: a creator other than Leo with money released to them, whose bank rejected last week's payout.
  - The backend demo had no such creator, so Orbitfit now has one completed order with Kabir (kabirfits).
  - The failed payout takes Kabir's whole balance; the money is back and his account is verified again.

## Checks
- `./mvnw test`: **266 tests pass** (4 new in `FinanceApiTest`), ported from `finance.test.ts`:
  - flows and balances match the ledger, and all 7 checks pass on the demo data;
  - a changed payment record is flagged;
  - the failed payout is listed and retried once (same key, same payout), with the ledger still balanced;
  - admins only.
  - Two older tests used Kabir as "a creator with no orders"; they now use Meera.
- No test triggered an unexpected server error.
- **Live check** on the running app: the dashboard over HTTP, with all 7 checks passing.

## Not yet
- Reconciliation reads every ledger line; move it to SQL sums when the ledger grows.
- Comparing Razorpay's own reports needs the live Razorpay account.
- Still to come in Weeks 16–18: account settings and rate limiting.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
