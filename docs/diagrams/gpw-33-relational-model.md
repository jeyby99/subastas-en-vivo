# Auction relational model

This model follows the initial PostgreSQL migration. Payment persistence is a proposal.

```mermaid
erDiagram
  USERS ||--o{ ITEMS : owns
  ITEMS ||--o{ AUCTIONS : lists
  USERS ||--o{ BIDS : places
  AUCTIONS ||--o{ BIDS : receives
  BIDS o|--o| AUCTIONS : wins
  USERS {
    uuid id PK
    varchar email UK
    varchar password_hash
    varchar role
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
```

- `UNIQUE (auction_id, user_id, idempotency_key)` protects each bidder's retries without letting two bidders collide (ADR-0002) and `FOREIGN KEY (id, winner_bid_id) REFERENCES bids(auction_id, id)` ensures the winner belongs to the auction.
- Indexes support the closing scheduler by status and time, and bid history by auction and timestamp.
- Payment proposal: a future `payment_attempts` table references the winning bid and records provider, reference, amount, currency and status. A separate inbox uniquely identifies provider events.
- Redis is a proposal for a rebuildable projection. A document database for variable item attributes and a vector index for retrieval are optional proposals pending the instructor checklist. SQLite belongs to the separate CMS demo.
