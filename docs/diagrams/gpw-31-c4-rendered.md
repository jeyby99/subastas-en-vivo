# Live Auctions C4 diagrams

> **Target design of Sprint 1.** What is built and runs today is in the [as-built architecture](../architecture/as-built.md).

Aligned with the business flows of GPW-29 (place a bid, close an auction, failed payment and second bidder) and with ADR-0001 and ADR-0002. The MVP has two marketplace roles, buyer and seller; every registered user can act as either. An administrator role is out of scope (GPW-29, scope note).

## System context

![diagram](./gpw-31-c4-rendered-1.svg)

## Containers

![diagram](./gpw-31-c4-rendered-2.svg)

Notes:

- Only the payment provider stores card data; the platform keeps the provider token and a verified flag.
- Redis is optional (ADR-0002) and is not part of the MVP containers.
- The CMS holds editorial content only. Auctions and bids live in PostgreSQL.
