# Architecture

Target architecture of Live Auctions, agreed at the end of Sprint 1 (Jira GPW-34).

**What runs today:** [as-built.md](as-built.md) (GPW-169) has the high-level and low-level diagrams of the system and of its infrastructure at the end of Sprint 3: CloudFront, S3, Elastic Beanstalk, the AWS Academy servers, the CI/CD pipeline, the hexagonal API and the bid sequence. The diagrams below and in [`docs/diagrams/`](../diagrams/) are the Sprint 1 target.
 Decisions are recorded in [`adr/`](adr/). Detailed C4, UML and data-model diagrams are in PR #15 (GPW-31, GPW-32, GPW-33).

## Containers

```mermaid
flowchart LR
    subgraph Browser
        Landing["Landing page<br/>Astro (static HTML)"]
        Web["Auction app<br/>React + Vite PWA"]
    end
    CMS["Strapi 5<br/>headless CMS"]
    Nginx["Nginx<br/>static files + reverse proxy"]
    API["Spring Boot API<br/>Java 17, REST + STOMP"]
    DB[("PostgreSQL")]
    Stripe["Stripe<br/>cards and charges"]

    CMS -- "REST at build time" --> Landing
    Web -- "HTTPS /api" --> Nginx
    Web -- "WebSocket /ws (STOMP)" --> Nginx
    Nginx --> API
    API --> DB
    API -- "charge the winner" --> Stripe
    Stripe -- "webhooks" --> API
```

| Container | Folder | Responsibility | Status |
|---|---|---|---|
| Landing page | `apps/landing` | Marketing, rules, FAQ, featured auctions. Jamstack, rebuilt when Strapi publishes. | Demo (GPW-7) |
| Headless CMS | `apps/cms` | Editable content for the landing page only. Auctions are **not** CMS content. | Demo (GPW-8) |
| Auction app | `apps/web` | Browse, auction room, bidding, publish an item, account. | **Prototype with mock API (GPW-34)** |
| API | `apps/api` | Users, items, auctions, bids, closing scheduler, payments, realtime events. | Sprint 2 |
| Database | `infra` | PostgreSQL, Flyway migrations. | Sprint 2 |

## Key decisions

- [ADR-0001](adr/0001-web-app-react-vite.md): `apps/web` is a React + Vite SPA; public content stays in Astro.
- [ADR-0002](adr/0002-bid-concurrency.md): bids and closing are serialized on the auction row; idempotency keys per bidder; events after commit.
- [ADR-0003](adr/0003-hexagonal-api.md): the API is hexagonal and organized by feature; domain and application have no framework imports. `HexagonalArchitectureTest` checks it on every build, and [hexagonal-ports.md](hexagonal-ports.md) shows the real ports and adapters of each module (GPW-228).
- [ADR-0004](adr/0004-session-token-storage.md): the session token stays in `localStorage` on every client, behind the same Content-Security-Policy.
- [ADR-0005](adr/0005-staff-sign-in-directory.md) (accepted): staff sign in with Keycloak through OpenID Connect (GPW-146); buyers and sellers keep local accounts.
- [ADR-0006](adr/0006-high-availability.md) (proposed): QA and PROD become highly available with an Application Load Balancer, two instances, an API Gateway for `/api`, Amazon RDS and Valkey for the event fan-out and the sign-in counters.
- [ADR-0007](adr/0007-cqrs-read-side.md) (accepted): CQRS with a PostgreSQL read replica for the queries and a Valkey cache in front of them; commands and bids stay on the primary.

The search by meaning and the assistant of the rules (GPW-153) are in [embeddings.md](embeddings.md).

## Front end structure (`apps/web`)

```text
src/
  api/            Contract types (types.ts) and the AuctionApi interface (client.ts)
    mock/         Sprint 1: in-browser API with the real business rules (engine.ts)
                  Sprint 2: add http/ with the REST + STOMP adapter
  components/     Design-system components (Icon, AuctionCard, Layout = Nav Bar)
  pages/          One file per Figma flow screen
  lib/            Session, TanStack Query hooks, realtime wiring, formatting
  styles/         tokens.css (Figma variables) and app.css (mobile, tablet, desktop)
```

Rule: pages and components import from `api/` only through the `AuctionApi` interface and its types. Swapping the mock for the real backend must not touch any page.

## REST contract (Sprint 2 target)

| Method and path | Who | Purpose |
|---|---|---|
| `POST /api/auth/register` | public | Create an account; card is verified with Stripe SetupIntent |
| `POST /api/auth/login` | public | Returns a JWT |
| `GET /api/auth/me` | user | Current user |
| `GET /api/auctions?status=&category=&q=` | public | Live and recent auctions |
| `GET /api/auctions/{id}` | public | Auction detail with `version` |
| `POST /api/auctions` | seller | Publish an item (title, description, category, starting price, closing time) |
| `GET /api/auctions/{id}/bids` | public | Bid history, newest first |
| `POST /api/auctions/{id}/bids` | buyer | Place a bid; header `Idempotency-Key`; `201` with the bid |
| `POST /api/graphql` | public | The auctions and their bids with GraphQL, only to read ([`catalog.graphqls`](../../apps/api/src/main/resources/graphql/catalog.graphqls), GPW-156) |

Errors use one shape: `{ code, message, params }`. Codes: `VALIDATION_ERROR`, `UNAUTHORIZED`, `FORBIDDEN`, `NOT_FOUND`, `AUCTION_CLOSED`, `SELLER_CANNOT_BID`, `BID_TOO_LOW`. The TypeScript types in `apps/web/src/api/types.ts` are the front-end copy of this contract; the OpenAPI file in `docs/api/` (Sprint 2) becomes the source of truth.

## Realtime contract

Clients connect to `/ws` and subscribe per auction:

| Topic | Payload |
|---|---|
| `/topic/auctions/{id}/price` | `auctionId, currentPrice, bidCount, leaderId, version` |
| `/topic/auctions/{id}/bids` | `auctionId, bid, version` |
| `/topic/auctions/{id}/status` | `auctionId, status, winnerBidId, version` |

Events are sent after commit. The client applies an event only if its `version` is newer than the cached auction (`apps/web/src/lib/queries.ts`, `applyEvent`).

## What the Sprint 1 prototype simulates

| Real system (Sprint 2+) | Prototype (Sprint 1) |
|---|---|
| PostgreSQL | `localStorage` of the browser |
| Row lock `SELECT ... FOR UPDATE` | Web Locks API, one lock for all writes |
| STOMP topics | `BroadcastChannel` between tabs of the same browser |
| Closing scheduler on the server | Each open tab checks due auctions every second, under the lock |
| JWT + BCrypt | Random session token + SHA-256 of the password, demo only |
| Stripe card verification and charge | Placeholder field; no card data is collected |
| Photo upload to the API and storage | Sample photos bundled with the app; a seller's photo is shrunk in the browser and kept in `localStorage` |

The prototype is not secure and must not be deployed as the product.
