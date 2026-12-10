/**
 * The landing page inside the public layout. For now its content still renders in the browser only (the server
 * sends the header, footer and a skeleton); server rendering with its own data and preview comes next.
 */
import { PageSkeleton } from '@/components/ui';
import { LandingPage } from '@/features/landing/pages/LandingPage';

export async function clientLoader() {
  return null;
}
clientLoader.hydrate = true as const;

export function HydrateFallback() {
  return <PageSkeleton />;
}

export default LandingPage;
