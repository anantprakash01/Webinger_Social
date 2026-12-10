# Server-rendered creator profiles for search engines and link previews (React Router framework mode)

> Builds on `monitoring`. Merge that PR first.

## Why
The frontend rendered everything in the browser, so Google got an empty page to start with, every page had the same title and description, and link previews (WhatsApp, LinkedIn, X), which don't run JavaScript, showed nothing about the creator. Creator profiles are the pages people search for and share, so they come first.

We chose React Router's framework mode over Next.js. The app already uses React Router 7 on Vite, so this keeps one app and one design system. Only the public pages render on the server; the 60+ signed-in screens are unchanged.

## What changes

### Framework mode
- `react-router.config.ts` (`ssr: true`, app directory `src`).
- `src/root.tsx` replaces `index.html` and `main.tsx`. It keeps the theme script that runs before the first paint, the non-blocking Inter font, the icon, the PWA manifest and the default title and description.
- `src/routes.ts`: the public layout with the landing page and `/u/:username`, plus a catch-all.
- **Catch-all** (`src/routes/app.tsx`): every other path still renders in the browser, through the same `app/routes.tsx` table as before. The server sends only the loading screen for these.
- **Landing page:** in the public layout, but its content is still rendered in the browser for now.
- **Tests:** page-level tests still render `<App />`, unchanged.
- **Server entry** (`src/entry.server.tsx`): React Router's default, using web streams. React's outlining of large sections is turned off (`progressiveChunkSize`). Otherwise React 19 would move the profile into a hidden block after the footer, to be put back by a script, and crawlers that don't run scripts would see it out of place.

### Creator profile on the server (`src/routes/creator-profile.tsx`)
- **Loader:** fetches `GET /creators/{username}` anonymously and hands the result to TanStack Query, so the browser doesn't fetch it again.
  - Never forwards cookies or tokens.
  - Passes on the visitor's `X-Forwarded-For` so per-IP rate limits apply to the visitor.
  - Gives up after 3 s.
- **Tags** (`features/creators/seo.ts`):
  - Title: "Leo Fernandes (@leomakes) — Tech and Lifestyle creator in Mumbai · Webinger Collab".
  - Description: niches, city, followers, starting price, rating.
  - Canonical link.
  - Open Graph and Twitter tags with the creator's photo as the preview image.
  - schema.org `ProfilePage` with a `Person`, location, niches, languages and follower counts.
  - The browser tab uses the same title.
- **Unknown or unapproved username:** HTTP 404 with `noindex`. The browser still asks the API after the session check, so an owner or admin opening their own unapproved profile sees the preview.
- **API down or failing:** the page is sent without data, and the browser loads it as before.
- **Inside the app:** navigation never goes to the server (`clientLoader`).
- **Caching:** `Cache-Control: public, max-age=60, s-maxage=300, stale-while-revalidate=600`. The HTML is always anonymous, so a CDN can cache it.

### Making shared code safe on the server
- **`useHydrated()`** (`lib/hydration.ts`): anything read from browser storage waits until hydration is done, so the browser's first render matches the server's HTML. This covers:
  - the signed-in user in mock mode (`AuthContext`);
  - the language (`I18nProvider`);
  - the toast area, which renders into `document.body`.
- **`<When>`** shows dates and relative times. Until hydration it shows the date in UTC; then it switches to "5 min ago". "Member since" uses UTC. This was found by the layout check: "29 min ago" from the server versus "28 min ago" in the browser.
- **Query cache:** one per server render (`makeQueryClient`), so visitors never share data.
- **Session restored after a server render** (signed out → signed in): the cache is refetched instead of cleared. Clearing left the profile's in-flight request stranded, and the skeleton spun forever. Switching between two users (for example "View as") still clears.
- **`useCreatorProfile`** waits for the session check (`enabled: ready`), as the whole app used to.

### Tooling
- **Scripts:** `npm run dev` / `dev:http` → `react-router dev`; `npm run build` → `react-router build` (output in `build/`); new `npm start` (`react-router-serve`). `npm run preview` is gone.
- **Playwright** starts `react-router dev`. Vitest still uses the plain React plugin.
- **PWA:** the service worker is registered from `root.tsx`. Workbox has no app-shell fallback, because pages now come from the server.
- **ESLint and git** ignore `build/` and `.react-router/`.
- **`.env.example`** documents the server settings `API_ORIGIN` and `PUBLIC_SITE_URL`.

## Checks
- **`npm test`: 276 pass** (7 new in `routes/creator-profile.test.ts`):
  - the loader's request (anonymous, forwarded IP, no cookies);
  - environment addresses;
  - 404 and failing-API paths;
  - every tag and the schema.org data;
  - wording with one, two or three niches.
- **`tsc`, ESLint and `npm run build`:** clean.
- **As a crawler** (Googlebot and WhatsApp user agents, dev server and production build):
  - title, description, canonical link, preview tags and JSON-LD are in the `<head>`;
  - the profile is in the HTML in reading order, before the footer;
  - unknown profiles answer 404;
  - in production, the canonical link and preview image use `PUBLIC_SITE_URL`.
- **In Edge** (Playwright), in the local time zone and in America/Los_Angeles, with no hydration warnings:
  - a profile loads directly and hydrates, and a guest pressing Buy goes to log in;
  - landing and search work;
  - search → profile navigates inside the app;
  - a signed-in brand reloads a profile and gets the signed-in actions;
  - an unknown profile shows 404 and "Creator not found";
  - a creator in review reloads their own profile and sees "Preview." (the server answered 404);
  - workspace pages still work after a reload.
- **`check:layout`** (71 screens × 360/1280 px) and **`check:a11y`** (day and night): pass in http mode against the h2 backend and in mock mode.
- **E2E smoke journey:** passes in mock mode and against the API.
- **Not related to this change:** `src/api/mock/handlers/disputes.test.ts` failed once with a 1 ms timing difference (172800001 vs 172800000) and passed on reruns. It's an existing flaky test.

## Before production
- **The frontend now needs a Node server.** Run `npm run build && npm start` (env `PORT`, `API_ORIGIN`, `PUBLIC_SITE_URL`) instead of serving static files. In front of it, the CDN or proxy sends `/api` and `/ws` to the backend and everything else to this server, and may cache the public HTML.
- **The backend must trust this server as a proxy** (`server.forward-headers-strategy`). Otherwise its per-IP rate limits apply to the frontend server's address, and crawlers fetching many profiles would be limited together.
- **Preview images:** demo photos are SVG, which many previews ignore. Real uploads (JPEG, PNG, WebP) are fine.
- **Not in this PR:** server rendering of the landing page, legal pages and search; category pages; a sitemap; Hindi URLs (the language choice is per browser, so Google only sees English).

🤖 Generated with [Claude Code](https://claude.com/claude-code)
