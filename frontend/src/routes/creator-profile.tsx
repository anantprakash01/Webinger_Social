/**
 * /u/:username, rendered on the server (FR-15 + SEO). The loader fetches the public profile anonymously, so
 * search engines and link previews get the full page, a title, a description, a preview image and schema.org
 * data. The page itself is the same CreatorProfilePage as before: the fetched profile is handed to TanStack
 * Query, so the browser does not fetch it again.
 *
 * - Unknown or unapproved usernames answer 404 (noindex). The page still asks the API from the browser, so a
 *   signed-in owner or admin opening their own unapproved profile still sees the preview.
 * - Navigating here inside the app skips the server: the page loads its data in the browser, as before.
 * - If the API is slow or down, the page is sent without data and the browser loads it.
 */
import { dehydrate, HydrationBoundary, QueryClient, type DehydratedState } from '@tanstack/react-query';
import { data, useLoaderData, type HeadersFunction, type LoaderFunctionArgs, type MetaDescriptor, type MetaFunction } from 'react-router';
import { isMock } from '@/api/client';
import { creatorKeys } from '@/features/creators/hooks';
import { CreatorProfilePage } from '@/features/creators/pages/CreatorProfilePage';
import { profileDescription, profileJsonLd, profileTitle } from '@/features/creators/seo';
import { DEFAULT_TITLE, PRODUCT } from '@/lib/documentTitle';
import { absoluteUrl, fetchPublicApi, PUBLIC_PAGE_CACHE, siteOrigin } from '@/lib/ssr';
import type { CreatorProfile } from '@/types';

interface Seo {
  title: string;
  description: string;
  url: string;
  image: string | null;
  username: string;
  jsonLd: ReturnType<typeof profileJsonLd>;
}

interface ProfileData {
  dehydrated: DehydratedState | null;
  seo: Seo | null;
  notFound: boolean;
}

const EMPTY: ProfileData = { dehydrated: null, seo: null, notFound: false };

export async function loader({ params, request }: LoaderFunctionArgs) {
  const username = params.username ?? '';
  // Mock mode keeps its data in the browser; there is nothing to fetch on the server.
  if (isMock) return EMPTY;
  let res: Response;
  try {
    res = await fetchPublicApi(`/creators/${encodeURIComponent(username)}`, request);
  } catch {
    return EMPTY; // API unreachable or slow: the browser will load the profile.
  }
  if (res.status === 404) {
    return data<ProfileData>({ ...EMPTY, notFound: true }, { status: 404, headers: { 'Cache-Control': 'public, max-age=60' } });
  }
  if (!res.ok) return EMPTY;
  const profile = (await res.json()) as CreatorProfile;

  const origin = siteOrigin(request);
  const url = `${origin}/u/${encodeURIComponent(profile.username)}`;
  const image = absoluteUrl(origin, profile.photoUrl);
  const cache = new QueryClient();
  cache.setQueryData(creatorKeys.profile(username), profile);
  return data<ProfileData>(
    {
      dehydrated: dehydrate(cache),
      seo: { title: `${profileTitle(profile)} · ${PRODUCT}`, description: profileDescription(profile), url, image, username: profile.username, jsonLd: profileJsonLd(profile, url, image) },
      notFound: false,
    },
    { headers: { 'Cache-Control': PUBLIC_PAGE_CACHE } },
  );
}

/** Inside the app, open the profile straight away and let the page load its data (no server round trip). */
export async function clientLoader(): Promise<ProfileData> {
  return EMPTY;
}

export const headers: HeadersFunction = ({ loaderHeaders }) => loaderHeaders;

export const meta: MetaFunction<typeof loader> = ({ data: d }) => {
  const seo = d?.seo;
  if (!seo) {
    return d?.notFound
      ? [{ title: `Creator not found · ${PRODUCT}` }, { name: 'robots', content: 'noindex' }]
      : [{ title: DEFAULT_TITLE }];
  }
  const tags: MetaDescriptor[] = [
    { title: seo.title },
    { name: 'description', content: seo.description },
    { tagName: 'link', rel: 'canonical', href: seo.url },
    { property: 'og:type', content: 'profile' },
    { property: 'og:site_name', content: PRODUCT },
    { property: 'og:title', content: seo.title },
    { property: 'og:description', content: seo.description },
    { property: 'og:url', content: seo.url },
    { property: 'profile:username', content: seo.username },
    { name: 'twitter:card', content: 'summary' },
    { name: 'twitter:title', content: seo.title },
    { name: 'twitter:description', content: seo.description },
    { 'script:ld+json': seo.jsonLd },
  ];
  if (seo.image) {
    tags.push({ property: 'og:image', content: seo.image }, { property: 'og:image:alt', content: seo.title }, { name: 'twitter:image', content: seo.image });
  }
  return tags;
};

export default function CreatorProfileRoute() {
  const d = useLoaderData<ProfileData>();
  return (
    <HydrationBoundary state={d?.dehydrated ?? undefined}>
      <CreatorProfilePage />
    </HydrationBoundary>
  );
}
