# Landing and legal pages rendered on the server

> Builds on `seo-ssr`. Merge that PR first.

## Why
After `seo-ssr`, creator profiles came from the server, but the landing page and the legal pages were still empty HTML until the browser ran the app. The landing page is the page most likely to rank for the brand name and for "book creators" searches, and the legal pages are linked from every footer.

## What changes
- **Landing page `/`** (`routes/landing.tsx`):
  - **Data:** the loader fetches the 11 featured creators anonymously, with the page's own `FEATURED_QUERY`, and hands them to TanStack Query. The hero cards and the featured grid are in the HTML, and the browser doesn't fetch them again.
  - **API down or mock mode:** the page comes without creators, and the browser loads them as before.
  - **Tags:** title "Webinger Collab — Book Instagram, TikTok, YouTube and UGC creators", description, canonical link, Open Graph and Twitter tags.
  - **Google data:** schema.org `WebSite` + `Organization`, which Google uses for the site name.
  - **Caching:** CDN-cacheable for 5 minutes.
- **Legal pages `/terms`, `/privacy`, `/refunds`** (one module, `routes/legal.tsx`):
  - each page has its own title, description and canonical link (a trailing slash points to the same page);
  - the text is static, so the HTML is cacheable for a day.
- **Shared tags:** `lib/seoMeta.ts` `pageMeta()` gives the title, description, canonical link, Open Graph and Twitter tags. The creator profile now uses it too; its output is unchanged.
- **Hero search works before the JavaScript loads:** the form has `action="/search" method="get"` and the input `name="q"`.
  - **Why:** in testing, a search typed on a slow first load reloaded `/` and lost the text.
  - **Checked:** with JavaScript turned off, the search goes to `/search?q=mumbai`.
- **No FAQ structured data:** since 2023, Google shows FAQ results only for government and health sites.

## Checks
- **`npm test`: 281 pass** (5 new in `routes/public-pages.test.ts`):
  - the landing loader's request and query key, its failure paths, and its tags and site-name data;
  - each legal page's title, description, canonical link and cache time.
- **`tsc`, ESLint and `npm run build`:** clean.
- **As Googlebot** (against the h2 backend):
  - all four pages come from the server with their title, description and canonical link;
  - the landing page contains the 11 featured creators;
  - no loading screen;
  - content is in reading order;
  - cache headers are as above.
- **With JavaScript off:** the landing page shows its heading and 11 creators, the hero search works, and the legal pages render.
- **In Edge**, in two time zones, with no hydration warnings:
  - landing → hero search;
  - landing → profile → back;
  - legal pages link to each other, with the right tab titles;
  - Hindi and night mode saved in the browser apply after loading;
  - a signed-in brand sees "My workspace" on the landing page.
- **The profile checks from `seo-ssr`** still pass, including the owner preview.
- **`check:layout`** (71 screens × 2 widths) and **`check:a11y`** (day and night): pass against the API and in mock mode.
- **E2E smoke journey:** passes in mock mode and against the API.

## Notes
- The landing FAQ says "There are no subscriptions or hidden costs", but Pro and Premium plans exist. Now that this text is indexed, the copy should be updated (not changed here).
- The legal pages are drafts for a lawyer, with [placeholders]. They are indexable once the site is public, so the lawyer's text should be in place before launch.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
