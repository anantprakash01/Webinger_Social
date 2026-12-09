/**
 * Helpers for route loaders, which run on the server while it renders a public page.
 *
 * Server settings (environment, read at request time):
 * - API_ORIGIN: where the Spring Boot API is reachable from this server (default http://localhost:8080).
 * - PUBLIC_SITE_URL: the site's public address for canonical links and link previews, e.g.
 *   https://collab.webinger.in (default: the address of the incoming request).
 */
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
