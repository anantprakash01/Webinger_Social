/**
 * What search engines and link previews show for a creator profile (/u/:username). The same title is used for
 * the browser tab, so the server's <title> and the page's own title never disagree.
 */
import { placeLabel } from '@/components/creator';
import { NICHE_LABEL, PLATFORM_LABEL, formatCompact } from '@/lib/catalog';
import { formatMoney } from '@/lib/money';
import type { CreatorProfile } from '@/types';

const niches = (p: CreatorProfile) => p.niches.map((n) => NICHE_LABEL[n] ?? n);

/** ["Tech", "Food", "Travel"] → "tech, food and travel" */
const spoken = (items: string[]) =>
  items.length < 2 ? (items[0] ?? '') : `${items.slice(0, -1).join(', ')} and ${items[items.length - 1]}`;

/** "Leo Fernandes (@leofernandes) — Fashion and Travel creator in Mumbai" */
export function profileTitle(p: CreatorProfile): string {
  const kind = spoken(niches(p).slice(0, 2));
  return `${p.displayName} (@${p.username})${kind ? ` — ${kind} creator` : ''}${p.city ? ` in ${p.city}` : ''}`;
}

/** One or two sentences for the search result snippet and the link preview. */
export function profileDescription(p: CreatorProfile): string {
  const kind = spoken(niches(p)).toLowerCase();
  const parts = [
    `${p.displayName} is a ${kind ? `${kind} ` : ''}creator${p.city ? ` in ${p.city}` : ''}` +
      (p.reach ? ` with ${formatCompact(p.reach.followers)} ${PLATFORM_LABEL[p.reach.platform] ?? p.reach.platform} followers` : '') +
      '.',
  ];
  if (p.startingPriceCents != null) parts.push(`Packages from ${formatMoney(p.startingPriceCents, p.currency, { whole: true })}.`);
  if (p.ratingAvg != null && p.ratingCount > 0) parts.push(`Rated ${p.ratingAvg.toFixed(1)} from ${p.ratingCount} review${p.ratingCount === 1 ? '' : 's'}.`);
  parts.push('Book on Webinger Collab with payment held in escrow.');
  return parts.join(' ');
}

/** schema.org ProfilePage (https://developers.google.com/search/docs/appearance/structured-data/profile-page). */
export function profileJsonLd(p: CreatorProfile, url: string, image: string | null) {
  const place = placeLabel(p.city, p.country);
  return {
    '@context': 'https://schema.org',
    '@type': 'ProfilePage',
    url,
    mainEntity: {
      '@type': 'Person',
      name: p.displayName,
      alternateName: `@${p.username}`,
      identifier: p.username,
      ...(p.bio ? { description: p.bio } : {}),
      ...(image ? { image } : {}),
      ...(place ? { homeLocation: { '@type': 'Place', name: place } } : {}),
      ...(p.niches.length ? { knowsAbout: niches(p) } : {}),
      ...(p.languages.length ? { knowsLanguage: p.languages } : {}),
      interactionStatistic: p.socials.map((s) => ({
        '@type': 'InteractionCounter',
        interactionType: 'https://schema.org/FollowAction',
        userInteractionCount: s.followers,
        description: `${PLATFORM_LABEL[s.platform] ?? s.platform} followers`,
      })),
    },
  };
}
