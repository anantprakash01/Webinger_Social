/**
 * Every path not listed in src/routes.ts: sign-in, workspaces, checkout, and the public pages not yet moved to
 * the server. The server sends only the loading screen; the browser renders the declarative route table in
 * app/routes.tsx, exactly as the app did before framework mode.
 */
import { Gate } from '@/app/App';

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
