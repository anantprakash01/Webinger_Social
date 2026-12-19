/**
 * Helpers for route loaders, which run on the server while it renders a public page.
 *
 * Server settings (environment, read at request time):
 * - API_ORIGIN: where the Spring Boot API is reachable from this server (default http://localhost:8080).
 * - PUBLIC_SITE_URL: the site's public address for canonical links and link previews, e.g.
 *   https://collab.webinger.in (default: the address of the incoming request).
 * - SITE_NOINDEX: "true" on UAT and other non-production sites (see siteNoindex).
 */
import { dehydrate, QueryClient, type DehydratedState } from '@tanstack/react-query';

const API_BASE = import.meta.env.VITE_API_BASE_URL ?? '/api/v1';

const env = (name: string): string | undefined => (globalThis as { process?: { env: Record<string, string | undefined> } }).process?.env[name];

/**
 * GET a public API resource anonymously. The visitor's address is passed on so per-IP rate limits apply to them,
 * not to this server (the API must trust this server as a proxy: `server.forward-headers-strategy`).
 * Gives up after 3 s, so a slow API never holds the page: the browser then loads the data itself.
 */
export function fetchPublicApi(path: string, request: Request): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  const forwarded = request.headers.get('x-forwarded-for');
  if (forwarded) headers['X-Forwarded-For'] = forwarded;
  return fetch(`${env('API_ORIGIN') ?? 'http://localhost:8080'}${API_BASE}${path}`, { headers, signal: AbortSignal.timeout(3000) });
}

/**
 * SITE_NOINDEX=true (UAT and other non-production sites): robots.txt disallows everything and every server-rendered
 * page says "X-Robots-Tag: noindex, nofollow", so a test site never shows up in search results.
 */
export const siteNoindex = () => env('SITE_NOINDEX') === 'true';

/** "https://collab.webinger.in" — no trailing slash. */
export function siteOrigin(request: Request): string {
  return (env('PUBLIC_SITE_URL') ?? new URL(request.url).origin).replace(/\/+$/, '');
}

/** Link previews need absolute image addresses; uploaded files are app paths such as /api/v1/files/…. */
export function absoluteUrl(origin: string, pathOrUrl: string | null | undefined): string | null {
  if (!pathOrUrl) return null;
  if (/^https?:\/\//i.test(pathOrUrl)) return pathOrUrl;
  return pathOrUrl.startsWith('/') ? `${origin}${pathOrUrl}` : null;
}

/** Anonymous public HTML may be cached by the CDN for a few minutes. */
export const PUBLIC_PAGE_CACHE = 'public, max-age=60, s-maxage=300, stale-while-revalidate=600';

/** "?sort=relevance&size=24" from an API query, leaving out empty values exactly as the API client does. */
export function apiQueryString(query: object): string {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(query)) if (v !== undefined && v !== null && v !== '') sp.set(k, String(v));
  const s = sp.toString();
  return s ? `?${s}` : '';
}

export interface Prefetched {
  /** Hand to <HydrationBoundary>; null when nothing could be fetched. */
  dehydrated: DehydratedState | null;
  /** Each response body in order, or null where the API failed or was too slow. */
  results: unknown[];
}

/**
 * Fetches public API resources for a server-rendered page and puts each in the query cache under the key the page
 * itself uses, so the browser doesn't fetch them again. A failure only leaves that resource for the browser.
 */
export async function prefetchPublic(request: Request, queries: Array<{ queryKey: readonly unknown[]; path: string }>): Promise<Prefetched> {
  const cache = new QueryClient();
  const results = await Promise.all(
    queries.map(async ({ queryKey, path }) => {
      try {
        const res = await fetchPublicApi(path, request);
        if (!res.ok) return null;
        const body: unknown = await res.json();
        cache.setQueryData(queryKey, body);
        return body;
      } catch {
        return null;
      }
    }),
  );
  return { dehydrated: results.some((r) => r !== null) ? dehydrate(cache) : null, results };
}
