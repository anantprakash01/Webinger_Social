/**
 * /terms, /privacy and /refunds, rendered on the server (one module, three entries in src/routes.ts). The text is
 * static, so the HTML may be cached for a day. The loader only works out the site address for the canonical link.
 */
import type { ComponentType } from 'react';
import { useLocation, type HeadersFunction, type LoaderFunctionArgs, type MetaFunction } from 'react-router';
import { PrivacyPage, RefundsPage, TermsPage } from '@/features/legal/pages/LegalPages';
import { PRODUCT } from '@/lib/documentTitle';
import { pageMeta } from '@/lib/seoMeta';
import { siteOrigin } from '@/lib/ssr';

interface LegalPage {
  /** Same as the page's own heading. */
  title: string;
  description: string;
  Component: ComponentType;
}

const LEGAL_PAGES: Record<string, LegalPage> = {
  '/terms': {
    title: 'Terms of use',
    description: `The terms for brands and creators using ${PRODUCT}: accounts, orders, escrow payments, fees, deliveries, disputes and payouts.`,
    Component: TermsPage,
  },
  '/privacy': {
    title: 'Privacy notice',
    description: `What personal data ${PRODUCT} collects, why, how long it is kept, and how to see, download or delete it (India's DPDP Act 2023).`,
    Component: PrivacyPage,
  },
  '/refunds': {
    title: 'Refund & cancellation policy',
    description: `When brands are refunded on ${PRODUCT}: declined or expired orders, cancellations and disputes, and how long refunds take.`,
    Component: RefundsPage,
  },
};

const pageFor = (pathname: string) => LEGAL_PAGES[pathname.replace(/\/+$/, '')] ?? LEGAL_PAGES['/terms'];

export function loader({ request }: LoaderFunctionArgs) {
  return { origin: siteOrigin(request) };
}

/** Inside the app there is nothing to load. */
export function clientLoader() {
  return { origin: null as string | null };
}

export const headers: HeadersFunction = () => ({ 'Cache-Control': 'public, max-age=3600, s-maxage=86400, stale-while-revalidate=86400' });

export const meta: MetaFunction<typeof loader> = ({ data: d, location }) => {
  const page = pageFor(location.pathname);
  const title = `${page.title} · ${PRODUCT}`;
  if (!d?.origin) return [{ title }, { name: 'description', content: page.description }];
  return pageMeta({ title, description: page.description, url: `${d.origin}${location.pathname.replace(/\/+$/, '')}`, type: 'article' });
};

export default function LegalRoute() {
  const { Component } = pageFor(useLocation().pathname);
  return <Component />;
}
