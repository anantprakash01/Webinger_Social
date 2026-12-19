/**
 * Server rendering (React Router framework mode), using web streams so this file needs no Node-only APIs.
 * Same behaviour as React Router's default entry, plus one setting:
 *
 * React 19 normally sends a finished section later in the stream once the page passes ~12.8 KB, with a script
 * that moves it into place. Our header and styles are already that size, so a profile's content would sit in a
 * hidden block after the footer. Crawlers that don't run JavaScript would see it out of place, and visitors
 * would wait for the script. Public pages never wait on slow data while rendering (loaders finish first), so
 * everything is sent in reading order instead.
 */
import { isbot } from 'isbot';
import { renderToReadableStream } from 'react-dom/server';
import { ServerRouter, type EntryContext } from 'react-router';
import { siteNoindex } from '@/lib/ssr';

export const streamTimeout = 5_000;

/** Never move finished sections out of reading order (see above). */
const NO_OUTLINING = Number.MAX_SAFE_INTEGER;

export default async function handleRequest(request: Request, responseStatusCode: number, responseHeaders: Headers, routerContext: EntryContext) {
  // https://httpwg.org/specs/rfc9110.html#HEAD
  if (request.method.toUpperCase() === 'HEAD') {
    return new Response(null, { status: responseStatusCode, headers: responseHeaders });
  }

  let shellRendered = false;
  const userAgent = request.headers.get('user-agent');
  const body = await renderToReadableStream(<ServerRouter context={routerContext} url={request.url} />, {
    progressiveChunkSize: NO_OUTLINING,
    // Stop rendering after `streamTimeout`, leaving time to flush the rejected boundaries.
    signal: AbortSignal.timeout(streamTimeout + 1000),
    onError(error: unknown) {
      responseStatusCode = 500;
      // Errors before the shell is ready are logged by React Router; log the ones while streaming.
      if (shellRendered) console.error(error);
    },
  });
  shellRendered = true;

  // Crawlers (and SPA mode) get the whole page at once.
  // https://react.dev/reference/react-dom/server/renderToReadableStream#waiting-for-all-content-to-load-for-crawlers-and-static-generation
  if ((userAgent && isbot(userAgent)) || routerContext.isSpaMode) await body.allReady;

  responseHeaders.set('Content-Type', 'text/html; charset=utf-8');
  // UAT and other non-production sites stay out of search engines.
  if (siteNoindex()) responseHeaders.set('X-Robots-Tag', 'noindex, nofollow');
  return new Response(body, { headers: responseHeaders, status: responseStatusCode });
}
