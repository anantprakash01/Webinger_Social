# Promo codes and referrals in the backend (Phase 1, Weeks 16–18, module 4)

> Builds on `plans`. Merge that PR first.

## What changes
- **Database (Flyway V11):**
  - `promo_codes` and `promo_redemptions`.
  - `credits`: a brand's promotional credit as a list of changes; the balance is the sum.
  - Referral columns on `users`: the person's own code, who invited them, and when that inviter was rewarded.
- **At checkout, matching the mock** (`handlers/promos.ts`):
  - `GET /orders/quote?promoCode=&useCredits=true` shows the discount, the amount due, the brand's credit balance and the code's description ("10% off (up to ₹2,000)").
  - `POST /orders` applies the same discount; the brand pays the amount due.
  - Bad codes answer 422 with a field error on `promoCode`: `PROMO_NOT_FOUND`, `PROMO_EXPIRED`, `PROMO_INACTIVE`, `PROMO_EXHAUSTED`, `PROMO_ALREADY_USED`, `PROMO_FIRST_ORDER` or `PROMO_MIN_ORDER`.
  - The brand always pays at least ₹1.
- **Money:** the order keeps its full total, fees and creator payout. The brand pays total − discount, and the ledger's PROMOTIONS account funds the rest into escrow at capture.
- **Giving back:** when an order closes unaccepted or is refunded in full, the code can be used again and the credit is returned.
- **Referrals:**
  - **Sign-up:** a code must exist and belong to the same role (422 `REFERRAL_NOT_FOUND` / `REFERRAL_ROLE_MISMATCH`, checked before the account is created). A new brand gets ₹500 welcome credit.
  - `GET /referrals/{code}` (public): who invited you, for the sign-up banner.
  - `GET /me/referrals`: my code and share link, who joined with it, and (brands) my credit history.
  - **Rewards:** an invited person's first completed order rewards whoever invited them, once. A brand gets ₹1,000 credit; a creator gets a ₹500 balance bonus (ledger `ref_<inviteeId>`, PROMOTIONS → CREATOR_BALANCE). The inviter gets a `REFERRAL_REWARD` notification.
- **Admin:**
  - `GET /admin/promo-codes` shows each code with its uses and the discount given.
  - `POST /admin/promo-codes` creates a code, with validation and 409 `PROMO_CODE_TAKEN`.
  - `PATCH /admin/promo-codes/{id}` pauses or turns a code on.
  - Every change is audited as `PROMO_CHANGED`.
- **Demo data:**
  - Codes: WELCOME500, DIWALI10, and MONSOON15 (expired).
  - Maya's code is MAYA7K2Q. She has ₹1,000 credit for inviting Copperleaf, and she invited Theo, who has ₹500 welcome credit.
  - Leo's code is LEO4XR8M; he invited Ivy.

## Different from the mock, on purpose
- The creator bonus's ledger reference is `ref_<inviteeId>` rather than `ref_<inviterId>_<inviteeId>`. The ledger reference column holds at most 40 characters, and each invitee rewards only once.

## Checks
- `./mvnw test`: **262 tests pass** (8 new in `PromoApiTest`), ported from `promos.test.ts`:
  - the discount in the quote and the order;
  - PROMOTIONS funding escrow at capture;
  - every kind of bad code;
  - code and credit returned on cancel and on a full refund, with escrow and PROMOTIONS back at zero;
  - admin codes, pausing and audit;
  - a referred brand's welcome credit and the inviter's reward;
  - a creator's referral bonus in their balance.
  - One older order test now expects `PROMO_FIRST_ORDER` for WELCOME500, since codes exist.
- No test triggered an unexpected server error.
- **Live check** on the running app: the invite link, and a quote with DIWALI10 and credit.

## Not yet
- Referral codes with Google sign-up: not supported in the mock either.
- Still to come in Weeks 16–18: finance, account settings and rate limiting.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
