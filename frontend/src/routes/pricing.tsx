/**
 * /pricing, rendered on the server. The loader fetches the live plans and fees (GET /fees) and hands them to
 * TanStack Query; the description search engines show is built from the same numbers, so it never goes stale when
 * an admin changes a fee. If the API is slow or down, the page is sent without data and the browser loads it.
 */
import { dehydrate, HydrationBoundary, QueryClient, type DehydratedState } from '@tanstack/react-query';
import { data, useLoaderData, type HeadersFunction, type LoaderFunctionArgs, type MetaFunction } from 'react-router';
import { isMock } from '@/api/client';
import { planKeys } from '@/features/plans/hooks';
import { pricingDescription } from '@/features/plans/seo';
import { PricingPage } from '@/features/plans/pages/PricingPage';
import { PRODUCT } from '@/lib/documentTitle';
import { pageMeta } from '@/lib/seoMeta';
import { fetchPublicApi, PUBLIC_PAGE_CACHE, siteOrigin } from '@/lib/ssr';
import type { PublicFees } from '@/types';

const TITLE = `Pricing · ${PRODUCT}`;
const FALLBACK_DESCRIPTION = `Free to join for brands and creators. Brands pay a service fee per order, lower on the Pro and Premium plans; payment waits in escrow until you approve the work.`;

interface PricingData {
  dehydrated: DehydratedState | null;
  origin: string | null;
  description: string | null;
}

export async function loader({ request }: LoaderFunctionArgs) {
  const origin = siteOrigin(request);
  const empty: PricingData = { dehydrated: null, origin, description: null };
  // Mock mode keeps its data in the browser; there is nothing to fetch on the server.
  if (isMock) return empty;
  try {
    const res = await fetchPublicApi('/fees', request);
    if (!res.ok) return empty;
    const fees = (await res.json()) as PublicFees;
    const cache = new QueryClient();
    cache.setQueryData(planKeys.offers, fees);
    return data<PricingData>({ dehydrated: dehydrate(cache), origin, description: pricingDescription(fees) }, { headers: { 'Cache-Control': PUBLIC_PAGE_CACHE } });
  } catch {
    return empty; // API unreachable or slow: the browser loads the plans.
  }
}

/** Inside the app, open the page straight away and let it load the plans itself. */
export async function clientLoader(): Promise<PricingData> {
  return { dehydrated: null, origin: null, description: null };
}

export const headers: HeadersFunction = ({ loaderHeaders }) => loaderHeaders;

export const meta: MetaFunction<typeof loader> = ({ data: d }) => {
  const description = d?.description ?? FALLBACK_DESCRIPTION;
  if (!d?.origin) return [{ title: TITLE }, { name: 'description', content: description }];
  return pageMeta({ title: TITLE, description, url: `${d.origin}/pricing` });
};

export default function PricingRoute() {
  const d = useLoaderData<PricingData>();
  return (
    <HydrationBoundary state={d?.dehydrated ?? undefined}>
      <PricingPage />
    </HydrationBoundary>
  );
}
