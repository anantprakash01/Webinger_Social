/**
 * Server rendering of /u/:username: what the loader fetches and returns, and the tags search engines and link
 * previews read. (The page itself is covered by the page-level tests; hydration was checked in Edge.)
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { CreatorProfile } from '@/types';
import { profileDescription, profileTitle } from '@/features/creators/seo';

vi.mock('@/api/client', async (importOriginal) => ({ ...(await importOriginal<typeof import('@/api/client')>()), isMock: false }));

const { loader, meta } = await import('./creator-profile');

const profile = {
  username: 'leomakes',
  displayName: 'Leo Fernandes',
  photoUrl: '/api/v1/files/avatars/leo.jpg',
  city: 'Mumbai',
  country: 'IN',
  niches: ['TECH', 'LIFESTYLE'],
  reach: { platform: 'INSTAGRAM', handle: 'leomakes', followers: 152_000 },
  startingPriceCents: 600_000,
  currency: 'INR',
  ratingAvg: 4.8,
  ratingCount: 23,
  verified: true,
  away: false,
  bio: 'Tech and everyday gear from Mumbai. </script><script>alert(1)</script>',
  completedOrders: 2,
  typicalAcceptHours: 12,
  languages: ['en', 'hi'],
  coverUrls: [],
  socials: [{ id: 's1', platform: 'INSTAGRAM', handle: 'leomakes', url: null, followers: 152_000, engagementRateBps: 420, verified: true }],
  packages: [],
  portfolio: [],
  reviews: [],
  memberSince: '2026-11-01T00:00:00Z',
  availability: { away: false, until: null, message: null },
  vettingStatus: 'APPROVED',
} as unknown as CreatorProfile;

type Result = { data: { dehydrated: { queries: Array<{ queryKey: unknown[]; state: { data: unknown } }> } | null; seo: Record<string, unknown> | null; notFound: boolean }; init?: { status?: number; headers?: Record<string, string> } };

/** The loader returns either plain data or React Router's data() wrapper; normalise both. */
async function run(url = 'http://localhost:5181/u/leomakes', headers: Record<string, string> = {}): Promise<Result> {
  const out = (await loader({ params: { username: 'leomakes' }, request: new Request(url, { headers }), context: {} } as never)) as unknown;
  if (out && typeof out === 'object' && 'type' in out && (out as { type: string }).type === 'DataWithResponseInit') return out as unknown as Result;
  return { data: out as Result['data'] };
}

let fetchMock: ReturnType<typeof vi.fn>;
beforeEach(() => {
  fetchMock = vi.fn();
  vi.stubGlobal('fetch', fetchMock);
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
});

describe('creator profile loader', () => {
  it('fetches the public profile anonymously and hands it to the page with SEO data', async () => {
    fetchMock.mockResolvedValue(new Response(JSON.stringify(profile), { status: 200 }));
    const r = await run('http://localhost:5181/u/leomakes', { 'x-forwarded-for': '203.0.113.9', cookie: 'secret=1', authorization: 'Bearer x' });

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit & { headers: Record<string, string> }];
    expect(url).toBe('http://localhost:8080/api/v1/creators/leomakes');
    // The visitor's address is passed on for rate limits; their cookies and tokens never are.
    expect(init.headers).toEqual({ Accept: 'application/json', 'X-Forwarded-For': '203.0.113.9' });

    expect(r.init?.headers?.['Cache-Control']).toContain('s-maxage=300');
    expect(r.data.dehydrated?.queries[0].queryKey).toEqual(['creators', 'profile', 'leomakes']);
    expect(r.data.dehydrated?.queries[0].state.data).toEqual(profile);
    expect(r.data.seo).toMatchObject({
      title: 'Leo Fernandes (@leomakes) — Tech and Lifestyle creator in Mumbai · Webinger Collab',
      url: 'http://localhost:5181/u/leomakes',
      image: 'http://localhost:5181/api/v1/files/avatars/leo.jpg',
    });
  });

  it('uses the public site address and the API address from the environment', async () => {
    vi.stubEnv('PUBLIC_SITE_URL', 'https://collab.example.in/');
    vi.stubEnv('API_ORIGIN', 'http://api.internal:8080');
    fetchMock.mockResolvedValue(new Response(JSON.stringify(profile), { status: 200 }));
    const r = await run('http://10.0.0.5:3000/u/leomakes');
    expect(fetchMock.mock.calls[0][0]).toBe('http://api.internal:8080/api/v1/creators/leomakes');
    expect(r.data.seo).toMatchObject({ url: 'https://collab.example.in/u/leomakes', image: 'https://collab.example.in/api/v1/files/avatars/leo.jpg' });
  });

  it('answers 404 for an unknown or unapproved profile, without data, so the browser can still show an owner their preview', async () => {
    fetchMock.mockResolvedValue(new Response('{}', { status: 404 }));
    const r = await run();
    expect(r.init?.status).toBe(404);
    expect(r.data).toEqual({ dehydrated: null, seo: null, notFound: true });
  });

  it('sends the page without data when the API is down or failing, so the browser loads it', async () => {
    fetchMock.mockRejectedValue(new TypeError('fetch failed'));
    expect((await run()).data).toEqual({ dehydrated: null, seo: null, notFound: false });
    fetchMock.mockResolvedValue(new Response('{}', { status: 503 }));
    expect((await run()).data).toEqual({ dehydrated: null, seo: null, notFound: false });
  });
});

describe('creator profile tags', () => {
  type Tag = Record<string, unknown>;
  const tagsFor = async () => {
    fetchMock.mockResolvedValue(new Response(JSON.stringify(profile), { status: 200 }));
    const r = await run();
    return meta({ data: r.data } as never) as Tag[];
  };

  it('gives search engines and link previews a title, description, canonical link, image and schema.org data', async () => {
    const tags = await tagsFor();
    const find = (key: string, value: string) => tags.find((t) => t[key] === value);
    expect(tags[0]).toEqual({ title: 'Leo Fernandes (@leomakes) — Tech and Lifestyle creator in Mumbai · Webinger Collab' });
    expect(find('name', 'description')?.content).toBe(
      'Leo Fernandes is a tech and lifestyle creator in Mumbai with 152K Instagram followers. Packages from ₹6,000. Rated 4.8 from 23 reviews. Book on Webinger Collab with payment held in escrow.',
    );
    expect(find('rel', 'canonical')).toMatchObject({ tagName: 'link', href: 'http://localhost:5181/u/leomakes' });
    expect(find('property', 'og:type')?.content).toBe('profile');
    expect(find('property', 'og:image')?.content).toBe('http://localhost:5181/api/v1/files/avatars/leo.jpg');
    expect(find('name', 'twitter:card')?.content).toBe('summary');
    const ld = tags.find((t) => 'script:ld+json' in t)?.['script:ld+json'] as { '@type': string; mainEntity: Record<string, unknown> & { interactionStatistic: Array<Record<string, unknown>> } };
    expect(ld['@type']).toBe('ProfilePage');
    expect(ld.mainEntity).toMatchObject({ '@type': 'Person', name: 'Leo Fernandes', alternateName: '@leomakes', knowsAbout: ['Tech', 'Lifestyle'] });
    expect(ld.mainEntity.interactionStatistic[0]).toMatchObject({ interactionType: 'https://schema.org/FollowAction', userInteractionCount: 152_000 });
  });

  it('marks a missing profile noindex and falls back to the site title when there is no data', () => {
    const missing = meta({ data: { dehydrated: null, seo: null, notFound: true } } as never) as Tag[];
    expect(missing).toContainEqual({ name: 'robots', content: 'noindex' });
    expect(missing[0]).toEqual({ title: 'Creator not found · Webinger Collab' });
    const none = meta({ data: { dehydrated: null, seo: null, notFound: false } } as never) as Tag[];
    expect(none).toEqual([{ title: 'Webinger Collab — Creator Marketplace' }]);
  });
});

describe('profile wording', () => {
  it('reads naturally with one, two or three niches and without optional facts', () => {
    const p = (over: Partial<CreatorProfile>) => ({ ...profile, ...over }) as CreatorProfile;
    expect(profileTitle(p({ niches: ['FOOD'] as never, city: null as never }))).toBe('Leo Fernandes (@leomakes) — Food & drink creator');
    expect(profileDescription(p({ niches: ['TECH', 'FOOD', 'TRAVEL'] as never }))).toMatch(/^Leo Fernandes is a tech, food & drink and travel creator in Mumbai/);
    expect(profileDescription(p({ reach: null, startingPriceCents: null, ratingAvg: null, ratingCount: 0, city: null as never }))).toBe(
      'Leo Fernandes is a tech and lifestyle creator. Book on Webinger Collab with payment held in escrow.',
    );
  });
});
