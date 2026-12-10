/**
 * Server rendering of the landing page and the legal pages: what the loaders fetch and return, and the tags
 * search engines and link previews read.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('@/api/client', async (importOriginal) => ({ ...(await importOriginal<typeof import('@/api/client')>()), isMock: false }));

const landing = await import('./landing');
const legal = await import('./legal');
const pricing = await import('./pricing');

type Tag = Record<string, unknown>;
type Wrapped<T> = { type: 'DataWithResponseInit'; data: T; init?: { headers?: Record<string, string> } };
const unwrap = <T>(out: unknown): { data: T; headers?: Record<string, string> } =>
  out && typeof out === 'object' && (out as { type?: string }).type === 'DataWithResponseInit'
    ? { data: (out as Wrapped<T>).data, headers: (out as Wrapped<T>).init?.headers }
    : { data: out as T };
const find = (tags: Tag[], key: string, value: string) => tags.find((t) => t[key] === value);

const page = { content: [{ username: 'leomakes', displayName: 'Leo Fernandes' }], page: 0, size: 11, totalElements: 1, totalPages: 1 };

let fetchMock: ReturnType<typeof vi.fn>;
beforeEach(() => {
  fetchMock = vi.fn();
  vi.stubGlobal('fetch', fetchMock);
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
});

describe('landing page', () => {
  type LandingData = { dehydrated: { queries: Array<{ queryKey: unknown[]; state: { data: unknown } }> } | null; origin: string | null };
  const run = async (url = 'http://localhost:5181/') =>
    unwrap<LandingData>(await landing.loader({ params: {}, request: new Request(url, { headers: { 'x-forwarded-for': '203.0.113.9' } }), context: {} } as never));

  it('fetches the featured creators the page shows, anonymously, and hands them to the page', async () => {
    fetchMock.mockResolvedValue(new Response(JSON.stringify(page), { status: 200 }));
    const r = await run();
    const [url, init] = fetchMock.mock.calls[0] as [string, { headers: Record<string, string> }];
    expect(url).toBe('http://localhost:8080/api/v1/creators?sort=relevance&size=11&page=0');
    expect(init.headers).toEqual({ Accept: 'application/json', 'X-Forwarded-For': '203.0.113.9' });
    // Same key as the page's useCreatorSearch(FEATURED_QUERY), so the browser does not fetch again.
    expect(r.data.dehydrated?.queries[0].queryKey).toEqual(['creators', 'search', { sort: 'relevance', size: 11, page: 0 }]);
    expect(r.data.dehydrated?.queries[0].state.data).toEqual(page);
    expect(r.headers?.['Cache-Control']).toContain('s-maxage=300');
  });

  it('sends the page without creators when the API is down or failing', async () => {
    fetchMock.mockRejectedValue(new TypeError('fetch failed'));
    expect((await run()).data).toEqual({ dehydrated: null, origin: 'http://localhost:5181' });
    fetchMock.mockResolvedValue(new Response('{}', { status: 500 }));
    expect((await run()).data).toEqual({ dehydrated: null, origin: 'http://localhost:5181' });
  });

  it('gives a title, description, canonical link and the site name for Google', async () => {
    vi.stubEnv('PUBLIC_SITE_URL', 'https://collab.example.in');
    fetchMock.mockResolvedValue(new Response(JSON.stringify(page), { status: 200 }));
    const tags = landing.meta({ data: (await run()).data } as never) as Tag[];
    expect(tags[0]).toEqual({ title: 'Webinger Collab — Book Instagram, TikTok, YouTube and UGC creators' });
    expect(find(tags, 'name', 'description')?.content).toMatch(/^Find, book and pay Instagram, TikTok, YouTube and UGC creators/);
    expect(find(tags, 'rel', 'canonical')?.href).toBe('https://collab.example.in/');
    expect(find(tags, 'property', 'og:type')?.content).toBe('website');
    const ld = tags.find((t) => 'script:ld+json' in t)?.['script:ld+json'] as { '@graph': Array<Record<string, unknown>> };
    expect(ld['@graph'].map((n) => n['@type'])).toEqual(['WebSite', 'Organization']);
    expect(ld['@graph'][0]).toMatchObject({ name: 'Webinger Collab', url: 'https://collab.example.in/' });
  });
});

describe('legal pages', () => {
  const tagsFor = (path: string) => {
    const loaded = legal.loader({ params: {}, request: new Request(`http://localhost:5181${path}`), context: {} } as never);
    return legal.meta({ data: loaded, location: { pathname: path } } as never) as Tag[];
  };

  it('gives each page its own title, description and canonical link', () => {
    const cases: Array<[string, string, RegExp]> = [
      ['/terms', 'Terms of use · Webinger Collab', /^The terms for brands and creators/],
      ['/privacy', 'Privacy notice · Webinger Collab', /DPDP Act 2023/],
      ['/refunds', 'Refund & cancellation policy · Webinger Collab', /^When brands are refunded/],
    ];
    for (const [path, title, description] of cases) {
      const tags = tagsFor(path);
      expect(tags[0]).toEqual({ title });
      expect(find(tags, 'name', 'description')?.content).toMatch(description);
      expect(find(tags, 'rel', 'canonical')?.href).toBe(`http://localhost:5181${path}`);
    }
    // A trailing slash points to the same canonical page.
    expect(find(tagsFor('/privacy/'), 'rel', 'canonical')?.href).toBe('http://localhost:5181/privacy');
  });

  it('may be cached for a day, since the text is static', () => {
    expect((legal.headers as () => Record<string, string>)()['Cache-Control']).toContain('s-maxage=86400');
  });
});

describe('pricing page', () => {
  type PricingData = { dehydrated: { queries: Array<{ queryKey: unknown[]; state: { data: unknown } }> } | null; origin: string | null; description: string | null };
  const fees = {
    plan: 'FREE',
    brandFeeBps: 1000,
    creatorFeeBps: 1500,
    plans: [
      { plan: 'FREE', name: 'Free', tagline: '', monthlyCents: 0, yearlyCents: 0, gstBps: 1800, brandFeeBps: 1000, creatorFeeBps: 1500, inquiryLimit: 5, features: [] },
      { plan: 'PRO', name: 'Pro', tagline: '', monthlyCents: 499900, yearlyCents: 4999000, gstBps: 1800, brandFeeBps: 500, creatorFeeBps: 1500, inquiryLimit: 50, features: [] },
    ],
  };
  const run = async () => unwrap<PricingData>(await pricing.loader({ params: {}, request: new Request('http://localhost:5181/pricing'), context: {} } as never));

  it('fetches the live plans and fees and builds the description from them', async () => {
    fetchMock.mockResolvedValue(new Response(JSON.stringify(fees), { status: 200 }));
    const r = await run();
    expect(fetchMock.mock.calls[0][0]).toBe('http://localhost:8080/api/v1/fees');
    // Same key as the page's usePlanOffers(), so the browser does not fetch again.
    expect(r.data.dehydrated?.queries[0].queryKey).toEqual(['fees', 'current']);
    expect(r.data.description).toBe('Free to join. Brands pay a 10% service fee per order, 5% on Pro (₹4,999/month). Creators join free and pay a 15% commission. Payment waits in escrow until the work is approved.');
    const tags = pricing.meta({ data: r.data } as never) as Tag[];
    expect(tags[0]).toEqual({ title: 'Pricing · Webinger Collab' });
    expect(find(tags, 'name', 'description')?.content).toBe(r.data.description);
    expect(find(tags, 'rel', 'canonical')?.href).toBe('http://localhost:5181/pricing');
  });

  it('falls back to a general description when the API is down', async () => {
    fetchMock.mockRejectedValue(new TypeError('fetch failed'));
    const r = await run();
    expect(r.data.dehydrated).toBeNull();
    const tags = pricing.meta({ data: r.data } as never) as Tag[];
    expect(find(tags, 'name', 'description')?.content).toMatch(/^Free to join for brands and creators/);
  });
});
