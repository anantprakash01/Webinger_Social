import { describe, expect, it } from 'vitest';
import { categoryHeading, categoryOfCount, categoryPath, countOf, parseCategory, slugify, type Category } from './categories';
import { robotsTxt, sitemapUrls, sitemapXml } from './seoFiles';
import { NICHES, PLATFORMS } from './catalog';

const cat = (platform: Category['platform'], niche: Category['niche'], city: string | null, country = 'IN'): Category => ({
  platform,
  niche,
  city: city ? { name: city, country } : null,
});

describe('category addresses', () => {
  it('makes readable slugs', () => {
    expect(slugify('Food & drink')).toBe('food-and-drink');
    expect(slugify('São Paulo')).toBe('sao-paulo');
    expect(slugify('New York')).toBe('new-york');
  });

  it('round-trips every platform and niche, alone and combined with a city', () => {
    for (const p of PLATFORMS)
      for (const n of NICHES) {
        for (const c of [cat(p.value, null, null), cat(null, n.value, null), cat(p.value, n.value, null), cat(p.value, n.value, 'Mumbai'), cat(null, n.value, 'Mumbai')]) {
          const path = categoryPath(c);
          expect(parseCategory(path.split('/').slice(2))).toEqual(c);
        }
      }
    expect(categoryPath(cat('INSTAGRAM', 'FOOD', 'Mumbai'))).toBe('/influencers/instagram/food-and-drink/mumbai');
    expect(categoryPath(cat(null, null, 'São Paulo', 'BR'))).toBe('/influencers/sao-paulo');
    expect(parseCategory(['sao-paulo'])).toEqual(cat(null, null, 'São Paulo', 'BR'));
  });

  it('accepts parts only in platform → niche → city order, and only known names', () => {
    expect(parseCategory(['fashion', 'instagram'])).toBeNull();
    expect(parseCategory(['mumbai', 'fashion'])).toBeNull();
    expect(parseCategory(['instagram', 'instagram'])).toBeNull();
    expect(parseCategory(['atlantis'])).toBeNull();
    expect(parseCategory([])).toBeNull();
    expect(parseCategory(['instagram', 'fashion', 'mumbai', 'extra'])).toBeNull();
    // Case doesn't matter when reading; the route redirects to the lower-case address.
    expect(parseCategory(['Instagram', 'FASHION'])).toEqual(cat('INSTAGRAM', 'FASHION', null));
  });

  it('names pages the way people search', () => {
    expect(categoryHeading(cat('INSTAGRAM', 'FASHION', 'Mumbai'))).toBe('Instagram fashion influencers in Mumbai');
    expect(categoryHeading(cat(null, 'FOOD', null))).toBe('Food & drink influencers');
    expect(categoryHeading(cat('UGC', 'BEAUTY', null))).toBe('Beauty UGC creators');
    expect(categoryHeading(cat('YOUTUBE', null, null))).toBe('YouTube influencers');
    expect(categoryHeading(cat(null, null, 'Pune'))).toBe('Influencers in Pune');
  });

  it('reads counts from GET /creators/categories, ignoring cities the catalog does not know', () => {
    const rows = [
      { platform: 'INSTAGRAM' as const, niche: null, city: 'Mumbai', creators: 4 },
      { platform: null, niche: 'TECH' as const, city: null, creators: 2 },
      { platform: null, niche: null, city: 'Atlantis', creators: 1 },
    ];
    expect(countOf(rows, cat('INSTAGRAM', null, 'Mumbai'))).toBe(4);
    expect(countOf(rows, cat('INSTAGRAM', null, null))).toBe(0);
    expect(categoryOfCount(rows[0])).toEqual(cat('INSTAGRAM', null, 'Mumbai'));
    expect(categoryOfCount(rows[2])).toBeNull();
  });
});

describe('sitemap and robots.txt', () => {
  const categories = [
    { platform: 'INSTAGRAM' as const, niche: null, city: null, creators: 9 },
    { platform: null, niche: 'TECH' as const, city: 'Mumbai', creators: 3 },
    { platform: null, niche: 'PETS' as const, city: null, creators: 2 }, // too few: not listed
    { platform: null, niche: null, city: 'Atlantis', creators: 5 }, // unknown city: not listed
  ];
  const creators = [{ username: 'leomakes', updatedAt: '2026-12-01T10:00:00Z' }];

  it('lists fixed pages, categories with enough creators, and live profiles with their last change', () => {
    const urls = sitemapUrls(categories, creators);
    expect(urls.map((u) => u.path)).toEqual([
      '/',
      '/search',
      '/pricing',
      '/influencers',
      '/terms',
      '/privacy',
      '/refunds',
      '/influencers/instagram',
      '/influencers/tech/mumbai',
      '/u/leomakes',
    ]);
    expect(urls.at(-1)).toEqual({ path: '/u/leomakes', lastmod: '2026-12-01' });
    // API down: the fixed pages only.
    expect(sitemapUrls(null, null)).toHaveLength(7);
  });

  it('writes valid, escaped XML with absolute addresses', () => {
    const xml = sitemapXml('https://collab.example.in', [{ path: '/u/a&b' }, { path: '/u/leomakes', lastmod: '2026-12-01' }]);
    expect(xml).toMatch(/^<\?xml version="1.0" encoding="UTF-8"\?>\n<urlset xmlns="http:\/\/www.sitemaps.org\/schemas\/sitemap\/0.9">/);
    expect(xml).toContain('<loc>https://collab.example.in/u/a&amp;b</loc>');
    expect(xml).toContain('<url><loc>https://collab.example.in/u/leomakes</loc><lastmod>2026-12-01</lastmod></url>');
  });

  it('keeps signed-in areas out of crawlers and points to the sitemap', () => {
    const txt = robotsTxt('https://collab.example.in');
    expect(txt).toContain('Disallow: /brand/');
    expect(txt).toContain('Disallow: /admin/');
    expect(txt).not.toContain('Disallow: /u/');
    expect(txt).toContain('Sitemap: https://collab.example.in/sitemap.xml');
  });
});

describe('robots.txt on a test site (SITE_NOINDEX)', () => {
  it('disallows everything and offers no sitemap', () => {
    expect(robotsTxt('https://uat.example.in', true)).toBe('User-agent: *\nDisallow: /\n');
  });
});
