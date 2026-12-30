-- GPW-229: a retried publish with the same Idempotency-Key returns the first auction. One key of one
-- seller publishes at most one item; rows without a key (older clients) are not limited, because
-- PostgreSQL treats NULLs as different in a unique key.
ALTER TABLE items ADD COLUMN idempotency_key VARCHAR(100);
ALTER TABLE items ADD COLUMN request_fingerprint VARCHAR(64);
ALTER TABLE items ADD CONSTRAINT uq_items_seller_idempotency UNIQUE (seller_id, idempotency_key);
