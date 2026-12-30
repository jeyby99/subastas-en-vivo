# Auction relational model

PostgreSQL model aligned with the business flows of GPW-29 and with ADR-0002. It covers the bid, closing and payment-recovery flows; card data stays at the payment provider.

> **Target model of Sprint 1.** The tables that run today are in [as-built, section 7](../architecture/as-built.md#7-data-model-as-built): `payment_cards` became `payment_customers` and `card_registrations`, and `withdrawals` is not built.

```mermaid
erDiagram
  USERS ||--o| PAYMENT_CARDS : verifies
  USERS ||--o{ ITEMS : sells
  ITEMS ||--o{ AUCTIONS : lists
  USERS ||--o{ BIDS : places
  AUCTIONS ||--o{ BIDS : receives
  BIDS o|--o| AUCTIONS : wins
  BIDS ||--o{ PAYMENT_ATTEMPTS : charged_through
  BIDS ||--o| WITHDRAWALS : withdrawn_by
  USERS {
    uuid id PK
    varchar email UK
    varchar password_hash
    varchar display_name
  }
  PAYMENT_CARDS {
    uuid id PK
    uuid user_id FK
    varchar provider_token
    boolean verified
    timestamptz verified_at
  }
  ITEMS {
    uuid id PK
    uuid seller_id FK
    varchar title
    numeric starting_price
  }
  AUCTIONS {
    uuid id PK
    uuid item_id FK
    uuid winner_bid_id FK
    varchar status
    varchar outcome
    numeric current_price
    numeric minimum_raise
    timestamptz closes_at
    bigint version
  }
  BIDS {
    uuid id PK
    uuid auction_id FK
    uuid user_id FK
    numeric amount
    varchar status
    varchar idempotency_key
    timestamptz created_at
  }
  PAYMENT_ATTEMPTS {
    uuid id PK
    uuid bid_id FK
    int attempt_number
    varchar status
    varchar provider_reference
    timestamptz recovery_deadline
    timestamptz created_at
  }
  WITHDRAWALS {
    uuid id PK
    uuid bid_id FK
    numeric penalty_amount
    timestamptz created_at
  }
```

- `UNIQUE (auction_id, user_id, idempotency_key)` protects each bidder's retries without letting two bidders collide (ADR-0002), and `FOREIGN KEY (id, winner_bid_id) REFERENCES bids(auction_id, id)` ensures the winner belongs to the auction.
- `auctions.status` is OPEN or CLOSED; `auctions.outcome` is PENDING, SOLD or CLOSED_WITHOUT_SALE (Flow 02, end state).
- `payment_cards` keeps only the provider token and the verified flag; raw card details never reach the platform. Bidding requires a verified card (Flow 01).
- `payment_attempts.recovery_deadline` holds the 24-hour recovery window after a declined charge; the second bidder is charged their own accepted bid (Flow 03).
- `withdrawals` records a voluntary withdrawal and its 10% penalty; a declined payment is not a withdrawal.
- The bid rate limit (10 per minute) can be enforced from `bids (user_id, created_at)`; an index supports it, together with the closing index on `auctions (status, closes_at)` and the history index on `bids (auction_id, created_at)`.
- Redis is optional and not part of the MVP. SQLite belongs only to the separate CMS demo.
