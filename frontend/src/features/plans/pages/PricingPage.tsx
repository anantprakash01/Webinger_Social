/**
 * Public pricing (/pricing, FR-60, FR-61, FR-66): brand plans with their service fee, a worked example of what a
 * brand pays on an order, and what creators pay. Every rate comes from GET /fees, so the page always matches what
 * admins have set (FR-83). Rendered on the server for search engines (routes/pricing.tsx).
 */
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { LuCheck, LuCrown, LuShieldCheck } from 'react-icons/lu';
import { useAuth } from '@/app/AuthContext';
import { Badge, Card, ErrorState, PageSkeleton, cx } from '@/components/ui';
import { GST_BPS, TDS_194O_BPS } from '@/api/mock/tax';
import { INSTANT_FEE_BPS, INSTANT_FEE_MIN_CENTS, MIN_WITHDRAWAL_CENTS } from '@/features/payments/schemas';
import { useDocumentTitle } from '@/lib/documentTitle';
import { formatMoney } from '@/lib/money';
import type { BillingCycle } from '@/lib/plans';
import type { PlanOffer, PublicFees } from '@/types';
import { usePlanOffers } from '../hooks';

/** Basis points of an amount, rounded half-up to whole paise (the server's Money.applyBps). */
const applyBps = (cents: number, bps: number) => Math.floor((cents * bps + 5000) / 10000);
const pct = (bps: number) => `${bps / 100}%`;
const rupees = (cents: number) => formatMoney(cents, 'INR', { whole: true });

/** What a creator who is not GST-registered receives on the example order (the server's Money rules). */
export function creatorExample(creatorFeeBps: number) {
  const commissionCents = applyBps(EXAMPLE_PRICE_CENTS, creatorFeeBps);
  const gstCents = applyBps(commissionCents, GST_BPS);
  const tdsCents = applyBps(EXAMPLE_PRICE_CENTS, TDS_194O_BPS);
  return { commissionCents, gstCents, tdsCents, payoutCents: EXAMPLE_PRICE_CENTS - commissionCents - gstCents - tdsCents };
}

/** The order price used in the worked example. */
export const EXAMPLE_PRICE_CENTS = 10_000_00;

export function PricingPage() {
  useDocumentTitle('Pricing');
  const offers = usePlanOffers();
  if (offers.isPending) return <PageSkeleton />;
  if (offers.isError) {
    return (
      <div className="page">
        <ErrorState message={offers.error.message} onRetry={() => void offers.refetch()} />
      </div>
    );
  }
  return <Pricing fees={offers.data} />;
}

function Pricing({ fees }: { fees: PublicFees }) {
  const [cycle, setCycle] = useState<BillingCycle>('MONTHLY');
  const plans = fees.plans;
  const free = plans.find((p) => p.plan === 'FREE') ?? plans[0];
  const creator = creatorExample(free.creatorFeeBps);

  return (
    <div className="page pricing">
      <header className="pricing__head">
        <h1 className="page__title">Simple pricing. Pay when you approve.</h1>
        <p className="pricing__lead">
          Joining is free for brands and creators. Brands pay the creator&rsquo;s price plus a service fee on each order, and the payment waits in escrow until they approve the
          work. Brands that hire often can lower the fee with a plan.
        </p>
      </header>

      <section aria-labelledby="plans-h" className="pricing__section">
        <h2 id="plans-h" className="section__title">
          Plans for brands
        </h2>
        <div className="plan-cycle" role="radiogroup" aria-label="Billing">
          {(['MONTHLY', 'YEARLY'] as const).map((c) => (
            <button key={c} type="button" role="radio" aria-checked={cycle === c} className={cx('platform-tab', cycle === c && 'is-on')} onClick={() => setCycle(c)}>
              {c === 'MONTHLY' ? 'Monthly' : 'Yearly · 2 months free'}
            </button>
          ))}
        </div>
        <div className="plan-grid">
          {plans.map((p) => (
            <PlanCard key={p.plan} p={p} cycle={cycle} />
          ))}
        </div>
        <p className="small muted">
          Plan prices exclude 18% GST. Plans are billed in advance and renew automatically; cancel any time and keep the plan until the period ends. Upgrades start a new period
          the same day (no proration).
        </p>
      </section>

      <section aria-labelledby="example-h" className="pricing__section">
        <h2 id="example-h" className="section__title">
          What a brand pays on a {rupees(EXAMPLE_PRICE_CENTS)} order
        </h2>
        <Card>
          <table className="table table--rows">
            <thead>
              <tr>
                <th scope="col">Plan</th>
                <th scope="col">Creator&rsquo;s price</th>
                <th scope="col">Service fee</th>
                <th scope="col">GST on the fee (18%)</th>
                <th scope="col">You pay</th>
              </tr>
            </thead>
            <tbody>
              {plans.map((p) => {
                const fee = applyBps(EXAMPLE_PRICE_CENTS, p.brandFeeBps);
                const gst = applyBps(fee, p.gstBps);
                return (
                  <tr key={p.plan}>
                    <td data-label="Plan">{p.name}</td>
                    <td data-label="Creator’s price">{rupees(EXAMPLE_PRICE_CENTS)}</td>
                    <td data-label="Service fee">
                      {formatMoney(fee)} ({pct(p.brandFeeBps)})
                    </td>
                    <td data-label="GST on the fee">{formatMoney(gst)}</td>
                    <td data-label="You pay">
                      <strong>{formatMoney(EXAMPLE_PRICE_CENTS + fee + gst)}</strong>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
          <p className="small muted" style={{ marginBottom: 0 }}>
            Creators set their own prices. A GST-registered creator also adds GST on their price. Checkout shows every line before you pay, and the fee is fixed when you place
            the order.
          </p>
        </Card>
      </section>

      <section aria-labelledby="creators-h" className="pricing__section" id="creators">
        <h2 id="creators-h" className="section__title">
          For creators
        </h2>
        <Card>
          <ul className="pricing__list">
            <li>
              <LuCheck aria-hidden /> Free to join and list your packages. No subscription.
            </li>
            <li>
              <LuCheck aria-hidden />
              <span>
                A {pct(free.creatorFeeBps)} commission, plus 18% GST on it, comes out of your price when the brand approves the work, and 0.1% TDS is withheld (section 194-O).
                On a {rupees(EXAMPLE_PRICE_CENTS)} order you receive <strong>{formatMoney(creator.payoutCents)}</strong> ({formatMoney(creator.commissionCents)} commission,{' '}
                {formatMoney(creator.gstCents)} GST, {formatMoney(creator.tdsCents)} TDS). GST-registered creators also charge GST on their price, paid by the brand, and have
                0.5% TCS withheld.
              </span>
            </li>
            <li>
              <LuCheck aria-hidden /> Paid to your bank or UPI every Monday at no charge, or withdraw instantly for {pct(INSTANT_FEE_BPS)} (at least {rupees(INSTANT_FEE_MIN_CENTS)}).
              The minimum withdrawal is {rupees(MIN_WITHDRAWAL_CENTS)}.
            </li>
            <li>
              <LuShieldCheck aria-hidden /> The brand pays before you start: the money is held in escrow, so you are paid for approved work.
            </li>
          </ul>
          <Link to="/signup?role=creator" className="btn btn--secondary">
            Join as a creator
          </Link>
        </Card>
      </section>

      <section aria-labelledby="faq-h" className="pricing__section">
        <div className="faq">
          <h2 id="faq-h" className="faq__title">
            Pricing questions
          </h2>
          {FAQ.map(([q, a]) => (
            <details key={q} className="faq__item">
              <summary>{q}</summary>
              <p className="small">{a}</p>
            </details>
          ))}
        </div>
      </section>
    </div>
  );
}

const FAQ: Array<[string, string]> = [
  [
    'When am I charged for an order?',
    'Your payment is held when you order and charged only when the creator accepts, within 72 hours. If they decline or don’t answer, the hold is released and you pay nothing. The creator is paid when you approve the work, or automatically 72 hours after delivery if you don’t respond.',
  ],
  [
    'Do I need a plan?',
    'No. On the Free plan you pay nothing each month, only the service fee on the orders you place. Pro and Premium lower that fee and add more pre-booking chats, so they pay off if you hire often.',
  ],
  ['Does changing plan change my open orders?', 'No. The service fee is fixed on each order when you place it; a new plan applies to orders placed after it starts.'],
  ['Do I get invoices?', 'Yes. Every order and every plan charge comes with a GST invoice.'],
];

function PlanCard({ p, cycle }: { p: PlanOffer; cycle: BillingCycle }) {
  const { user } = useAuth();
  const price = cycle === 'YEARLY' ? p.yearlyCents : p.monthlyCents;
  return (
    <Card className={cx('plan-card', p.plan === 'PRO' && 'plan-card--featured')}>
      <div className="plan-card__head">
        <h3 className="plan-card__name">
          {p.plan !== 'FREE' && <LuCrown aria-hidden />} {p.name}
        </h3>
        {p.plan === 'PRO' && <Badge tone="info">Most popular</Badge>}
      </div>
      <p className="small muted">{p.tagline}</p>
      <div className="plan-card__price">
        {price === 0 ? (
          <strong>₹0</strong>
        ) : (
          <>
            <strong>{rupees(price)}</strong>
            <span className="small muted"> /{cycle === 'YEARLY' ? 'year' : 'month'} + GST</span>
          </>
        )}
      </div>
      <p className="plan-card__fee">
        <strong>{pct(p.brandFeeBps)}</strong> service fee on orders
      </p>
      <ul className="plan-card__features">
        {p.features.map((f) => (
          <li key={f}>
            <LuCheck aria-hidden /> {f}
          </li>
        ))}
      </ul>
      {user?.role === 'BRAND' ? (
        <Link to="/brand/plan" className={cx('btn btn--block', p.plan === 'PRO' ? 'btn--primary' : 'btn--secondary')}>
          Choose in Plan &amp; billing
        </Link>
      ) : !user ? (
        <Link to="/signup?role=brand" className={cx('btn btn--block', p.plan === 'PRO' ? 'btn--primary' : 'btn--secondary')}>
          {p.plan === 'FREE' ? 'Create a free brand account' : `Start free, then choose ${p.name}`}
        </Link>
      ) : null}
    </Card>
  );
}
