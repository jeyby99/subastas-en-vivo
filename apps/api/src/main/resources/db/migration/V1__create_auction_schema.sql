-- Live Auctions schema, version 1 (GPW-96).
-- Source: relational model GPW-33, OpenAPI contract GPW-94 and ADR-0002.
-- Payment tables (cards, attempts, withdrawals) come in a later migration (Sprint 3).

CREATE TABLE users (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    email         VARCHAR(254) NOT NULL UNIQUE CHECK (email = lower(email)),
    password_hash VARCHAR(100) NOT NULL,
    display_name  VARCHAR(60)  NOT NULL,
    city          VARCHAR(60)  NOT NULL,
    card_verified BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE user_roles (
    user_id UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role    VARCHAR(10) NOT NULL CHECK (role IN ('BUYER', 'SELLER', 'ADMIN')),
    PRIMARY KEY (user_id, role)
);

CREATE TABLE items (
    id             UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    seller_id      UUID          NOT NULL REFERENCES users (id),
    title          VARCHAR(120)  NOT NULL CHECK (char_length(title) >= 3),
    description    VARCHAR(2000) NOT NULL DEFAULT '',
    category       VARCHAR(10)   NOT NULL CHECK (category IN ('CAMERAS', 'MUSIC', 'BIKES', 'HOME')),
    image_url      VARCHAR(500),
    starting_price NUMERIC(12, 2) NOT NULL CHECK (starting_price >= 1),
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE auctions (
    id            UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    item_id       UUID           NOT NULL UNIQUE REFERENCES items (id),
    status        VARCHAR(10)    NOT NULL CHECK (status IN ('SCHEDULED', 'OPEN', 'CLOSED')),
    outcome       VARCHAR(20)    NOT NULL DEFAULT 'PENDING'
                                 CHECK (outcome IN ('PENDING', 'SOLD', 'CLOSED_WITHOUT_SALE')),
    current_price NUMERIC(12, 2) NOT NULL CHECK (current_price >= 1),
    minimum_raise NUMERIC(12, 2) NOT NULL CHECK (minimum_raise > 0),
    bid_count     INTEGER        NOT NULL DEFAULT 0 CHECK (bid_count >= 0),
    leader_id     UUID           REFERENCES users (id),
    winner_bid_id UUID,
    closes_at     TIMESTAMPTZ    NOT NULL,
    version       BIGINT         NOT NULL DEFAULT 1 CHECK (version >= 1),
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE TABLE bids (
    id              UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    auction_id      UUID           NOT NULL REFERENCES auctions (id),
    user_id         UUID           NOT NULL REFERENCES users (id),
    amount          NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    status          VARCHAR(10)    NOT NULL CHECK (status IN ('ACCEPTED', 'OUTBID', 'WON', 'LOST')),
    idempotency_key VARCHAR(100)   NOT NULL,
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    -- ADR-0002: a retry by the same bidder finds its original bid; two bidders never collide.
    CONSTRAINT uq_bids_idempotency UNIQUE (auction_id, user_id, idempotency_key),
    -- Target of the composite foreign key below.
    CONSTRAINT uq_bids_auction_id UNIQUE (auction_id, id)
);

-- ADR-0002: the winning bid must belong to the same auction.
ALTER TABLE auctions
    ADD CONSTRAINT fk_auctions_winner_bid
    FOREIGN KEY (id, winner_bid_id) REFERENCES bids (auction_id, id);

-- Listing and closing scheduler: open auctions ordered by closing time.
CREATE INDEX ix_auctions_status_closes_at ON auctions (status, closes_at);
-- Bid history of an auction, newest first.
CREATE INDEX ix_bids_auction_created_at ON bids (auction_id, created_at DESC);
-- Bid rate limit per user (10 per minute).
CREATE INDEX ix_bids_user_created_at ON bids (user_id, created_at);
-- Items of a seller.
CREATE INDEX ix_items_seller ON items (seller_id);