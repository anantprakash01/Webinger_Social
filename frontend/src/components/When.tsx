/**
 * A past moment shown by the app's date rule (formatWhen: "5 min ago", "Nov 3"), safe on server-rendered pages.
 * "5 min ago" depends on the clock and a date on the time zone, so the server and the browser could disagree
 * and break hydration. Until hydration is done both show the full date in UTC; the relative form follows at once.
 */
import { formatWhen } from '@/lib/dates';
import { useHydrated } from '@/lib/hydration';

const stableDate = (iso: string) => new Date(iso).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric', timeZone: 'UTC' });

export function When({ iso }: { iso: string }) {
  const hydrated = useHydrated();
  return <time dateTime={iso}>{hydrated ? formatWhen(iso) : stableDate(iso)}</time>;
}
