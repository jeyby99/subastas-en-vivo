# ADR-0007: CQRS with a PostgreSQL read replica and a Valkey cache

- **Jira:** GPW-227 (spec: [`GPW-227-cqrs-read-database.md`](../../specs/GPW-227-cqrs-read-database.md)), GPW-148
- **Status:** Accepted by the Product Owner (Julián Guevara, 2026-12-24), after the review of Joel. The instructor still has to confirm that a read replica counts as the separate read database.
- **Date:** 2026-12-22

## Context

The instructor asked for CQRS for high demand: the database divided in two, one of them for reading, and a cache database. The API is hexagonal (ADR-0003): use cases depend on ports, and the persistence adapters use JPA on one PostgreSQL. Bids lock the auction row on that database (ADR-0002), and that rule cannot read data that may be behind. Most of the traffic of a live auction is reads (the catalogue, the room, the bid history), and each bid reaches every connected client as a STOMP event. The web updates the auction and its bids from that event; it reads them again only after a status change or a reconnection. High availability (ADR-0006) already brings Amazon RDS and a Valkey node per environment. The team has about two weeks and limited AWS credits.

## Options

| | A. PostgreSQL read replica | B. Read model fed by events | C. One database, CQRS only in the code |
|---|---|---|---|
| What reads | A copy of the same tables, kept by streaming replication | Separate tables (or another database) shaped for the screens, written by a listener of the domain events | The same database through separate ports |
| Meets "a separate read database" | Yes | Yes | No |
| New code | A second data source and a query adapter | Projections, their schema, a rebuild command, ordering and retries of events | Only the ports |
| Consistency | Usually under one second behind; same schema | Behind by the time of each projection; a lost event leaves it wrong until a rebuild | Immediate |
| AWS | One RDS read replica, about USD 14 a month (GPW-199) | A second database or the same one; plus the work to run the projections on two instances | Nothing |
| Local stack | A second PostgreSQL container with replication | A second database container and the projector | Nothing |

## Decision

Option A. Commands (register, sign in, publish, bid, close, charge, confirm) use the primary; queries (list, get, bid history) use the read replica through a new `AuctionQueries` port; a Valkey cache sits in front of the queries and is cleared by the domain events after commit. The rules of a bid keep reading the primary under the row lock. If the replica fails, queries fall back to the primary.

Option B is real CQRS with a different read model, but it adds the most code and a class of bugs (lost or reordered events) the team cannot test well in two weeks. A replica gives the same separation of load, is managed by AWS, and keeps one schema. Option C would not meet the request.

## Consequences

- The application layer has separate command and query services and ports; ArchUnit (GPW-228) checks that a command never uses the query port and the other way round.
- Queries can be behind the primary for a moment. Commands answer with the state they wrote, the web keeps the higher `version`, and bids never read the replica, so no rule depends on the replica. Reads that follow a write (the confirmation of a new auction, the payment status event, a query during the few seconds after a change) go to the primary, so the delay is not visible.
- The cache is cleared before the event is sent, and a short fresh mark keeps a change from being cached again from a replica that is still behind.
- With Valkey stopped, queries read the primary, because the fresh mark cannot be checked without it.
- The replica and Valkey are left out of the health check: if either stops, the API keeps answering from the primary and the load balancer keeps the instances.
- A second data source in the API, declared by hand with the primary as `@Primary`, a replica container in the local stack, and one more RDS instance per environment (GPW-199).
- New auctions clear the cache through the call that GPW-229 adds (`AuctionEvents.auctionPublished`).
- No claim about speed is made until k6 measures the API before and after (criterion 10 of the spec).
- If the read model must change shape later (for example, a document per auction for the catalogue), option B can be added behind the same `AuctionQueries` port without touching the commands.

## Evidence

- ADR-0002 (bid concurrency), ADR-0003 (hexagonal API), ADR-0006 (high availability).
- Code: `auction/application/AuctionService.java`, `auction/application/BiddingService.java`, `auction/application/port/out/AuctionRepository.java`, `auction/application/port/out/BidRepository.java`.
- Amazon Web Services. (n.d.). *Working with DB instance read replicas*. https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/USER_ReadRepl.html
- Fowler, M. (2011). *CQRS*. https://martinfowler.com/bliki/CQRS.html
