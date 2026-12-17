-- Payments, version 2 (GPW-133): the charges of the winning bids and the provider events already
-- applied, as in the relational model of GPW-33.

-- One charge of a winning bid at the payment provider. attempt_number is 1 in GPW-133; Flow 03 adds
-- the next attempts and uses recovery_deadline.
CREATE TABLE payment_attempts (
    id                 UUID           PRIMARY KEY,
    bid_id             UUID           NOT NULL REFERENCES bids (id),
    attempt_number     INTEGER        NOT NULL CHECK (attempt_number >= 1),
    status             VARCHAR(10)    NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    -- Copied from the winning bid by the server; the client never sends an amount.
    amount             NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    currency           VARCHAR(3)     NOT NULL,
    -- The provider's id (Stripe PaymentIntent), saved after the provider answers.
    provider_reference VARCHAR(255)   UNIQUE,
    recovery_deadline  TIMESTAMPTZ,
    created_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
    -- A winning bid has one first attempt, whatever the number of closing runs.
    CONSTRAINT uq_payment_attempts_bid_attempt UNIQUE (bid_id, attempt_number)
);

-- The retry of the scheduler looks only for attempts that never reached the provider.
CREATE INDEX ix_payment_attempts_unsent ON payment_attempts (created_at)
    WHERE status = 'PENDING' AND provider_reference IS NULL;

-- Each provider event is applied at most once, whatever the number of deliveries.
CREATE TABLE provider_events (
    event_id    VARCHAR(255) PRIMARY KEY,
    type        VARCHAR(100) NOT NULL,
    received_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
