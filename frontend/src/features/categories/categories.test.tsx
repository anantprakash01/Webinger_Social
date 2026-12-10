/** Category pages (/influencers/…) and the hub, in mock mode, plus the mock's GET /creators/categories and /sitemap. */
import { beforeEach, describe, expect, it } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import { api } from '@/api/client';
import { App } from '@/app/App';
import { categoryPath, CATEGORY_CITIES } from '@/lib/categories';

function renderAt(path: string) {
  window.history.pushState({}, '', path);
  return render(<App />);
}

beforeEach(async () => {
  await api.dev.reset();
  await api.auth.logout().catch(() => {});
});

describe('category counts (mock GET /creators/categories)', () => {
  it('match what search shows for the same filters, as in the backend', async () => {
    const { categories } = await api.creators.categories();
    expect(categories.length).toBeGreaterThan(20);
    for (const c of categories) {
      expect(c.platform ?? c.niche ?? c.city).not.toBeNull();
      const country = c.city ? CATEGORY_CITIES.find((x) => x.name.toLowerCase() === c.city!.toLowerCase())?.country : undefined;
      if (c.city && !country) continue; // cities the catalog doesn't know have no page
      const page = await api.creators.search({ platform: c.platform ?? undefined, niche: c.niche ?? undefined, country, city: c.city ?? undefined, size: 1 });
      expect(page.totalElements, JSON.stringify(c)).toBe(c.creators);
    }
  });

  it('the sitemap lists exactly the creators search shows', async () => {
    const { creators } = await api.creators.sitemap();
    const all = await api.creators.search({ size: 1 });
    expect(creators).toHaveLength(all.totalElements);
    expect(creators.map((c) => c.username)).toContain('leomakes');
    expect(creators.every((c) => !Number.isNaN(Date.parse(c.updatedAt)))).toBe(true);
  });
});

describe('category page', () => {
  it('shows the creators search shows, a link into search, breadcrumbs and related categories', async () => {
    const expected = await api.creators.search({ platform: 'INSTAGRAM', size: 24 });
    renderAt('/influencers/instagram');
    expect(await screen.findByRole('heading', { level: 1, name: 'Instagram influencers' })).toBeInTheDocument();
    expect(await screen.findByText(new RegExp(`^${expected.totalElements} vetted creators`))).toBeInTheDocument();
    expect(screen.getAllByRole('article')).toHaveLength(expected.content.length);
    expect(within(screen.getByRole('navigation', { name: 'Breadcrumb' })).getByRole('link', { name: 'Influencers' })).toHaveAttribute('href', '/influencers');
    expect(screen.getByRole('link', { name: /in search$/ })).toHaveAttribute('href', '/search?platform=instagram');
    // Narrower: Instagram + a niche, only those with creators.
    const narrower = await screen.findByRole('region', { name: 'Narrow down' });
    const links = within(narrower).getAllByRole('link');
    expect(links.length).toBeGreaterThan(0);
    expect(links.every((l) => /^\/influencers\/instagram\/[a-z-]+$/.test(l.getAttribute('href') ?? ''))).toBe(true);
    // Related: other platforms.
    expect(within(await screen.findByRole('region', { name: 'Related' })).queryByRole('link', { name: 'Instagram influencers' })).toBeNull();
  });

  it('filters by city within its country', async () => {
    renderAt(categoryPath({ platform: null, niche: null, city: { name: 'Mumbai', country: 'IN' } }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Influencers in Mumbai' })).toBeInTheDocument();
    expect(await screen.findByRole('link', { name: /in search$/ })).toHaveAttribute('href', '/search?country=IN&city=Mumbai');
  });

  it('says "page not found" for names it does not know', async () => {
    renderAt('/influencers/atlantis');
    expect(await screen.findByText('Page not found')).toBeInTheDocument();
  });
});

describe('category hub', () => {
  it('links every platform, niche and city that has creators', async () => {
    const { categories } = await api.creators.categories();
    renderAt('/influencers');
    expect(await screen.findByRole('heading', { level: 1, name: 'Find influencers by platform, niche and city' })).toBeInTheDocument();
    const byNiche = await screen.findByRole('region', { name: 'By niche' });
    const niches = categories.filter((c) => c.niche && !c.platform && !c.city);
    expect(within(byNiche).getAllByRole('link')).toHaveLength(niches.length);
    expect(within(screen.getByRole('region', { name: 'By platform' })).getByRole('link', { name: 'YouTube influencers' })).toHaveAttribute('href', '/influencers/youtube');
  });
});
