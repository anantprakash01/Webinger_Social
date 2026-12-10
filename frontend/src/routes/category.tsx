/**
 * /influencers/<platform>/<niche>/<city>, rendered on the server (SEO v3.5). The loader:
 * - answers 404 when the segments don't name a category, and redirects (301) other spellings, such as capitals or a
 *   trailing slash, to the one canonical address;
 * - fetches the first page of creators (the search page's own query for these filters) and the category counts
 *   (for related links), and hands both to TanStack Query;
 * - marks categories with fewer than MIN_INDEXED_CREATORS creators noindex, so thin pages stay out of search engines.
 */
import { HydrationBoundary, type DehydratedState } from '@tanstack/react-query';
import { data, redirect, useLoaderData, useParams, type HeadersFunction, type LoaderFunctionArgs, type MetaFunction } from 'react-router';
import { isMock } from '@/api/client';
import { NotFound } from '@/app/pages/Placeholder';
import { categoryKeys } from '@/features/categories/hooks';
import { CategoryPage, categoryQuery, categoryTrail } from '@/features/categories/pages/CategoryPage';
import { searchKeys } from '@/features/search/hooks';
import { CATEGORY_ROOT, categoryHeading, categoryPath, MIN_INDEXED_CREATORS, parseCategory } from '@/lib/categories';
import { PRODUCT } from '@/lib/documentTitle';
import { pageMeta } from '@/lib/seoMeta';
import { apiQueryString, prefetchPublic, PUBLIC_PAGE_CACHE, siteOrigin } from '@/lib/ssr';
import type { CreatorSearchPage } from '@/types';

interface CategoryData {
  dehydrated: DehydratedState | null;
  origin: string | null;
  notFound: boolean;
  /** Creators in this category; null when unknown (mock mode, API down). */
  total: number | null;
}

const categoryOf = (splat: string | undefined) => parseCategory((splat ?? '').split('/'));

export async function loader({ params, request }: LoaderFunctionArgs) {
  const origin = siteOrigin(request);
  const category = categoryOf(params['*']);
  if (!category) return data<CategoryData>({ dehydrated: null, origin, notFound: true, total: null }, { status: 404 });
  const canonical = categoryPath(category);
  if (new URL(request.url).pathname !== canonical) throw redirect(canonical, 301);
  if (isMock) return { dehydrated: null, origin, notFound: false, total: null } satisfies CategoryData;

  const query = categoryQuery(category);
  const { dehydrated, results } = await prefetchPublic(request, [
    { queryKey: searchKeys.query(query), path: `/creators${apiQueryString(query)}` },
    { queryKey: categoryKeys.counts, path: '/creators/categories' },
  ]);
  const total = (results[0] as CreatorSearchPage | null)?.totalElements ?? null;
  return data<CategoryData>({ dehydrated, origin, notFound: false, total }, { headers: { 'Cache-Control': PUBLIC_PAGE_CACHE } });
}

/** Inside the app, open the page straight away and let it load its creators. */
export async function clientLoader(): Promise<CategoryData> {
  return { dehydrated: null, origin: null, notFound: false, total: null };
}

export const headers: HeadersFunction = ({ loaderHeaders }) => loaderHeaders;

export const meta: MetaFunction<typeof loader> = ({ data: d, params }) => {
  const category = categoryOf(params['*']);
  if (!category || d?.notFound) return [{ title: `Page not found · ${PRODUCT}` }, { name: 'robots', content: 'noindex' }];
  const heading = categoryHeading(category);
  const title = `${heading} · ${PRODUCT}`;
  const total = d?.total ?? null;
  const description =
    total !== null && total > 0
      ? `${total} vetted ${heading.charAt(0).toLowerCase()}${heading.slice(1)} with prices up front. Compare followers, ratings and packages, then book with payment held in escrow until you approve the work.`
      : `Vetted ${heading.charAt(0).toLowerCase()}${heading.slice(1)} with prices up front. Book with payment held in escrow until you approve the work.`;
  if (!d?.origin) return [{ title }, { name: 'description', content: description }];

  const crumbs = [
    { name: 'Home', path: '/' },
    { name: 'Influencers', path: CATEGORY_ROOT },
    ...categoryTrail(category).map((t) => ({ name: categoryHeading(t), path: categoryPath(t) })),
    { name: heading, path: categoryPath(category) },
  ];
  const tags = pageMeta({
    title,
    description,
    url: `${d.origin}${categoryPath(category)}`,
    jsonLd: {
      '@context': 'https://schema.org',
      '@type': 'BreadcrumbList',
      itemListElement: crumbs.map((c, i) => ({ '@type': 'ListItem', position: i + 1, name: c.name, item: `${d.origin}${c.path}` })),
    },
  });
  // Thin pages stay out of search engines (unknown counts are not treated as thin, so an API hiccup never deindexes).
  if (total !== null && total < MIN_INDEXED_CREATORS) tags.push({ name: 'robots', content: 'noindex, follow' });
  return tags;
};

export default function CategoryRoute() {
  const d = useLoaderData<CategoryData>();
  const category = categoryOf(useParams()['*']);
  if (!category || d?.notFound) return <NotFound />;
  return (
    <HydrationBoundary state={d?.dehydrated ?? undefined}>
      <CategoryPage category={category} />
    </HydrationBoundary>
  );
}
