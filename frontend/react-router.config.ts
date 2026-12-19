import type { Config } from '@react-router/dev/config';

/**
 * React Router framework mode (SEO, decided 10 Dec 2026). Public pages listed in src/routes.ts render on the
 * server, so search engines and link previews (WhatsApp, LinkedIn, X) get real HTML; every other screen still
 * renders in the browser exactly as before, through the catch-all route in src/routes/app.tsx.
 */
export default {
  appDirectory: 'src',
  ssr: true,
  // Send the whole (small) route list with the first page instead of discovering routes on demand. With on-demand
  // discovery, signing out from a workspace sent the browser into an endless loop of /__manifest requests (two
  // navigations to /login kept cancelling each other's lookup) and the page never left the loading screen.
  routeDiscovery: { mode: 'initial' },
} satisfies Config;
