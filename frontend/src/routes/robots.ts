/** /robots.txt, built on the server so the sitemap line carries the site's real address (lib/seoFiles.ts). */
import type { LoaderFunctionArgs } from 'react-router';
import { robotsTxt } from '@/lib/seoFiles';
import { siteNoindex, siteOrigin } from '@/lib/ssr';

export function loader({ request }: LoaderFunctionArgs) {
  return new Response(robotsTxt(siteOrigin(request), siteNoindex()), { headers: { 'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'public, max-age=3600' } });
}
