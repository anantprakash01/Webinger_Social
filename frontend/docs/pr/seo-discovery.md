# Search, category pages and sitemap on the server (SEO, contract v3.5.0)

> Builds on `pricing-page`. Merge that PR first.

## Why
This finishes the SEO plan. Every public page is now rendered on the server, and Google gets two new things:
- **Category pages** that match what brands search for ("Instagram fashion influencers in Mumbai").
- **A sitemap** listing what to crawl.

Sign-in pages and workspaces are marked noindex, so they never appear in Google.

## What changes

### Search (`/search`)
- **Server rendering:** the first page of results for the filters in the address. It uses the page's own `parseSearchUrl` + `toApiQuery`, so the browser doesn't fetch again.
- **Indexing:** plain `/search` is indexable, with a canonical link. Any filter or keyword is `noindex, follow`, since endless near-duplicate combinations shouldn't compete with the category pages.

### Category pages (`/influencers/…`)
- **Addresses:** `/influencers/<platform>/<niche>/<city>`. Each part is optional, but they must come in that order. Examples: `/influencers/instagram`, `/influencers/food-and-drink`, `/influencers/instagram/fashion/mumbai`.
  - Slugs and rules live in `lib/categories.ts`.
  - Unknown names answer 404.
  - Other spellings (capitals, trailing slash) redirect with a **301** to the one lower-case address.
- **Content:**
  - the same creators search shows for the same filters (built from the same query);
  - a creator count;
  - breadcrumbs, also as schema.org `BreadcrumbList`;
  - "See all N in search";
  - "Narrow down" and "Related" links, only to categories that have creators.
- **Thin pages:** fewer than 3 creators → `noindex, follow`. If the count is unknown because the API is down, the page is never marked noindex, so a hiccup can't deindex it.
- **Hub `/influencers`:** every platform, niche and city that has creators.

### Sitemap and robots
- **`/sitemap.xml`:** the fixed public pages, categories with 3 or more creators (most creators first), and every live profile with `lastmod`. If the API is down, only the fixed pages are listed, with a short cache.
- **`/robots.txt`:** generated, so the `Sitemap:` line has the real address (`PUBLIC_SITE_URL`). `public/robots.txt` is removed. The Disallow list gained `/settings` and `/referrals`.

### Backend and mock (additive)
- **`GET /creators/categories`:** creator counts for every platform/niche/city combination with creators. A creator counts for a platform exactly when `GET /creators?platform=` would show them.
- **`GET /creators/sitemap`:** live profiles with their last change.
- Both are public, in `openapi.yaml` v3.5.0, and in the mock.
- **Reserved usernames** (backend and frontend) gained `suggestions`, `categories`, `sitemap`, `influencers` and `pricing`. `suggestions` was already a route next to `/creators/{username}` but wasn't reserved.

### Elsewhere
- **noindex everywhere else:** every page still rendered only in the browser (sign-in pages, workspaces, unknown addresses) says `noindex`.
- **Internal links** that now point to category pages, so Google can find them:
  - the landing page's platform tiles and niche tags;
  - the niche tags on creator profiles;
  - "Browse by category" in the footer (with Hindi label).
- **Shared helpers** (`lib/ssr.ts`):
  - `prefetchPublic()` for loaders that prefetch several public resources (failures are left to the browser);
  - `apiQueryString()`, matching the API client's query strings.

## Checks
- **Backend: 292 tests pass** (2 new):
  - every category count equals the search total for the same filters (all combinations);
  - the sitemap lists exactly the live profiles, and a suspended creator drops out.
- **Frontend: `npm test` 309 pass** (20 new):
  - addresses: slug round-trip for every platform and niche, order rules, headings, counts;
  - sitemap and robots text;
  - loaders: search query and noindex, category query, 404, 301, thin noindex, breadcrumbs, hub;
  - pages in mock mode: mock counts equal mock search totals for every combination, category page content and links, city filter, not found, hub.
- **`tsc`, ESLint, `check:contract` (v3.5.0) and `npm run build`:** clean.
- **As Googlebot** (h2 backend): `/search` and `/search?q=…`, the hub, categories (including a thin one), the 301, the 404, `/login` (noindex), `robots.txt`, and `sitemap.xml`. The sitemap is valid XML with 27 addresses: 7 fixed, 7 categories and 13 profiles.
- **In Edge, at 1280 and 360 px, against the API and in mock mode:** no hydration warnings and no sideways scroll for:
  - a filtered search loaded directly, then changed in the browser;
  - landing tile → category → narrower category → search;
  - hub → city → breadcrumb back;
  - a profile niche tag → its category.
- **`check:layout` and `check:a11y`:** now also cover `/influencers` and two category pages; pass in both modes.
- **E2E smoke journey:** passes in mock mode and against the API.
- **Earlier checks still pass:** profiles, owner preview, landing, legal and pricing.

## Notes
- **Sitemap size:** one sitemap holds at most 50,000 addresses. Past that, it needs a sitemap index (not built yet).
- **Category counts:** `/creators/categories` scans all live creators on each request. It's fine for launch, because the CDN caches the pages for 5 minutes and the sitemap for an hour. Cache it in the backend if the catalogue grows large.
- **Hindi:** Hindi pages still have no URLs of their own, so Google sees English only.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
