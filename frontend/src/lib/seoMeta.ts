/**
 * The tags every server-rendered public page gives search engines and link previews: title, description,
 * canonical link, Open Graph and Twitter card. Pages add their own extras (an image, schema.org data).
 */
import type { MetaDescriptor } from 'react-router';
import { PRODUCT } from './documentTitle';

export interface PageSeo {
  /** Full title, including the product name. */
  title: string;
  description: string;
  /** Absolute canonical address. */
  url: string;
  /** Open Graph type: "website" for most pages, "profile" for creators. */
  type?: 'website' | 'profile' | 'article';
  /** Absolute preview image (raster images show best; many previews ignore SVG). */
  image?: string | null;
  imageAlt?: string;
  jsonLd?: object;
}

export function pageMeta(seo: PageSeo): MetaDescriptor[] {
  const tags: MetaDescriptor[] = [
    { title: seo.title },
    { name: 'description', content: seo.description },
    { tagName: 'link', rel: 'canonical', href: seo.url },
    { property: 'og:type', content: seo.type ?? 'website' },
    { property: 'og:site_name', content: PRODUCT },
    { property: 'og:title', content: seo.title },
    { property: 'og:description', content: seo.description },
    { property: 'og:url', content: seo.url },
    { name: 'twitter:card', content: 'summary' },
    { name: 'twitter:title', content: seo.title },
    { name: 'twitter:description', content: seo.description },
  ];
  if (seo.image) {
    tags.push({ property: 'og:image', content: seo.image }, { property: 'og:image:alt', content: seo.imageAlt ?? seo.title }, { name: 'twitter:image', content: seo.image });
  }
  if (seo.jsonLd) tags.push({ 'script:ld+json': seo.jsonLd });
  return tags;
}
