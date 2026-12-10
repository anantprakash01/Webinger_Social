/**
 * The landing page (/), rendered on the server. The loader fetches the featured creators anonymously and hands
 * them to TanStack Query, so the hero cards and the featured grid are in the HTML. If the API is slow or down,
 * the page is sent without them and the browser loads them, as before. Inside the app, navigating here skips
 * the server.
 */
import { dehydrate, HydrationBoundary, QueryClient, type DehydratedState } from '@tanstack/react-query';
import { data, useLoaderData, type HeadersFunction, type LoaderFunctionArgs, type MetaFunction } from 'react-router';
import { isMock } from '@/api/client';
import { FEATURED_QUERY, LandingPage } from '@/features/landing/pages/LandingPage';
import { searchKeys } from '@/features/search/hooks';
import { PRODUCT, SITE_DESCRIPTION } from '@/lib/documentTitle';
import { pageMeta } from '@/lib/seoMeta';
import { fetchPublicApi, PUBLIC_PAGE_CACHE, siteOrigin } from '@/lib/ssr';
import type { CreatorSearchPage } from '@/types';

const LANDING_TITLE = `${PRODUCT} — Book Instagram, TikTok, YouTube and UGC creators`;

interface LandingData {
  dehydrated: DehydratedState | null;
  origin: string | null;
}

export async function loader({ request }: LoaderFunctionArgs) {
  const origin = siteOrigin(request);
  // Mock mode keeps its data in the browser; there is nothing to fetch on the server.
  if (isMock) return { dehydrated: null, origin } satisfies LandingData;
  const query = new URLSearchParams(Object.entries(FEATURED_QUERY).map(([k, v]) => [k, String(v)]));
  try {
    const res = await fetchPublicApi(`/creators?${query}`, request);
    if (!res.ok) return { dehydrated: null, origin } satisfies LandingData;
    const cache = new QueryClient();
    cache.setQueryData(searchKeys.query(FEATURED_QUERY), (await res.json()) as CreatorSearchPage);
    return data<LandingData>({ dehydrated: dehydrate(cache), origin }, { headers: { 'Cache-Control': PUBLIC_PAGE_CACHE } });
  } catch {
    return { dehydrated: null, origin } satisfies LandingData; // API unreachable or slow: the browser loads them.
  }
}

/** Inside the app, open the page straight away and let it load the featured creators itself. */
export async function clientLoader(): Promise<LandingData> {
  return { dehydrated: null, origin: null };
}

export const headers: HeadersFunction = ({ loaderHeaders }) => loaderHeaders;

export const meta: MetaFunction<typeof loader> = ({ data: d }) => {
  if (!d?.origin) return [{ title: LANDING_TITLE }, { name: 'description', content: SITE_DESCRIPTION }];
  const url = `${d.origin}/`;
  return pageMeta({
    title: LANDING_TITLE,
    description: SITE_DESCRIPTION,
    url,
    // https://developers.google.com/search/docs/appearance/site-names and /structured-data/organization
    jsonLd: {
      '@context': 'https://schema.org',
      '@graph': [
        { '@type': 'WebSite', '@id': `${url}#website`, name: PRODUCT, url, publisher: { '@id': `${url}#organization` } },
        { '@type': 'Organization', '@id': `${url}#organization`, name: PRODUCT, url, logo: `${d.origin}/icon.svg` },
      ],
    },
  });
};

export default function LandingRoute() {
  const d = useLoaderData<LandingData>();
  return (
    <HydrationBoundary state={d?.dehydrated ?? undefined}>
      <LandingPage />
    </HydrationBoundary>
  );
}
