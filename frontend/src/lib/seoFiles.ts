/** The text of /sitemap.xml and /robots.txt (routes/sitemap.ts, routes/robots.ts), kept here so it can be tested. */
import { categoryOfCount, categoryPath, CATEGORY_ROOT, MIN_INDEXED_CREATORS } from './categories';
import type { CreatorCategory, SitemapCreator } from '@/types';

/** The sitemap protocol's limit for one file. Past that, split into a sitemap index. */
export const MAX_SITEMAP_URLS = 50_000;
const FIXED_PAGES = ['/', '/search', '/pricing', CATEGORY_ROOT, '/terms', '/privacy', '/refunds'];
/** Signed-in areas are not crawled. Sign-in pages may be; they say noindex themselves (routes/app.tsx). */
const PRIVATE = ['/brand/', '/creator/', '/admin/', '/checkout/', '/messages', '/notifications', '/receipts/', '/settings', '/referrals'];

export interface SitemapUrl {
  path: string;
  /** YYYY-MM-DD */
  lastmod?: string;
}

/** Fixed pages, then categories with enough creators (most first), then live profiles. */
export function sitemapUrls(categories: CreatorCategory[] | null, creators: SitemapCreator[] | null): SitemapUrl[] {
  const urls: SitemapUrl[] = FIXED_PAGES.map((path) => ({ path }));
  const seen = new Set(urls.map((u) => u.path));
  for (const row of [...(categories ?? [])].sort((a, b) => b.creators - a.creators)) {
    const c = row.creators >= MIN_INDEXED_CREATORS ? categoryOfCount(row) : null;
    if (!c) continue;
    const path = categoryPath(c);
    if (seen.has(path)) continue;
    seen.add(path);
    urls.push({ path });
  }
  for (const p of creators ?? []) urls.push({ path: `/u/${encodeURIComponent(p.username)}`, lastmod: p.updatedAt.slice(0, 10) });
  return urls.slice(0, MAX_SITEMAP_URLS);
}

const xmlEscape = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&apos;');

export function sitemapXml(origin: string, urls: SitemapUrl[]): string {
  const body = urls.map((u) => `  <url><loc>${xmlEscape(origin + u.path)}</loc>${u.lastmod ? `<lastmod>${u.lastmod}</lastmod>` : ''}</url>`).join('\n');
  return `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${body}\n</urlset>\n`;
}

/** With `noindex` (UAT), nothing may be crawled and no sitemap is offered. */
export function robotsTxt(origin: string, noindex = false): string {
  if (noindex) return ['User-agent: *', 'Disallow: /', ''].join('\n');
  return ['User-agent: *', 'Allow: /', ...PRIVATE.map((p) => `Disallow: ${p}`), '', `Sitemap: ${origin}/sitemap.xml`, ''].join('\n');
}
