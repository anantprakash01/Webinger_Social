/** /influencers: links to every platform, niche and city with creators, rendered on the server (SEO v3.5). */
import { HydrationBoundary, type DehydratedState } from '@tanstack/react-query';
import { data, useLoaderData, type HeadersFunction, type LoaderFunctionArgs, type MetaFunction } from 'react-router';
import { isMock } from '@/api/client';
import { categoryKeys } from '@/features/categories/hooks';
import { CategoriesHubPage } from '@/features/categories/pages/CategoryPage';
import { CATEGORY_ROOT } from '@/lib/categories';
import { PRODUCT } from '@/lib/documentTitle';
import { pageMeta } from '@/lib/seoMeta';
import { prefetchPublic, PUBLIC_PAGE_CACHE, siteOrigin } from '@/lib/ssr';

const TITLE = `Find influencers by platform, niche and city · ${PRODUCT}`;
const DESCRIPTION = 'Browse vetted Instagram, TikTok, YouTube and UGC creators by niche and city. Prices up front; payment held in escrow until you approve the work.';

interface HubData {
  dehydrated: DehydratedState | null;
  origin: string | null;
}

export async function loader({ request }: LoaderFunctionArgs) {
  const origin = siteOrigin(request);
  if (isMock) return { dehydrated: null, origin } satisfies HubData;
  const { dehydrated } = await prefetchPublic(request, [{ queryKey: categoryKeys.counts, path: '/creators/categories' }]);
  return data<HubData>({ dehydrated, origin }, { headers: { 'Cache-Control': PUBLIC_PAGE_CACHE } });
}

export async function clientLoader(): Promise<HubData> {
  return { dehydrated: null, origin: null };
}

export const headers: HeadersFunction = ({ loaderHeaders }) => loaderHeaders;

export const meta: MetaFunction<typeof loader> = ({ data: d }) =>
  d?.origin ? pageMeta({ title: TITLE, description: DESCRIPTION, url: `${d.origin}${CATEGORY_ROOT}` }) : [{ title: TITLE }, { name: 'description', content: DESCRIPTION }];

export default function CategoriesHubRoute() {
  const d = useLoaderData<HubData>();
  return (
    <HydrationBoundary state={d?.dehydrated ?? undefined}>
      <CategoriesHubPage />
    </HydrationBoundary>
  );
}
