/**
 * /search, rendered on the server with the first page of results for the filters in the URL (the same query the
 * page sends, via parseSearchUrl + toApiQuery). Plain /search may be indexed; any filtered or keyword search is
 * noindex: there are endless combinations of near-duplicates, and the category pages (/influencers/…) are the
 * pages meant to rank. Inside the app, changing filters never goes to the server.
 */
import { HydrationBoundary, type DehydratedState } from '@tanstack/react-query';
import { data, useLoaderData, type HeadersFunction, type LoaderFunctionArgs, type MetaFunction } from 'react-router';
import { isMock } from '@/api/client';
import { searchKeys } from '@/features/search/hooks';
import { SearchPage } from '@/features/search/pages/SearchPage';
import { parseSearchUrl, toApiQuery } from '@/features/search/schemas';
import { PRODUCT } from '@/lib/documentTitle';
import { pageMeta } from '@/lib/seoMeta';
import { apiQueryString, prefetchPublic, PUBLIC_PAGE_CACHE, siteOrigin } from '@/lib/ssr';

const TITLE = `Find creators · ${PRODUCT}`;
const DESCRIPTION = 'Search vetted Instagram, TikTok, YouTube and UGC creators by niche, city, followers, price, language and rating. Prices up front; payment held in escrow until you approve the work.';

interface SearchData {
  dehydrated: DehydratedState | null;
  origin: string | null;
  filtered: boolean;
}

export async function loader({ request }: LoaderFunctionArgs) {
  const url = new URL(request.url);
  const origin = siteOrigin(request);
  const filtered = [...url.searchParams.keys()].length > 0;
  if (isMock) return { dehydrated: null, origin, filtered } satisfies SearchData;
  const query = toApiQuery(parseSearchUrl(url.searchParams));
  const { dehydrated } = await prefetchPublic(request, [{ queryKey: searchKeys.query(query), path: `/creators${apiQueryString(query)}` }]);
  return data<SearchData>({ dehydrated, origin, filtered }, { headers: { 'Cache-Control': PUBLIC_PAGE_CACHE } });
}

/** Inside the app, filters change in the browser only. */
export async function clientLoader(): Promise<SearchData> {
  return { dehydrated: null, origin: null, filtered: false };
}

export const headers: HeadersFunction = ({ loaderHeaders }) => loaderHeaders;

export const meta: MetaFunction<typeof loader> = ({ data: d }) => {
  if (!d?.origin) return [{ title: TITLE }, { name: 'description', content: DESCRIPTION }];
  if (d.filtered) return [{ title: TITLE }, { name: 'description', content: DESCRIPTION }, { name: 'robots', content: 'noindex, follow' }];
  return pageMeta({ title: TITLE, description: DESCRIPTION, url: `${d.origin}/search` });
};

export default function SearchRoute() {
  const d = useLoaderData<SearchData>();
  return (
    <HydrationBoundary state={d?.dehydrated ?? undefined}>
      <SearchPage />
    </HydrationBoundary>
  );
}
