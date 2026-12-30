-- GPW-80: the bids that broke a rule, for an audit. An accepted bid is in "bids"; a rejected one was nowhere,
-- because its transaction is undone. No endpoint reads this table. It has no e-mail, IP address or card data.
CREATE TABLE rejected_bids (
    id         UUID           PRIMARY KEY,
    auction_id UUID           NOT NULL REFERENCES auctions (id),
    user_id    UUID           NOT NULL REFERENCES users (id),
    amount     NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    reason     VARCHAR(30)    NOT NULL
               CHECK (reason IN ('AUCTION_CLOSED', 'SELLER_CANNOT_BID', 'BID_TOO_LOW', 'PAYMENT_PENDING')),
    created_at TIMESTAMPTZ    NOT NULL
);

CREATE INDEX ix_rejected_bids_auction ON rejected_bids (auction_id, created_at);
