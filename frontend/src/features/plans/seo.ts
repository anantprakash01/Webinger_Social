/** What search engines show for /pricing, built from the live plans and fees (GET /fees). */
import { formatMoney } from '@/lib/money';
import type { PublicFees } from '@/types';

/** "Free to join. Brands pay a 10% service fee per order, 5% on Pro (₹4,999/month) or 2% on Premium (₹14,999/month). Creators join free and pay a 15% commission." */
export function pricingDescription(fees: PublicFees): string {
  const pct = (bps: number) => `${bps / 100}%`;
  const free = fees.plans.find((p) => p.plan === 'FREE') ?? fees.plans[0];
  const paid = fees.plans.filter((p) => p !== free);
  const paidText = paid.map((p) => `${pct(p.brandFeeBps)} on ${p.name} (${formatMoney(p.monthlyCents, 'INR', { whole: true })}/month)`).join(' or ');
  return (
    `Free to join. Brands pay a ${pct(free.brandFeeBps)} service fee per order` +
    (paidText ? `, ${paidText}` : '') +
    `. Creators join free and pay a ${pct(free.creatorFeeBps)} commission. Payment waits in escrow until the work is approved.`
  );
}
