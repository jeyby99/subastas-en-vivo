-- Payment cards (GPW-237): the provider's ids of each user, their card registrations and the card of a
-- charge. No card number, expiry date or security code: those never reach this database.

-- The provider's customer of a user (Stripe Customer), created with their first registration.
CREATE TABLE payment_customers (
    user_id            UUID         PRIMARY KEY REFERENCES users (id),
    customer_reference VARCHAR(255) NOT NULL UNIQUE,
    created_at         TIMESTAMPTZ  NOT NULL
);

-- One try to save a card (Stripe SetupIntent). It has its card (pm_...) only after the signed event.
CREATE TABLE card_registrations (
    id                       UUID         PRIMARY KEY,
    user_id                  UUID         NOT NULL REFERENCES payment_customers (user_id),
    setup_reference          VARCHAR(255) NOT NULL UNIQUE,
    payment_method_reference VARCHAR(255),
    -- When the user asked for it, not when the event arrived.
    created_at               TIMESTAMPTZ  NOT NULL,
    verified_at              TIMESTAMPTZ,
    CONSTRAINT ck_card_registrations_verified
        CHECK ((payment_method_reference IS NULL) = (verified_at IS NULL))
);

-- The card in use of a user: their verified registration that started last.
CREATE INDEX ix_card_registrations_in_use ON card_registrations (user_id, created_at DESC)
    WHERE verified_at IS NOT NULL;

-- The card of each charge, so a retry never changes it. Empty: paid with the shared test card.
ALTER TABLE payment_attempts
    ADD COLUMN customer_reference       VARCHAR(255),
    ADD COLUMN payment_method_reference VARCHAR(255),
    ADD CONSTRAINT ck_payment_attempts_card
        CHECK ((customer_reference IS NULL) = (payment_method_reference IS NULL));
