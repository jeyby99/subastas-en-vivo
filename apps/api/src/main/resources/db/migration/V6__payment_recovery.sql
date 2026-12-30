-- GPW-85: a declined winner has 24 hours to pay with another card. V2 created the column of the deadline.

-- The charges declined before this version have no deadline, so their auctions would stay PENDING for ever.
-- They get the 24 hours from now, and their winners cannot bid until they pay or that time ends.
UPDATE payment_attempts p
SET recovery_deadline = now() + interval '24 hours'
FROM bids b
JOIN auctions a ON a.id = b.auction_id AND a.winner_bid_id = b.id
WHERE p.bid_id = b.id AND p.status = 'FAILED' AND p.recovery_deadline IS NULL AND a.outcome = 'PENDING';

-- For the job that looks for the windows that ended.
CREATE INDEX ix_payment_attempts_recovery ON payment_attempts (recovery_deadline)
    WHERE status = 'FAILED' AND recovery_deadline IS NOT NULL;
