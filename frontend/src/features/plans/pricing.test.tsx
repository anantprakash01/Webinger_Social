/** Public pricing page (/pricing): live plans and fees, the worked example, and what each visitor is offered. */
import { beforeEach, describe, expect, it } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { api } from '@/api/client';
import { DEMO_PASSWORD } from '@/api/mock/demo';
import { App } from '@/app/App';
import { pricingDescription } from './seo';

function renderAt(path: string) {
  window.history.pushState({}, '', path);
  return render(<App />);
}
const card = (name: string) => screen.getByRole('heading', { level: 3, name }).closest('.plan-card') as HTMLElement;

beforeEach(async () => {
  await api.dev.reset();
  await api.auth.logout().catch(() => {});
});

describe('pricing page', () => {
  it('shows every plan with its live service fee and price, monthly or yearly', async () => {
    renderAt('/pricing');
    expect(await screen.findByRole('heading', { level: 1, name: 'Simple pricing. Pay when you approve.' })).toBeInTheDocument();
    expect(within(card('Free')).getByText('10%')).toBeInTheDocument();
    expect(within(card('Free')).getByText('₹0')).toBeInTheDocument();
    expect(within(card('Pro')).getByText('5%')).toBeInTheDocument();
    expect(within(card('Pro')).getByText('₹4,999')).toBeInTheDocument();
    expect(within(card('Premium')).getByText('2%')).toBeInTheDocument();

    await userEvent.setup().click(screen.getByRole('radio', { name: 'Yearly · 2 months free' }));
    expect(within(card('Pro')).getByText('₹49,990')).toBeInTheDocument();
    expect(within(card('Pro')).getByText(/\/year/)).toBeInTheDocument();
  });

  it('follows the fees an admin sets (FR-83)', async () => {
    await api.auth.login('admin@demo.test', DEMO_PASSWORD);
    const settings = await api.admin.fees();
    await api.admin.updateFees({ plan: 'PRO', brandFeeBps: 400, creatorFeeBps: settings.current.creatorFeeBps });
    await api.auth.logout();
    renderAt('/pricing');
    expect(await within(await screen.findByRole('heading', { level: 3, name: 'Pro' }).then((h) => h.closest('.plan-card') as HTMLElement)).findByText('4%')).toBeInTheDocument();
  });

  it('works out what a brand pays on a ₹10,000 order under each plan', async () => {
    renderAt('/pricing');
    const table = await screen.findByRole('table');
    const row = (plan: string) => within(table).getByRole('cell', { name: plan }).closest('tr') as HTMLElement;
    // Price + fee + 18% GST on the fee.
    expect(within(row('Free')).getByText('₹1,000.00 (10%)')).toBeInTheDocument();
    expect(within(row('Free')).getByText('₹180.00')).toBeInTheDocument();
    expect(within(row('Free')).getByText('₹11,180.00')).toBeInTheDocument();
    expect(within(row('Pro')).getByText('₹10,590.00')).toBeInTheDocument();
    expect(within(row('Premium')).getByText('₹10,236.00')).toBeInTheDocument();
  });

  it('tells creators the commission and payout rules', async () => {
    renderAt('/pricing');
    // The footer has a "For creators" heading too; this is the pricing section (linked as /pricing#creators).
    await screen.findByRole('table');
    const section = document.getElementById('creators') as HTMLElement;
    // Same as the server: ₹10,000 − ₹1,500 commission − ₹270 GST on it − ₹10 TDS (the E2E journey releases ₹8,220 too).
    expect(within(section).getByText(/A 15% commission, plus 18% GST on it/)).toHaveTextContent(
      'On a ₹10,000 order you receive ₹8,220.00 (₹1,500.00 commission, ₹270.00 GST, ₹10.00 TDS).',
    );
    expect(within(section).getByText(/withdraw instantly for 1% \(at least ₹10\)/)).toHaveTextContent('The minimum withdrawal is ₹500.');
  });

  it('sends guests to sign up and brands to Plan & billing', async () => {
    const { unmount } = renderAt('/pricing');
    expect(within(await screen.findByRole('heading', { level: 3, name: 'Pro' }).then((h) => h.closest('.plan-card') as HTMLElement)).getByRole('link', { name: 'Start free, then choose Pro' })).toHaveAttribute(
      'href',
      '/signup?role=brand',
    );
    unmount();

    await api.auth.login('brand@demo.test', DEMO_PASSWORD);
    renderAt('/pricing');
    const links = await screen.findAllByRole('link', { name: 'Choose in Plan & billing' });
    expect(links).toHaveLength(3);
    expect(links[0]).toHaveAttribute('href', '/brand/plan');
  });
});

describe('pricing description for search engines', () => {
  it('is built from the live plans and fees', async () => {
    const fees = await api.fees.current();
    expect(pricingDescription(fees)).toBe(
      'Free to join. Brands pay a 10% service fee per order, 5% on Pro (₹4,999/month) or 2% on Premium (₹14,999/month). Creators join free and pay a 15% commission. Payment waits in escrow until the work is approved.',
    );
  });
});
