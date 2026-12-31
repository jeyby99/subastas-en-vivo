# GPW-227 — CQRS for high demand: write database, read database and a cache in front of the reads

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven (Tech Lead + Backend, architect) |
| Reviewer | Joel (Scrum Master + DevOps) |
| With | Julián (the cache, GPW-148) |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 (the instructor still has to confirm that the read replica is enough) |
| Jira | GPW-227; GPW-148 (US-39) |
| Requirements | Instructor's feedback of 2026-12-22 (CQRS, database divided in two, one for reading, and a cache database); requirement 11 |
| Decision record | [ADR-0007](../architecture/adr/0007-cqrs-read-side.md); infrastructure and cost in [GPW-199](GPW-199-high-availability.md), point 9 |

## Context

Every request of the API reads and writes the same PostgreSQL database through the same ports. During a live auction most requests are reads (the catalogue, the room, the bid history), and each bid reaches every connected client as a STOMP event. The web updates the auction and its bids from that event; it reads them again only after a status change or a reconnection. The instructor asked for CQRS: commands on a write database, queries on a separate read database, and a cache in front of the reads. ADR-0007 compares the options; this spec builds the chosen one: a **PostgreSQL read replica** for the queries, the existing database as the primary for the commands, and Valkey as the cache.

## Domain model (DDD)

- **Bounded contexts:** Catalog and Bidding. Payments and Accounts stay on the primary: they write, and their reads (`GET /api/auth/me`, the payment status) must see the state they just wrote.
- **Commands** (change state, primary only): register, sign in, publish an auction, place a bid, close an auction, charge the winner, confirm a payment.
- **Queries** (no change, replica and cache): list auctions, get one auction, bid history.
- **Invariants this task must protect:** the rules of a bid always read the primary under the row lock (ADR-0002), never the replica or the cache; a command answers with the state it wrote; a client never replaces what it shows with an older `version`; with the replica stopped, the commands keep working.
- **Domain events:** `BidAccepted`, `AuctionClosed` and the payment status change go out after commit (STOMP). There is no event for a new auction today: GPW-229 adds `AuctionEvents.auctionPublished`, called after the commit of a first publish, without a STOMP message. All four clear the cache, so this task depends on GPW-229 for new auctions.
- **New terms:** *command side*, *query side*, *read replica*, *replication lag*, *read source* (where a query was answered: cache, replica or primary).

## Decisions

1. **Ports per side (ADR-0003 stays).** The application layer gets separate input ports and services for commands and queries, and separate output ports: `AuctionRepository` and `BidRepository` keep only what the commands need; a new `AuctionQueries` port (search, find by id, bid history) is the only thing the query services use. The domain does not change.
2. **Two data sources, declared by hand.** Spring Boot creates its own `DataSource` and `JdbcTemplate` only when the application defines none, so both sides are declared in `ReadDataSourceConfiguration`: the primary `DataSource` and its `JdbcTemplate` marked `@Primary` (JPA and `JdbcPaymentStore` keep using them), and a read-only `DataSource` with its own `JdbcTemplate` (`app.read-datasource.url`) for the adapter of `AuctionQueries` only. A test checks that a payment is written to the primary. Without that property, the query adapter uses the primary, so a local run with one database still works. The read pool does not fail at start (`initializationFailTimeout = -1`), so the API starts while the replica is down.
3. **Fallback.** If the replica does not answer within 2 seconds, the query adapter answers from the primary and tries the replica again after 30 seconds, with a warning in the log. Commands never touch the replica. **Not found on the replica:** before answering `404`, the adapter asks the primary, because an auction published a moment ago may not have reached the replica. Without this, the confirmation page after publishing (`/vender/publicada/{id}`, which reads with `retry: false`) would stay on "Cargando…".
4. **Reads that follow a write stay on the primary.** `AuctionStatusNotifier` reads the auction right after the payment commits, to send the status event; it uses a primary-only read of the command side, not the query service, so the event never carries an old `paymentStatus` or `version`. The same rule applies to any read inside a command.
5. **Cache (GPW-148, Julián).** Spring Cache with Valkey in front of `AuctionQueries`: the list per filter, the auction per id and the bid history per auction, with a time to live of 30 seconds. After a commit, the listener clears the entries of that auction and the lists **before** it sends the STOMP event, because a status event makes the bid history read again. If Valkey does not answer, the query goes to the primary: without Valkey the fresh mark of decision 6 cannot be checked, and the replica may still be behind.
6. **A fresh mark after each change.** Clearing the cache is not enough: a `GET` that reaches the replica before the change would read the old price and save it again for 30 seconds. So the listener also writes a short mark in Valkey (5 seconds) for that auction and for the lists. While the mark exists, those queries read the primary and are not cached. This also covers the bid history, which has no `version`: the web adds the new bid from the event, and any history read while the mark exists (a reconnection, a room opened right after the bid) comes from the primary.
7. **Replication lag.** RDS replicas usually lag less than a second, but the API cannot promise it. So: commands answer with the state they wrote (as today); the web keeps the auction with the higher `version` when a query brings an older one (the rule `apps/web/src/lib/queries.ts` already applies to STOMP events, GPW-135); and the rules of a bid read the primary under the lock. A buyer therefore sees their own bid at once, from the command's answer, and any history read in the next 5 seconds comes from the primary (decision 6).
8. **Read source.** Every query answer carries the header `X-Read-Source: cache | replica | primary`, and the API counts them in a log line per minute. That is what the demo and acceptance criterion 1 show.
9. **Local stack.** `compose.yaml` adds `db-replica`: PostgreSQL 17 started from a base backup of `db` with streaming replication. The API of the local stack reads from it. Everyone can stop it to show criterion 3.
10. **Health check.** Spring Boot adds every data source and every Redis connection to `/actuator/health`, so a stopped replica or Valkey would turn it `DOWN` and take the instances out of the load balancer. The replica and Valkey are left out of it (`management.health.redis.enabled=false`, and the read data source is not registered as a health contributor); `/health/api` of GPW-199 uses only the primary. Their state is in the log and in `X-Read-Source`.
11. **AWS.** One RDS read replica `db.t4g.micro` per environment, from the primary of GPW-199, turned on in QA when this code is in QA and in PROD on 02/01. Cost and dates are in GPW-199, point 10. Until the replica exists, the environment runs without `app.read-datasource.url`, on the primary.

## What changed while building it

The decisions above are the ones that were approved. Joel and Steven accepted these differences in the reviews:

- **Decision 2:** the read side has no second `DataSource` bean. It has a pool of its own inside the adapter, so Spring Boot keeps configuring the primary as before, and the replica is not in `/actuator/health` ([#299](https://github.com/jeyby99/subastas-en-vivo/pull/299)).
- **Decision 5:** the cache uses `StringRedisTemplate` with two short scripts, not Spring Cache. Its annotations cannot do "save only if nothing changed" in one step ([#307](https://github.com/jeyby99/subastas-en-vivo/pull/307)).
- **Decision 6:** during the 5 seconds after a change the queries read the primary, but that answer is saved, because the primary is never behind. In a busy auction the cache would be off all the time otherwise. A search with text is never saved.
- **The local stack** is in `compose.yaml`, and the k6 script in `apps/web/load/k6-api-reads.js`, next to the others.

## Acceptance criteria

1. **Given** a `GET` of the catalogue, an auction or its bids, **then** the answer has `X-Read-Source`, and the same request within 30 seconds (and after the fresh mark) says `cache`.
2. **Given** a `POST` that publishes or bids, **then** it used the primary, its answer shows the new state, and a `GET` from the replica shows the change within 2 seconds.
3. **Given** the replica stopped, **then** bids, publishing and closing still work, and queries answer with `X-Read-Source: primary`.
4. **Given** a bid accepted while the replica is behind, **when** the catalogue, the auction or its bids are read again, **then** no answer shows the old price or misses the new bid, and the cache does not keep an old value.
5. **Given** an auction just published and not yet on the replica, **then** its confirmation page loads it (the query asks the primary before `404`).
6. **Given** a payment confirmed, **then** the status event carries the new `paymentStatus` and `version`.
7. **Given** the replica or Valkey stopped, **then** the API starts and `/actuator/health` answers `UP`.
8. **Given** a query that returns an older `version` than the one the web shows, **then** the web keeps the newer one.
9. **Given** the code, **then** no command service uses `AuctionQueries` and no query service uses `AuctionRepository` or `BidRepository` (checked by the ArchUnit rules of GPW-228).
10. **Given** k6 with 20 virtual users on the API (catalogue, one auction and its bids), **then** the report compares p95 and requests per second before and after, on the same machine.

## Contract

| Interface | Change |
|---|---|
| `docs/api/openapi.yaml` | Header `X-Read-Source` on the three queries; a "CQRS" paragraph in the description |
| `apps/web` | The rule of decision 7 for query answers, with a test |
| Configuration | `app.read-datasource.url`, with the user and password of the primary; the Valkey address of GPW-199; `management.health.redis.enabled=false` |

## Plan

- `auction/application/port/out/AuctionQueries.java`; `AuctionService` splits into `AuctionCommandService` (publish) and `AuctionQueryService` (list, get, history); `BiddingService` loses the history.
- `auction/adapter/out/persistence/AuctionQueryAdapter.java` on the read data source, with the fallback and the primary lookup before `404`; `ReadDataSourceConfiguration` in `shared`, with both data sources and both `JdbcTemplate` declared by hand.
- Cache configuration, eviction before the event and the fresh mark in `auction/adapter/out/cache` (with Julián, GPW-148).
- New `apps/web/load/k6-api-reads.js` that calls the three queries; the request limit of GPW-226 is off during the run.
- `compose.yaml` and `infra/compose.local.yml`: the replica; `infra/beanstalk/docker-compose.yml`: the new properties, empty by default.
- Pull requests of at most 400 lines each: ports and services; query adapter and replica; cache; web rule and k6.
- Risk: a second data source makes Spring Boot stop configuring the defaults. Both sides are declared by hand, the primary is `@Primary`, and a test proves that JPA and the payments write to the primary.

## Tasks

- [x] Split the ports and services; tests keep passing
- [x] Query adapter, both data sources, fallback, primary lookup before `404`, `X-Read-Source` and the health check
- [x] Replica in the Compose stacks and an integration test with two databases
- [x] Cache, eviction and the fresh mark (GPW-148, #307 and #308)
- [x] Web rule for older versions
- [x] New k6 script of the API, with and without the replica
- [x] Script that creates the replica in AWS and turns it on
- [ ] Replica turned on in QA, after the move to two instances (GPW-200)

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 4 | Integration test with Valkey (Testcontainers): second `GET` from the cache; after a bid with the replica paused, no old price or missing bid is read or cached | Integration |
| 2, 5 | Integration test with a primary and a replica (Testcontainers), including an auction read before it reaches the replica | Integration |
| 3, 7 | Test with the replica and Valkey stopped: commands work, the API starts, health is `UP`; manual check with `docker compose stop db-replica` | Integration, manual |
| 6 | Test of `AuctionStatusNotifier` with the replica behind | Integration |
| 8 | Unit test of the web query cache | Unit |
| 9 | ArchUnit rule (GPW-228) | Unit |
| 10 | `apps/web/load/k6-api-reads.js` with and without the replica, on the same computer, with the request limit off | Load |

## Out of scope

- A read model in another shape (documents, events), and event sourcing: ADR-0007 explains why not now.
- Payments and accounts on the read side.
- The document database of requirement 11 (GPW-149).

## Open questions for the Product Owner

1. Does a PostgreSQL read replica count as "a separate read database" for the instructor, or does he expect another kind of database? ADR-0007 records the reason for the replica.
2. Is the 30-second cache with eviction on events acceptable for the catalogue?
