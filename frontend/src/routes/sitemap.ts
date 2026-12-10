/**
 * /sitemap.xml (SEO v3.5): fixed public pages, category pages with enough creators and every live creator profile,
 * from GET /creators/categories and /creators/sitemap (lib/seoFiles.ts). If the API is down, only the fixed pages
 * are listed and the file is cached briefly, so the full list returns soon.
 */
import type { LoaderFunctionArgs } from 'react-router';
import { isMock } from '@/api/client';
import { sitemapUrls, sitemapXml } from '@/lib/seoFiles';
import { fetchPublicApi, siteOrigin } from '@/lib/ssr';
import type { CreatorCategory, SitemapCreator } from '@/types';

async function getJson<T>(path: string, request: Request): Promise<T | null> {
  try {
    const res = await fetchPublicApi(path, request);
    return res.ok ? ((await res.json()) as T) : null;
  } catch {
    return null;
  }
}

export async function loader({ request }: LoaderFunctionArgs) {
  const [categories, sitemap] = isMock
    ? [null, null]
    : await Promise.all([
        getJson<{ categories: CreatorCategory[] }>('/creators/categories', request),
        getJson<{ creators: SitemapCreator[] }>('/creators/sitemap', request),
      ]);
  const complete = isMock || (categories !== null && sitemap !== null);
  return new Response(sitemapXml(siteOrigin(request), sitemapUrls(categories?.categories ?? null, sitemap?.creators ?? null)), {
    headers: { 'Content-Type': 'application/xml; charset=utf-8', 'Cache-Control': complete ? 'public, max-age=3600, s-maxage=3600' : 'public, max-age=300' },
  });
}
