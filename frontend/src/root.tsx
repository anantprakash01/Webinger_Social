/**
 * The HTML document (React Router framework mode). Replaces index.html and main.tsx: the server renders this
 * shell around every page; the browser then hydrates it.
 */
import { useEffect, type ReactNode } from 'react';
import { isRouteErrorResponse, Links, Meta, Outlet, Scripts, ScrollRestoration, useRouteError, type MetaFunction } from 'react-router';
import { Providers } from '@/app/App';
import { Toaster } from '@/components/feedback';
import { DEFAULT_TITLE, SITE_DESCRIPTION } from '@/lib/documentTitle';
import './styles';

// Day / night mode chosen on this device (src/lib/theme.ts), applied before the first paint.
const THEME_SCRIPT = `try{var t=localStorage.getItem('wc.theme');if(t==='light'||t==='dark')document.documentElement.dataset.theme=t;}catch(e){}`;
const FONT_CSS = 'https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700;800&display=swap';
// Inter loads without blocking first paint; text shows in the system font until it arrives.
const FONT_SCRIPT = `(function(){var l=document.createElement('link');l.rel='stylesheet';l.href=${JSON.stringify(FONT_CSS)};document.head.appendChild(l);})();`;

export const meta: MetaFunction = () => [{ title: DEFAULT_TITLE }, { name: 'description', content: SITE_DESCRIPTION }];

export function Layout({ children }: { children: ReactNode }) {
  return (
    // The theme script may set data-theme before React hydrates; that difference is expected.
    <html lang="en" suppressHydrationWarning>
      <head>
        <meta charSet="UTF-8" />
        <meta name="viewport" content="width=device-width, initial-scale=1.0, viewport-fit=cover" />
        <meta name="theme-color" content="#D40000" />
        <meta name="color-scheme" content="light dark" />
        <script dangerouslySetInnerHTML={{ __html: THEME_SCRIPT }} />
        <Meta />
        <link rel="icon" type="image/svg+xml" href="/icon.svg" />
        <link rel="manifest" href="/manifest.webmanifest" />
        <link rel="preconnect" href="https://fonts.googleapis.com" />
        <link rel="preconnect" href="https://fonts.gstatic.com" crossOrigin="" />
        <script dangerouslySetInnerHTML={{ __html: FONT_SCRIPT }} />
        <noscript>
          <link rel="stylesheet" href={FONT_CSS} />
        </noscript>
        <Links />
      </head>
      <body>
        {children}
        <ScrollRestoration />
        <Scripts />
      </body>
    </html>
  );
}

/** Offline support (PWA), registered after the page has loaded so it never competes with first paint. */
function useServiceWorker() {
  useEffect(() => {
    if (!import.meta.env.PROD) return;
    import('virtual:pwa-register').then(({ registerSW }) => registerSW()).catch(() => {});
  }, []);
}

export default function Root() {
  useServiceWorker();
  return (
    <Providers>
      <Outlet />
      <Toaster />
    </Providers>
  );
}

export function ErrorBoundary() {
  const error = useRouteError();
  const notFound = isRouteErrorResponse(error) && error.status === 404;
  return (
    <main className="page" style={{ maxWidth: 640, margin: '64px auto', padding: '0 16px' }}>
      <h1>{notFound ? 'Page not found' : 'Something went wrong'}</h1>
      <p>{notFound ? 'There is nothing at this address.' : 'Please reload the page. If it keeps happening, contact us.'}</p>
      <p>
        <a href="/">Go to the home page</a>
      </p>
    </main>
  );
}
