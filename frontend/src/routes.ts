/**
 * Server-rendered routes (React Router framework mode). Only public pages that should be found in search or
 * shared as links live here; each one gets HTML, a title, a description and a link preview from the server.
 *
 * Everything else (sign-in, workspaces, checkout, …) falls through to `routes/app.tsx`, which renders the
 * declarative route table in `app/routes.tsx` in the browser, as before. Public pages move here one at a time;
 * their entries in `app/routes.tsx` stay for the page-level tests that render <App />.
 */
import { index, layout, route, type RouteConfig } from '@react-router/dev/routes';

export default [
  layout('routes/public-layout.tsx', [
    index('routes/landing.tsx'),
    route('u/:username', 'routes/creator-profile.tsx'),
    route('pricing', 'routes/pricing.tsx'),
    route('search', 'routes/search.tsx'),
    route('influencers', 'routes/categories-hub.tsx'),
    route('influencers/*', 'routes/category.tsx'),
    route('terms', 'routes/legal.tsx', { id: 'routes/terms' }),
    route('privacy', 'routes/legal.tsx', { id: 'routes/privacy' }),
    route('refunds', 'routes/legal.tsx', { id: 'routes/refunds' }),
  ]),
  // Files for search engines, built on the server.
  route('sitemap.xml', 'routes/sitemap.ts'),
  route('robots.txt', 'routes/robots.ts'),
  route('*', 'routes/app.tsx'),
] satisfies RouteConfig;
