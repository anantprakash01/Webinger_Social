# Public pricing page (/pricing)

> Builds on `seo-landing-legal`. Merge that PR first.

## Why
Plans were only visible after signing in (`/brand/plan`), and nothing public explained what brands and creators pay. A pricing page is standard for a marketplace, and it ranks for searches like "influencer marketplace pricing" (FR-60, FR-61, FR-66).

## What changes
- **`/pricing`, rendered on the server** (`routes/pricing.tsx`, `features/plans/pages/PricingPage.tsx`).
  - **Live data:** the loader fetches `GET /fees` (the plans, prices and current service fees) and hands it to TanStack Query. Every number on the page comes from there, so it follows admin fee changes (FR-83).
  - **Plans for brands:** Free, Pro and Premium with price, service fee and features, and a monthly/yearly switch.
  - **CTAs:** guests get "Create a free brand account" or "Start free, then choose Pro/Premium" (sign-up doesn't support continuing to another page yet). Signed-in brands get "Choose in Plan & billing". Creators and admins get no button.
  - **What a brand pays on a ₹10,000 order:** price, service fee, GST on the fee, and the total per plan (₹11,180 / ₹10,590 / ₹10,236). These match the backend's `GET /orders/quote` exactly.
  - **For creators:**
    - free to join;
    - a 15% commission plus GST on it, and 0.1% TDS: ₹8,220 received on a ₹10,000 order, the same as the backend's release in the E2E journey;
    - the GST and TCS rules for GST-registered creators;
    - weekly payouts free, instant payouts 1% (at least ₹10), minimum withdrawal ₹500 (the shared constants).
  - **Pricing FAQs:** when you're charged, whether you need a plan, plan changes vs open orders, invoices.
  - **Tags for search engines:** title, canonical link and preview tags. The description is built from the live fees (`features/plans/seo.ts`): "Free to join. Brands pay a 10% service fee per order, 5% on Pro (₹4,999/month) or 2% on Premium (₹14,999/month). Creators join free and pay a 15% commission…". If the API is down, a general description is used.
- **Links:**
  - "Pricing" in the public header. It's hidden at 720 px and below, where the header is already full.
  - In the footer: "Pricing" under For brands, and "Fees for creators" (`/pricing#creators`).
  - Hindi labels for both.
- **`check:layout` and `check:a11y`** now also cover `/pricing`, `/terms` and `/refunds`. The legal pages weren't covered before.
- **Mock fix:** a dispute's 48-hour response window was set from a second clock reading, so it was sometimes 48 h + 1 ms. That made `disputes.test.ts` fail intermittently. It's now counted from when the dispute was opened, as the backend already does; the test passed 10 runs in a row.

## Checks
- **`npm test`: 289 pass**:
  - 6 new in `features/plans/pricing.test.tsx`: plans and prices; the yearly switch; admin fee changes show up; the worked example; creator payout and rules; CTAs for guests and brands; the description.
  - 2 new in `routes/public-pages.test.ts`: the loader's request, query key and description, and the fallback.
- **`tsc`, ESLint, `check:contract`, `npm run build`:** clean.
- **As Googlebot:** status 200; the full page in reading order with no loading screen; the live description; the canonical link; cacheable for 5 minutes.
- **In Edge, at 1280 and 360 px:**
  - the page loads directly and the yearly switch works;
  - the header link shows on desktop and is hidden on phones, and the footer link works;
  - no sideways scroll and no hydration warnings;
  - on phones the table turns into cards, and the FAQ arrows stay inside the page gutter.
- **`check:layout` and `check:a11y`:** pass against the h2 backend and in mock mode.
- **E2E smoke journey:** passes in mock mode and against the API.
- **Earlier checks still pass:** the server-rendering checks for profiles, landing and legal pages.

## Notes
- The tax lines (GST on fees, TDS 194-O, TCS) follow the rates already built in, and still need the CA's review listed in CLAUDE.md §16.
- The landing FAQ still says "There are no subscriptions or hidden costs". This PR doesn't change it.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
