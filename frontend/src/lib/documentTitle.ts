/**
 * Browser tab title per page (WCAG 2.4.2 "Page titled"): "Orders · Webinger Collab".
 * PageHeader sets it from its title; pages without a PageHeader call the hook themselves.
 */
import { useEffect } from 'react';

export const PRODUCT = 'Webinger Collab';
export const SITE_DESCRIPTION =
  'Find, book and pay Instagram, TikTok, YouTube and UGC creators. Payment is held in escrow until you approve the work.';
export const DEFAULT_TITLE = `${PRODUCT} — Creator Marketplace`;

export function useDocumentTitle(title: string | null | undefined) {
  useEffect(() => {
    if (!title) return undefined;
    const prev = document.title;
    document.title = `${title} · ${PRODUCT}`;
    return () => {
      document.title = prev;
    };
  }, [title]);
}
