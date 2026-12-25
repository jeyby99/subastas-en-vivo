# GPW-234 — Mock server and mock data from the OpenAPI contract

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Julián Guevara |
| Reviewer | Jhon Avila |
| Approved by and date | Jhon Avila, 2026-12-24 (#242). The owner is the Product Owner of Sprint 5, so the reviewer approves this spec |
| Jira | GPW-234 |
| Requirements | Instructor's feedback of 2026-12-22: a mock server and mock data |

## Context

The web app has a mock inside the browser (`apps/web/src/api/mock`). Nothing outside the browser can call it: not Postman, not the mobile app, not another team. This task adds a server that answers like the contract, without the API or the database, and one set of invented data for it and for the local database.

## Domain model (DDD)

- **Bounded context:** all of them, but only their public contract. No aggregate or API code changes.
- **Invariants:** the mock data must respect the bidding rules (minimum raise, one winner, the seller does not bid). The price, leader, winner and outcome are worked out from the bids, so they cannot contradict each other.

## Acceptance criteria

1. **Given** the mock server and no API or database running, **when** the 9 operations of the contract are called, **then** each one answers with every status it declares, errors included, and each body matches its schema.
2. **Given** a change in `docs/api/openapi.yaml`, **when** the mock server starts again, **then** it uses the change, with no copy to update. If the mock data no longer fits the contract, the check fails and names the operation.
3. **Given** a request without a token or with an invalid body, **then** the mock server answers `401` or `400`, as in the contract, without being told to.
4. **Given** the local stack, **when** the seed script runs, **then** the database has 4 users and auctions in each state that the API produces, and the API accepts a bid on them.
5. **Given** a database that is not the one of `compose.yaml` on this computer, **when** the seed script runs, **then** it stops before writing.
6. **Given** Postman, **when** the environment **Live Auctions mock** is chosen, **then** the requests go to the mock server.

## Contract

| Interface | Change |
|---|---|
| `docs/api/openapi.yaml` | None. It is read, never copied |
| `compose.yaml` | New service `mock` with its own profile, on `127.0.0.1:4010` (`MOCK_PORT`). `docker compose up` does not start it |
| `infra/mock/` | Mock data, the script that adds it to the contract, the check and the seed script |
| `docs/api/postman/mock.postman_environment.json` | New environment |

## Decisions

**Tool: Prism, in a container.**

| Option | For | Against |
|---|---|---|
| **Prism 5** (chosen) | Reads the OpenAPI file directly, checks the token and the body, free, works offline, runs in Docker | It has no memory: a bid does not change the price |
| Postman Mock Server | Nothing to install | Needs an account and Internet, the free plan limits the calls, and it reads the saved examples of the collection: a second copy of the contract |
| MSW or the mock of the web app | Already in the repository, keeps state | Only answers inside the browser |
| Our own Express server | Could keep state | One more API to maintain, which would drift from the contract |

**The data is separate from the contract.** `mock-data.json` holds the users, auctions, bids and payments. When the container starts, a script adds them to the contract in memory as named examples. The contract stays short, and the seed script uses the same file.

**An example is chosen with the `Prefer` header**, for example `Prefer: code=409, example=auctionClosed`. It is part of Prism.

**The seed script cannot load PROD.** It has no address or password parameter. It only writes through Docker Compose, and it stops if Docker points to another computer, if the local database is not running, or if the password is not the public one of `compose.yaml`. QA and PROD take theirs from the environment. It never deletes anything.

## Plan

1. `infra/mock`: data, builder, check and seed script, with no new dependency.
2. Service `mock` in `compose.yaml`, Postman environment and guide.
3. Job in `api-integration.yml` that starts the mock server and runs the check when the contract or the mock data changes.

**Risks**

- Prism answers the lowest success code first, so `POST /bids` gives `200` unless `Prefer: code=201` is sent. The guide says so.
- The multi-process mode of Prism 5.15.10 fails to start in its own image. It is off.

## Tasks

- [x] Data, builder and Compose service
- [x] Check of every answer, also in CI
- [x] Seed script and its three stops
- [x] Postman environment and guide

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3 | `check.mjs` calls every status and example and validates the body with the schema | Script, CI |
| 2 | A required field added to a copy of the contract: the check must fail | Manual |
| 4 | Seed an empty local database, list the auctions and bid through the API | Manual |
| 5 | Run it with a remote `DOCKER_HOST`, with no database and with another password | Manual |
| 6 | Send a request from Postman | Manual |

## Out of scope

- State between calls and realtime (STOMP) events. For that, use the local stack.
- `SCHEDULED` auctions: the contract has the status, but the API never produces it.
- Replacing the mock of the web app or the data of the k6 tests.
