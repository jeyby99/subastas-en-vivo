# ADR-0002: Serialize bids and closing on the auction row

- **Jira:** GPW-34 (epic E3 Architecture); design input from GPW-31/32/33 (diagrams, PR #15) and GPW-16 (STOMP study, PR #14)
- **Status:** Proposed. Waiting for team review.
- **Date:** 2026-11-25

## Context

Many buyers can bid on the same auction in the same second, and the scheduler can close it at that moment too. The browser countdown is only informational. Without one ordering rule, two bids for the same amount could both be accepted, or a bid could be accepted after closing.

## Decision

1. **One bid at a time per auction.** `POST /api/auctions/{id}/bids` opens a transaction and locks the auction row with `SELECT ... FOR UPDATE` (Spring Data `@Lock(PESSIMISTIC_WRITE)`). Inside the lock it re-checks:
   - the auction is `OPEN` and the **server time** is before `closes_at`;
   - the bidder is not the seller;
   - `amount >= current_price + minimum_raise` (the first bid may equal the starting price).
2. **The scheduler uses the same lock** to close due auctions and record `winner_bid_id`.
3. **Idempotent retries.** Each request carries an `Idempotency-Key` header. The database enforces `UNIQUE (auction_id, user_id, idempotency_key)`: a retry returns the original bid; two different bidders never collide on the same key.
4. **The winner must belong to the auction:** `FOREIGN KEY (id, winner_bid_id) REFERENCES bids (auction_id, id)`.
5. **Publish after commit.** Price, bid and status events go to the STOMP topics only after the transaction commits, and every event carries the auction `version`. Clients ignore events older than the version they show.
6. **Redis is optional and only a projection** of committed prices, rebuildable from PostgreSQL. It is not part of Sprint 2.

## Consequences

- Throughput per auction is limited by the lock, which is acceptable for a classroom-scale product. Different auctions do not block each other.
- The rule set is already exercised by the prototype: `apps/web/src/api/mock/engine.ts` implements the same checks and `engine.test.ts` covers them (too-low bid, seller bid, closed auction, retry, two bidders with the same key, same-amount race, closing).
