-- Payments, version 3 (GPW-133): an attempt that the provider refused for good (an invalid request, a
-- wrong key, an idempotency conflict) keeps the reason and is no longer sent again. Clearing
-- send_error (after fixing the cause) makes the retry pick it up again.
ALTER TABLE payment_attempts ADD COLUMN send_error VARCHAR(255);

DROP INDEX ix_payment_attempts_unsent;
CREATE INDEX ix_payment_attempts_unsent ON payment_attempts (created_at)
    WHERE status = 'PENDING' AND provider_reference IS NULL AND send_error IS NULL;
