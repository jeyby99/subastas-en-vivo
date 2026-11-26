# Auction relational model

This model follows the initial PostgreSQL migration. Payment persistence is a proposal.

![diagram](./gpw-33-relational-model-rendered-1.svg)

- `UNIQUE (auction_id, user_id, idempotency_key)` protects each bidder's retries without letting two bidders collide (ADR-0002) and `FOREIGN KEY (id, winner_bid_id) REFERENCES bids(auction_id, id)` ensures the winner belongs to the auction.
- Indexes support the closing scheduler by status and time, and bid history by auction and timestamp.
- Payment proposal: a future `payment_attempts` table references the winning bid and records provider, reference, amount, currency and status. A separate inbox uniquely identifies provider events.
- Redis is a proposal for a rebuildable projection. A document database for variable item attributes and a vector index for retrieval are optional proposals pending the instructor checklist. SQLite belongs to the separate CMS demo.
