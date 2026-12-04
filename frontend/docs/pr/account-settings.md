# Account settings in the backend (Phase 1, Weeks 16–18, module 6)

> Builds on `finance`. Merge that PR first.

## What changes
No database migration: the columns already exist (`users.deletion_scheduled_for`, `deleted_at`).

- **Endpoints, matching the mock** (`handlers/account.ts`, contract v2.2):
  - `POST /me/password` (204):
    - Needs the current password, unless the account is Google-only.
    - The new password follows the sign-up rules.
    - Every other device is signed out; this one stays signed in.
    - The person gets a "Your password was changed" email.
  - `POST /me/email`:
    - Needs the current password.
    - The new address must be verified again before ordering (FR-02).
    - 409 `EMAIL_TAKEN`, or 422 if it is already your email.
    - The old address is told about the change.
  - `POST /me/sessions/revoke-others`: ends every other session and returns `{ signedOut }`.
  - `GET /me/export` (DPDP right of access): everything held about the person as JSON.
    - Covers the account, the creator or brand profile, the masked payout account, saved payment methods, orders with briefs, reviews, messages sent, payouts and notifications.
    - It never includes the password hash or the Google id.
  - `POST /me/deletion` (DPDP right to erasure):
    - Schedules deletion in 30 days; audited and emailed.
    - Open orders block it (409 `OPEN_ORDERS`), and so does a creator's remaining balance (409 `BALANCE_REMAINING`).
    - Admin accounts are closed by another admin (403).
  - `DELETE /me/deletion`: keeps the account.
- **Deletion job:** hourly, and also run by Simulate time. When the grace period ends:
  - The account is anonymised: name "Deleted user", an invalid email address, no password, banned, all sessions ended.
  - A creator's bio, photo, covers, socials and portfolio are removed; a brand's website and logo are removed; saved payment methods are deleted.
  - Orders, invoices and payouts stay, because tax law requires them.
- **Found and fixed while testing:** revoking sessions clears the persistence context, so the deletion job now revokes first and then reloads the user. Otherwise the anonymisation was silently lost. Admin suspend and password reset change the user before revoking, so they were not affected.

## Checks
- `./mvnw test`: **272 tests pass** (6 new in `AccountApiTest`), ported from `account.test.ts`:
  - **Admin cancel (FR-37):** a full refund, both sides notified, audited, and admins only.
  - **Password change:** a wrong current password is refused, the other device is signed out, the old password stops working and the new one works.
  - **Signing out other devices.**
  - **Email change:** taken, same or invalid addresses are refused, and the new address must be verified.
  - **Export:** the brand's and creator's data, without secrets.
  - **Deletion:** blocked by open orders, a remaining balance or the admin role; scheduled, cancelled and scheduled again; then anonymised after 30 days.
- No test triggered an unexpected server error.
- **Live check** on the running app: the export, and deletion refused while orders are open.

## Not yet
- Rate limiting is the last part of Weeks 16–18. After that, switch the frontend to `VITE_API_MODE=http` and check every screen.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
