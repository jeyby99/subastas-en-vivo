# Sprint 2 plan

**Sprint goal:** a buyer can bid on a real auction served by Spring Boot and see the new price live on another device, using the front end validated in Sprint 1.

Sprint length: one week (Friday to Thursday). Roles rotate; assign each task to the person holding that role this week in Jira. Every task follows CONTRIBUTING.md: branch `type/GPW-<n>-short-name`, PR to `dev`, reviewed by someone else.

Proposed Jira structure: one epic per area. Keys are created in Jira; the `S2-` numbers below are only for cross-references in this file.

## Epic E3 · Architecture

| # | Task | Role | Acceptance criteria | Depends on |
|---|---|---|---|---|
| S2-01 | Review and merge the open Sprint 1 PRs (#8, #11, #12, #14, #15) | Scrum Master + reviewers | All five merged into `dev` or closed with a reason | |
| S2-02 | Approve ADR-0001 and ADR-0002 and promote GPW-34 to `test` | Architect | Both ADRs marked *Accepted*; PR to `test` approved | |
| S2-03 | Write the OpenAPI contract `docs/api/openapi.yaml` | Architect + Backend | Covers every endpoint in `docs/architecture`; error shape and codes; `Idempotency-Key` header | S2-02 |

## Epic E5 · Backend (`apps/api`)

| # | Task | Role | Acceptance criteria | Depends on |
|---|---|---|---|---|
| S2-04 | Scaffold Spring Boot 3.5 / Java 17 with PostgreSQL, Flyway, profiles and `/actuator/health` | Backend | `mvnw verify` passes in CI; app starts with Docker Compose | |
| S2-05 | Flyway V1 schema from the GPW-33 model: users, auctions, bids, constraints of ADR-0002 | Backend | Testcontainers test applies the migration and Hibernate validates the entities | S2-04 |
| S2-06 | Register and login with BCrypt and JWT; `GET /api/auth/me` | Backend | Wrong password returns 401; token protects bid and publish endpoints | S2-05 |
| S2-07 | Auctions: list, detail and publish (seller) with validation | Backend | Matches the OpenAPI file; `201` on create; invalid closing time returns 400 | S2-05 |
| S2-08 | Place a bid with row lock, minimum raise, seller check and idempotency per bidder | Backend | Unit and integration tests for every rule in ADR-0002, including two parallel bids for the same amount | S2-07 |
| S2-09 | Closing scheduler under the same lock; records the winner | Backend | Test: due auction closes once, winner is the highest bid, late bid gets `AUCTION_CLOSED` | S2-08 |
| S2-10 | STOMP endpoint `/ws` and topics price, bids, status, published after commit | Backend | Two browser tabs receive the same events; events carry `version` | S2-08 |

## Epic E6 · Front end (`apps/web`)

| # | Task | Role | Acceptance criteria | Depends on |
|---|---|---|---|---|
| S2-11 | HTTP + STOMP adapter for `AuctionApi`, selected with `VITE_API_MODE=http` | Frontend | Same screens work against the real API; no page imports the adapter directly | S2-03, S2-10 |
| S2-12 | Error and loading states for real network failures (retry with the same idempotency key) | Frontend | Lost connection shows a banner; retrying a bid never creates two bids | S2-11 |
| S2-13 | PWA: manifest, service worker (`vite-plugin-pwa`), route code splitting | Frontend | Lighthouse PWA installable; first load under 200 KB gzip | |
| S2-14 | Align with Figma after review: tablet and desktop details, accessibility pass | Frontend + UX | Checked against GPW-37/38 screenshots; keyboard and screen-reader pass on the bid form | |

## Epic E7 · DevOps

| # | Task | Role | Acceptance criteria | Depends on |
|---|---|---|---|---|
| S2-15 | Docker Compose: PostgreSQL, API and Nginx serving `apps/web` with `/api` and `/ws` proxy | DevOps | `docker compose up` runs the whole stack locally | S2-04 |
| S2-16 | CI: build and test `apps/web` and `apps/api` on every PR | DevOps | Workflow fails on a broken test; required check on `dev` | S2-04 |

## Epic E8 · Quality

| # | Task | Role | Acceptance criteria | Depends on |
|---|---|---|---|---|
| S2-17 | Test plan for the bidding flow (cases from ADR-0002 and the Figma states) | QA | Document in `docs/testing`; each case linked to a task | |
| S2-18 | Playwright smoke test: sign in, bid, see outbid in a second browser context | QA | Runs in CI against Docker Compose | S2-11, S2-15 |
| S2-19 | Concurrency test: 20 parallel bids on one auction | QA + Backend | Exactly one accepted per price level; no duplicate on retry | S2-08 |

## Not in Sprint 2 (backlog for Sprint 3)

- Stripe test mode: card verification at sign-up and charge to the winner (study notes in PR #14, GPW-17).
- Photo upload for items.
- Admin approval of new auctions and user roles.
- Redis price projection (only if load tests need it).
- Deployment to the shared environment (decided separately from merging).
