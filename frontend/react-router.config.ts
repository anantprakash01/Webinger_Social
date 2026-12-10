import type { Config } from '@react-router/dev/config';

/**
 * React Router framework mode (SEO, decided 10 Dec 2026). Public pages listed in src/routes.ts render on the
 * server, so search engines and link previews (WhatsApp, LinkedIn, X) get real HTML; every other screen still
 * renders in the browser exactly as before, through the catch-all route in src/routes/app.tsx.
 */
export default {
  appDirectory: 'src',
  ssr: true,
} satisfies Config;
