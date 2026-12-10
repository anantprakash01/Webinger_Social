/**
 * Category pages for search engines (SEO, v3.5): /influencers/<platform>/<niche>/<city>, each part optional but in
 * that order, e.g. /influencers/instagram, /influencers/fashion/mumbai, /influencers/instagram/food-and-drink/mumbai.
 * One URL per combination. The page shows the same creators as /search with the same filters.
 */
import type { CreatorCategory, Niche, Platform } from '@/types';
import { LOCATIONS, NICHES, NICHE_LABEL, PLATFORMS, PLATFORM_LABEL } from './catalog';

export interface Category {
  platform: Platform | null;
  niche: Niche | null;
  /** A city from the catalog (LOCATIONS), with its country, since search filters a city within a country. */
  city: { name: string; country: string } | null;
}

/** Pages with fewer creators are still shown but kept out of search engines and the sitemap (thin content). */
export const MIN_INDEXED_CREATORS = 3;

export const CATEGORY_ROOT = '/influencers';

/** "Food & drink" → "food-and-drink", "São Paulo" → "sao-paulo". */
export const slugify = (s: string) =>
  s
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/&/g, ' and ')
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');

const PLATFORM_BY_SLUG = new Map(PLATFORMS.map((p) => [p.value.toLowerCase(), p.value]));
const NICHE_BY_SLUG = new Map(NICHES.map((n) => [slugify(n.label), n.value]));
export const CATEGORY_CITIES = LOCATIONS.flatMap((l) => l.cities.map((name) => ({ name, country: l.country })));
const CITY_BY_SLUG = new Map(CATEGORY_CITIES.map((c) => [slugify(c.name), c]));
const CITY_BY_NAME = new Map(CATEGORY_CITIES.map((c) => [c.name.toLowerCase(), c]));

export const platformSlug = (p: Platform) => p.toLowerCase();
export const nicheSlug = (n: Niche) => slugify(NICHE_LABEL[n]);

/** The segments after /influencers/ → a category, or null when they don't name one (→ 404). */
export function parseCategory(segments: string[]): Category | null {
  const parts = segments.filter(Boolean).map((s) => s.toLowerCase());
  if (parts.length === 0 || parts.length > 3) return null;
  const c: Category = { platform: null, niche: null, city: null };
  let i = 0;
  if (PLATFORM_BY_SLUG.has(parts[i])) c.platform = PLATFORM_BY_SLUG.get(parts[i++])!;
  if (i < parts.length && NICHE_BY_SLUG.has(parts[i])) c.niche = NICHE_BY_SLUG.get(parts[i++])!;
  if (i < parts.length && CITY_BY_SLUG.has(parts[i])) c.city = CITY_BY_SLUG.get(parts[i++])!;
  return i === parts.length ? c : null;
}

export function categoryPath(c: Category): string {
  const parts = [c.platform && platformSlug(c.platform), c.niche && nicheSlug(c.niche), c.city && slugify(c.city.name)].filter(Boolean);
  return `${CATEGORY_ROOT}/${parts.join('/')}`;
}

/** "Instagram fashion influencers in Mumbai", "Food & drink UGC creators", "Influencers in Pune". */
export function categoryHeading(c: Category): string {
  const words = [
    c.platform && c.platform !== 'UGC' ? PLATFORM_LABEL[c.platform] : null,
    c.niche ? NICHE_LABEL[c.niche].toLowerCase() : null,
    c.platform === 'UGC' ? 'UGC creators' : 'influencers',
  ].filter(Boolean) as string[];
  const phrase = words.join(' ');
  return `${phrase.charAt(0).toUpperCase()}${phrase.slice(1)}${c.city ? ` in ${c.city.name}` : ''}`;
}

/** The search page's filters for a category (same creators, with every other filter available). */
export const categorySearchState = (c: Category) => ({
  platform: c.platform ?? undefined,
  niche: c.niche ?? undefined,
  country: c.city?.country,
  city: c.city?.name,
});

/** A count from GET /creators/categories as a category; null for cities the catalog doesn't know. */
export function categoryOfCount(row: CreatorCategory): Category | null {
  const city = row.city ? (CITY_BY_NAME.get(row.city.toLowerCase()) ?? null) : null;
  if (row.city && !city) return null;
  return { platform: row.platform, niche: row.niche, city };
}

export const sameCategory = (a: Category, b: Category) => a.platform === b.platform && a.niche === b.niche && a.city?.name === b.city?.name;

/** How many creators a category has, from GET /creators/categories (0 when absent). */
export function countOf(rows: CreatorCategory[], c: Category): number {
  const cityKey = (s: string | null | undefined) => (s ? s.toLowerCase() : null);
  const row = rows.find((r) => r.platform === c.platform && r.niche === c.niche && cityKey(r.city) === cityKey(c.city?.name));
  return row?.creators ?? 0;
}
