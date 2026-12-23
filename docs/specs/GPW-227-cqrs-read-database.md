# GPW-227 — CQRS for high demand: write database, read database and a cache in front of the reads

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven (Tech Lead + Backend, architect) |
| Reviewer | Joel (Scrum Master + DevOps) |
| With | Julián (the cache, GPW-148) |
| Approved by (Product Owner) and date | |
| Jira | GPW-227; GPW-148 (US-39) |
| Requirements | Instructor's feedback of 2026-12-22 (CQRS, database divided in two, one for reading, and a cache database); requirement 11 |
| Decision record | [ADR-0007](../architecture/adr/0007-cqrs-read-side.md); infrastructure and cost in [GPW-199](GPW-199-high-availability.md), point 9 |

## Context

Every request of the API reads and writes the same PostgreSQL database through the same ports. During a live auction most requests are reads (the catalogue, the room, the bid history), and each bid makes every connected client read again. The instructor asked for CQRS: commands on a write database, queries on a separate read database, and a cache in front of the reads. ADR-0007 compares the options; this spec builds the chosen one: a **PostgreSQL read replica** for the queries, the existing database as the primary for the commands, and Valkey as the cache.

## Domain model (DDD)

- **Bounded contexts:** Catalog and Bidding. Payments and Accounts only write, so they stay on the primary.
- **Commands** (change state, primary only): register, sign in, publish an auction, place a bid, close an auction, charge the winner, confirm a payment.
- **Queries** (no change, replica and cache): list auctions, get one auction, bid history.
- **Invariants this task must protect:** the rules of a bid always read the primary under the row lock (ADR-0002), never the replica or the cache; a command answers with the state it wrote; a client never replaces what it shows with an older `version`; with the replica stopped, the commands keep working.
- **Domain events:** `AuctionPublished`, `BidAccepted`, `AuctionClosed` and the payment status change already go out after commit (STOMP). The same events clear the cache.
- **New terms:** *command side*, *query side*, *read replica*, *replication lag*, *read source* (where a query was answered: cache, replica or primary).

## Decisions

1. **Ports per side (ADR-0003 stays).** The application layer gets separate input ports and services for commands and queries, and separate output ports: `AuctionRepository` and `BidRepository` keep only what the commands need; a new `AuctionQueries` port (search, find by id, bid history) is the only thing the query services use. The domain does not change.
2. **Two data sources.** The primary data source is the one of today. A second, read-only data source (`app.read-datasource.url`) feeds the adapter of `AuctionQueries`. Without that property, the adapter uses the primary, so a local run with one database still works.
3. **Fallback.** If the replica does not answer within 2 seconds, the query adapter answers from the primary and tries the replica again after 30 seconds, with a warning in the log. Commands never touch the replica.
4. **Cache (GPW-148, Julián).** Spring Cache with Valkey in front of `AuctionQueries`: the list per filter and the auction per id, with a time to live of 30 seconds. The listener that publishes the STOMP events after commit also clears the entries of that auction and the lists. If Valkey does not answer, the query goes to the replica.
5. **Replication lag.** RDS replicas usually lag less than a second, but the API cannot promise it. So: commands answer with the state they wrote (as today); the web keeps the auction with the higher `version` when a query brings an older one (the rule `apps/web/src/lib/queries.ts` already applies to STOMP events, GPW-135); and the rules of a bid read the primary under the lock. A buyer therefore sees their own bid at once, from the command's answer.
6. **Read source.** Every query answer carries the header `X-Read-Source: cache | replica | primary`, and the API counts them in a log line per minute. That is what the demo and acceptance criterion 1 show.
7. **Local stack.** `infra/compose.yaml` adds `db-replica`: PostgreSQL 17 started from a base backup of `db` with streaming replication. The API of the local stack reads from it. Everyone can stop it to show criterion 3.
8. **AWS.** One RDS read replica `db.t4g.micro` per environment, from the primary of GPW-199, turned on in QA when this code is in QA and in PROD on 02/01. Cost and dates are in GPW-199, point 10. Until the replica exists, the environment runs without `app.read-datasource.url`, on the primary.

## Acceptance criteria

1. **Given** a `GET` of the catalogue, an auction or its bids, **then** the answer has `X-Read-Source`, and the same request within 30 seconds says `cache`.
2. **Given** a `POST` that publishes or bids, **then** it used the primary, its answer shows the new state, and a `GET` from the replica shows the change within 2 seconds.
3. **Given** the replica stopped, **then** bids, publishing and closing still work, and queries answer with `X-Read-Source: primary`.
4. **Given** a bid accepted, **when** the catalogue is read again, **then** the cache does not return the old price.
5. **Given** a query that returns an older `version` than the one the web shows, **then** the web keeps the newer one.
6. **Given** the code, **then** no command service uses `AuctionQueries` and no query service uses `AuctionRepository` or `BidRepository` (checked by the ArchUnit rules of GPW-228).
7. **Given** k6 with 20 virtual users on the catalogue and the room, **then** the report compares p95 and requests per second before and after, on the same machine.

## Contract

| Interface | Change |
|---|---|
| `docs/api/openapi.yaml` | Header `X-Read-Source` on the three queries; a "CQRS" paragraph in the description |
| `apps/web` | The rule of decision 5 for query answers, with a test |
| Configuration | `app.read-datasource.url`, `.username`, `.password`; the Valkey address of GPW-199 |

## Plan

- `auction/application/port/out/AuctionQueries.java`; `AuctionService` splits into `AuctionCommandService` (publish) and `AuctionQueryService` (list, get, history); `BiddingService` loses the history.
- `auction/adapter/out/persistence/AuctionQueryAdapter.java` on the read data source, with the fallback; `ReadDataSourceConfiguration` in `shared`.
- Cache configuration and eviction in `auction/adapter/out/cache` (with Julián, GPW-148).
- `infra/compose.yaml` and `infra/compose.local.yml`: the replica; `infra/beanstalk/docker-compose.yml`: the new properties, empty by default.
- Pull requests of at most 400 lines each: ports and services; query adapter and replica; cache; web rule and k6.
- Risk: a second data source makes Spring Boot stop configuring JPA on its own. The primary stays `@Primary`, and the read side uses `JdbcTemplate` only, so JPA is untouched.

## Tasks

- [ ] Split the ports and services; tests keep passing
- [ ] Query adapter, read data source, fallback and `X-Read-Source`
- [ ] Replica in the Compose stacks and an integration test with two databases
- [ ] Cache and eviction (GPW-148)
- [ ] Web rule for older versions
- [ ] k6 before and after, in the pull request and the review

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 4 | Integration test with Valkey (Testcontainers): second `GET` from the cache, eviction after a bid | Integration |
| 2 | Integration test with a primary and a replica (Testcontainers) | Integration |
| 3 | Test with the replica stopped; manual check in the local stack with `docker compose stop db-replica` | Integration, manual |
| 5 | Unit test of the web query cache | Unit |
| 6 | ArchUnit rule (GPW-228) | Unit |
| 7 | k6 run of `apps/web/load/k6-smoke.js` before and after, on the same computer | Load |

## Out of scope

- A read model in another shape (documents, events), and event sourcing: ADR-0007 explains why not now.
- Payments and accounts on the read side.
- The document database of requirement 11 (GPW-149).

## Open questions for the Product Owner

1. Does a PostgreSQL read replica count as "a separate read database" for the instructor, or does he expect another kind of database? ADR-0007 records the reason for the replica.
2. Is the 30-second cache with eviction on events acceptable for the catalogue?
