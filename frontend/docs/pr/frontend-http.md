# The frontend against the real API (Phase 1, after Weeks 16–18)

> Builds on `rate-limiting`. Merge that PR first.

## What changes
- **Running the app against the backend:**
  - `npm run dev:http` (new `.env.http`, no secrets) serves the app with `VITE_API_MODE=http`. The dev server proxies `/api` and `/ws` to `localhost:8080`.
  - Start the backend first: `cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=h2`.
- **Screen check against the API:** `npm run check:layout -- <url>` now also reports every API call that fails (status 400 or more), apart from the expected 401s of a signed-out start-up.
- **End-to-end against the API:** `npm run test:e2e:http` runs the smoke journey against the backend.
  - The email link comes from the backend's demo outbox (`/dev/outbox`).
  - Pictures are real uploads.
  - Each run signs up a new creator, because the API keeps its data between runs.
  - Mock mode (`npm run test:e2e`) is unchanged.

## Bugs found and fixed
- **Payments hung in http mode (frontend).** The app always used real Razorpay Checkout. The backend still simulates Razorpay (`order_sim…` order ids) until the account is connected, so real Razorpay never answered and "Pay" waited forever. `lib/razorpay.ts` now pays simulated sessions through the backend's simulator (`/dev/razorpay/pay`, demo profile only); real sessions still go to Razorpay.
- **Made-up deliverables (backend demo data).** Packages listed "1 3 instagram stories". They now list deliverables in the mock catalogue's style ("3 Story frames", "Link sticker", …).
- **Ledger dates (backend).** Order transitions posted ledger entries with the current time instead of the transition time. Live orders were unaffected (the two are the same). Demo history was all dated today, so the finance month chart and "Earnings from orders" showed every amount on today's date.

## Checks
- **Screen check:** all 71 screens at 360 px and 1280 px, as brand, admin (including "View as"), draft creator and approved creator. No API errors, no console or page errors, no sideways scrolling.
- **Spot checks of the screenshots:** brand dashboard, checkout (GST, saved UPI ID, referral credit), a delivered order, creator payouts, admin finance (all 7 reconciliation checks pass) and an admin dispute show real data from the API.
- **`npm run test:e2e:http` passes:**
  - A new creator signs up, verifies by the email link and onboards with a real upload and a payout account. The admin approves.
  - The brand pays ₹11,180 by UPI.
  - The creator accepts and delivers. The brand approves, and ₹8,220 is released.
  - The creator withdraws instantly: ₹8,137.80 after the 1% fee.
- **Mock mode is unchanged:** `npm test` (269 tests), `npm run lint`, `npm run build` and `npm run test:e2e` pass.
- **Backend:** `./mvnw test` passes (277 tests).

## Not yet
- Real Razorpay and S3, an SMS/WhatsApp provider, ShedLock and a Redis relay for more than one instance, observability, k6 load tests, and a closed beta.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
