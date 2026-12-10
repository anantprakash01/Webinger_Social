/**
 * Every path not listed in src/routes.ts: sign-in pages, workspaces and checkout. The server sends only the loading
 * screen; the browser renders the declarative route table in app/routes.tsx, exactly as before framework mode.
 */
import { Gate } from '@/app/App';
import type { MetaFunction } from 'react-router';
import { DEFAULT_TITLE } from '@/lib/documentTitle';

/** Sign-in pages, workspaces and unknown addresses are never meant for search engines. */
export const meta: MetaFunction = () => [{ title: DEFAULT_TITLE }, { name: 'robots', content: 'noindex' }];

export async function clientLoader() {
  return null;
}
// Run in the browser on the first load too, so the server never renders these screens.
clientLoader.hydrate = true as const;

export function HydrateFallback() {
  return <div className="splash" aria-busy="true" aria-label="Loading" />;
}

export default function AppArea() {
  return <Gate />;
}
