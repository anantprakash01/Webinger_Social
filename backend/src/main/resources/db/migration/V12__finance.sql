-- Admin finance (v3.4): a failed payout that an admin sent again points at the new payout.
ALTER TABLE payouts ADD COLUMN retried_as VARCHAR(40);
