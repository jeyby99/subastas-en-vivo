# As-built architecture (Sprint 5, beta)

Jira GPW-169, updated by GPW-204. The architecture that runs on 2027-01-01, from the infrastructure down
to the code and the database. The diagrams in [`docs/diagrams/`](../diagrams/) (GPW-31, GPW-32, GPW-33)
are the target agreed in Sprint 1; this page is what was built. The next step, two instances behind a
load balancer, is the plan of [ADR-0006](adr/0006-high-availability.md) (GPW-199), not yet built.

Sections 3 to 7 describe the code of `dev` at `b4129ed`, which QA runs since 2027-01-01 (#383). PROD still
runs 1.1.0, with the tables of `V1` to `V3`, and gets the rest with its next release.

The page goes from the widest view to the most detailed one:

| Level | Infrastructure (where it runs) | Software (how it is built) |
|---|---|---|
| High | [1. Infrastructure, high level](#1-infrastructure-high-level) | [4. Software, high level](#4-software-high-level) |
| Low | [2. Infrastructure, low level](#2-infrastructure-low-level) and [3. CI/CD pipeline](#3-cicd-pipeline) | [5. Software, low level](#5-software-low-level), [6. Placing a bid](#6-placing-a-bid-sequence) and [7. Data model](#7-data-model-as-built) |

## 1. Infrastructure, high level

GitHub keeps the code and runs the pipeline, Docker Hub keeps the images, and the team AWS account runs
QA and PROD, always on (GPW-196). Users reach them through the course domains, which the instructor's
Cloudflare sends to the fixed IP of each environment (GPW-202). The landing page is on Cloudflare
Pages (GPW-213). The servers of the AWS Academy lab (GPW-113) are no longer used: see
[2.2](#22-retired-aws-academy-lab).

```mermaid
flowchart LR
    Internet(("Internet<br/>users"))

    subgraph GitHub["GitHub"]
        subgraph Repo["Repository jeyby99/subastas-en-vivo<br/>branches dev, test, main"]
            GA["GitHub Actions<br/>CI/CD"]
        end
    end

    subgraph DockerHub["Docker Hub (registry)"]
        Img["Repositories<br/>live-auctions-web<br/>live-auctions-api"]
    end

    subgraph CFlare["Cloudflare"]
        DNS["Course domains (instructor's zone)<br/>grupo2qa and grupo2prod<br/>.programacionwebuce.net"]
        Pages["Cloudflare Pages<br/>live-auctions.pages.dev<br/>landing page (Astro)"]
    end

    subgraph Team["AWS, team account · us-east-1 · always on"]
        CF["CloudFront"]
        S3["S3<br/>web app files (QA)"]
        EB["Elastic Beanstalk<br/>QA and PROD, one instance each<br/>web + API + PostgreSQL"]
        IAM["IAM<br/>OIDC provider + one deploy<br/>role per environment"]
    end

    Stripe["Stripe<br/>test mode (QA)"]
    Sentry["Sentry<br/>errors of web and API"]
    S247["Site24x7<br/>uptime checks"]

    Internet -->|"HTTPS"| DNS
    Internet -->|"HTTPS (QA web app)"| CF
    Internet -->|"HTTPS"| Pages
    DNS -->|"HTTP 80, fixed IP"| EB
    GA -->|"docker push"| Img
    GA -->|"OIDC, temporary credentials"| IAM
    GA -->|"upload the build"| S3
    GA -->|"new version"| EB
    Repo -->|"each commit on dev"| Pages
    Img -->|"docker pull"| EB
    CF --> S3
    CF --> EB
    Pages -.->|"reads the auctions at build time"| EB
    EB <-->|"charge, signed webhook"| Stripe
    EB -.-> Sentry
    S247 -.->|"every 5 minutes"| DNS
```

| Element | Role | Environment |
|---|---|---|
| GitHub repository | Code, pull requests, branch rules: `dev` (integration), `test` (QA), `main` (PROD) | all |
| GitHub Actions | Tests, builds the images and the apps, deploys | all |
| Docker Hub | Registry of the tested images, tagged `qa`, `prod` and `sha-<commit>` | all |
| Cloudflare (course domains) | `grupo2qa` and `grupo2prod.programacionwebuce.net`, HTTPS up to Cloudflare and HTTP to the fixed IP (*Flexible* mode until GPW-121) | QA and PROD |
| Elastic Beanstalk | The whole app of each environment on its fixed IP: QA `184.196.224.172`, PROD `32.198.246.37` | QA and PROD |
| CloudFront + S3 | The web app of QA over HTTPS; `/api/*` and `/ws*` go to QA on Beanstalk | QA |
| Cloudflare Pages | The landing page, rebuilt from `dev` on each commit | public |
| Stripe | Charges the winner in test mode; confirms with a signed webhook | QA (PROD has no keys) |
| Sentry | Error alerts of the web app and the API (GPW-142), on where a DSN is set | QA |
| Site24x7 | Asks the web and the API from outside every 5 minutes ([GPW-222](../devops/uptime-alerts.md)) | QA and PROD |

## 2. Infrastructure, low level

### 2.1 Team account: Elastic Beanstalk, CloudFront and S3

QA and PROD are built the same way by [`create-environment.sh`](../../infra/beanstalk/create-environment.sh):
one Beanstalk environment of type *SingleInstance* with its Elastic IP, running the Docker Compose file
[`infra/beanstalk/docker-compose.yml`](../../infra/beanstalk/docker-compose.yml). CloudFront and S3
are global or regional services outside any VPC; the only servers are the two Beanstalk instances.

```mermaid
flowchart LR
    U(("Browser,<br/>Android, Windows<br/>and macOS apps"))

    subgraph CFlare["Cloudflare (instructor's zone)"]
        D["grupo2qa / grupo2prod<br/>.programacionwebuce.net"]
    end

    subgraph Edge["CloudFront (global), QA only"]
        CF["Distribution E1GDJOQNXKQWI5<br/>d3c4b42o70et93.cloudfront.net<br/>headers policy live-auctions-web-security-headers"]
        B1["Behavior *<br/>CachingOptimized<br/>function live-auctions-spa-rewrite"]
        B2["Behaviors /api/* and /ws*<br/>CachingDisabled<br/>function live-auctions-api-same-origin"]
        CF --> B1
        CF --> B2
    end

    subgraph Region["Region us-east-1"]
        S3["S3 bucket live-auctions-web-qa-jhon1209<br/>private, SSE-S3<br/>policy: only this distribution"]
        subgraph VPC["Default VPC · one Availability Zone · public subnet"]
            subgraph SG["Security group created by Beanstalk<br/>inbound TCP 80 only"]
                subgraph EC2["EC2 t3.small · Amazon Linux 2023 · Docker · Elastic IP<br/>(one per environment: live-auctions-api-qa, live-auctions-prod)"]
                    Web["Container web: Nginx<br/>host port 80 to 8080, 64 MiB<br/>app files, /api and /ws to the API"]
                    API["Container api: Spring Boot<br/>port 8080, not published, 512 MiB"]
                    DB[("Container db: PostgreSQL 17<br/>not published, 256 MiB")]
                    Vol[["Docker volume db-data"]]
                    Web -->|"api:8080"| API
                    API -->|"JDBC db:5432"| DB
                    DB --- Vol
                end
            end
        end
        Bundles["S3 bucket elasticbeanstalk-us-east-1-...<br/>application versions"]
    end

    U -->|HTTPS| D
    D -->|"HTTP 80"| Web
    U -->|"HTTPS (QA)"| CF
    B1 -->|"Origin access control"| S3
    B2 -->|"HTTP 80, origin beanstalk-api"| Web
    Bundles -.->|"Beanstalk deploys a version"| EC2
```

- **One instance per environment, no load balancer.** Nothing to balance with one instance; ADR-0006
  adds the load balancer, a second instance and RDS when the app runs two copies.
- **Only Nginx publishes a port.** The API and PostgreSQL are reachable only inside the Compose
  network. The database volume survives restarts and new versions; it is lost only if the environment
  is terminated.
- **QA and PROD differ only in their properties:** QA has Swagger UI, Stripe test keys and Sentry;
  PROD has none of them. Sign-in through the course domains needs them in `APP_CORS_ALLOWED_ORIGINS`
  (GPW-202, applied by running `create-environment.sh` again).
- Details: [`infra/beanstalk/README.md`](../../infra/beanstalk/README.md) and
  [`infra/aws/cloudfront/README.md`](../../infra/aws/cloudfront/README.md).

### 2.2 Retired: AWS Academy lab

Until Sprint 3, QA and PROD also ran on EC2 servers of the AWS Academy lab, with a load balancer and
API Gateway (GPW-113). Those servers stop when a lab session ends, so GPW-196 moved both environments
to the team account and the pipeline stopped deploying to the lab. The template
[`infra/aws/live-auctions-environment.yaml`](../../infra/aws/live-auctions-environment.yaml) and the
**AWS environment** workflow stay in the repository as a reference for ADR-0006; no lab stack is part
of the running system.

### What the infrastructure does not use, and why

| Not used | Why | When it would make sense |
|---|---|---|
| AWS Amplify | S3 + CloudFront does the same for a static app, with more control over the headers and the routing of `/api` | A team that wants hosting and CI in one console |
| AWS WAF | About USD 5 a month plus rules; QA has the API checks, the bucket is private and the sign-in is rate limited | PROD with real traffic |
| A load balancer on Beanstalk | One instance per environment; about USD 24 a month each | Two instances in two Availability Zones: ADR-0006 (GPW-199) |
| Amazon RDS | Cost; each environment keeps PostgreSQL in a Docker volume | Shared database of two instances, backups: ADR-0006 |
| Valkey, MongoDB, n8n, the notification service and the vector database | The code can use them ([5.1](#51-api-features-and-hexagonal-layers)), and one instance works without them | Valkey with two instances: live events and counters in common (ADR-0006, GPW-150). The others when the team pays for a server for them |

Single points of failure in QA and PROD: the one Beanstalk instance and its database. ADR-0006 removes
them with a load balancer, two instances in two Availability Zones and RDS.

## 3. CI/CD pipeline

The low-level view of the GitHub box. File: [`.github/workflows/ci-cd.yml`](../../.github/workflows/ci-cd.yml).
It runs on every pull request and push to `dev`, `test` and `main`; the deploy jobs run only on a push
to `test` (QA) or `main` (PROD).

```mermaid
flowchart LR
    Push(["Push or pull request<br/>dev, test, main"])
    V["version"]
    WT["Web: typecheck<br/>and unit tests"]
    AT["API: build and tests<br/>(Maven, Testcontainers)"]
    SQ["SonarCloud"]
    DI["Docker: web image"]
    AI["Docker: API image"]
    E2E["E2E tests<br/>(Playwright)"]
    K6["Load test (k6)"]
    APK["Android APK"]
    EXE["Windows and<br/>macOS apps"]
    BB["Beanstalk bundle:<br/>checks of the scripts"]
    RB["API: go back to the<br/>previous version"]
    PUB["Docker Hub:<br/>push the tested images"]
    DS3["Deploy QA web to S3<br/>(OIDC)"]
    DEB["Deploy QA to Beanstalk<br/>(OIDC)"]
    DP["Deploy PROD to Beanstalk<br/>(OIDC, main only, approved)"]
    REL["GitHub release<br/>APK, Windows and macOS apps"]

    Push --> V & WT & AT & BB
    WT --> SQ
    WT & AT --> DI
    AT --> AI
    AI -->|"only in pull requests"| RB
    WT & V --> APK & EXE
    DI --> E2E & K6
    E2E & K6 & AI & V & SQ --> PUB
    PUB & BB --> DEB & DP
    E2E & K6 --> DS3
    DEB & DP & APK & EXE --> REL
```

Other workflows: `pr-checks.yml` (title and branch name of each pull request), `api-integration.yml`
(the Postman collection with Newman), `notify-main-pr.yml` (a WhatsApp notice for pull requests to
`main`), and the reusable `deploy-web-s3.yml` and `deploy-api-beanstalk.yml`. `aws-environment.yml` and
`deploy-web.yml` belong to the retired lab and are no longer called. `landing.yml`, `cms.yml` and
`notifications.yml` check the landing page, the CMS and the notification service in the pull requests that change
them. Cloudflare Pages publishes the landing page on each commit to `dev`; the other two have no server.
`real-ip-ranges.yml` looks for changes in the addresses of Cloudflare and CloudFront.

## 4. Software, high level

Three layers, the same on every server: front end, back end and database. Three clients use the same
API.

```mermaid
flowchart LR
    subgraph Clients["Clients"]
        Web["Web app<br/>React + Vite<br/>(browser)"]
        Android["Android app<br/>Capacitor (apps/mobile)"]
        Desktop["Windows and macOS app<br/>Electron (apps/desktop)"]
    end

    Net(("Internet<br/>HTTPS"))

    subgraph Server["Server · Docker Compose"]
        NG["Container 1 · Nginx<br/>web app files<br/>proxy of /api and /ws"]
        API["Container 2 · API<br/>Spring Boot, Java 17<br/>REST /api + STOMP over WebSocket /ws<br/>hexagonal"]
        DB[("Container 3 · PostgreSQL<br/>port 5432, internal<br/>Flyway migrations")]
        NG --> API
        API -->|SQL| DB
    end

    Stripe["Stripe"]

    Web & Android & Desktop --> Net
    Net -->|"REST + JSON, JWT"| NG
    Net <-->|"WebSocket, STOMP topics"| NG
    API -->|"charge the winner"| Stripe
    Stripe -.->|"signed webhook"| API
```

| Layer | Technology | Folder | Responsibility |
|---|---|---|---|
| Front end (F) | React 19, Vite, TanStack Query, Zustand | `apps/web` | Screens, client state, calls to the API, live updates |
| Back end (B) | Spring Boot, Spring Security (JWT), STOMP | `apps/api` | Users, auctions, bids, closing, payments, realtime events |
| Database (D) | PostgreSQL 17, Flyway | `apps/api/src/main/resources/db/migration` | Tables `users`, `user_roles`, `items`, `auctions`, `bids`, `rejected_bids`, `payment_attempts`, `payment_customers`, `card_registrations`, `provider_events` ([7. Data model](#7-data-model-as-built)) |

The contract between F and B is [`docs/api/openapi.yaml`](../api/openapi.yaml). `OpenApiContractTest`
fails if the controllers and the contract stop matching.

The catalog can also be read with GraphQL (GPW-156): `POST /api/graphql`, where each screen asks only for its fields.
It uses the same use cases, cache and replica as REST, and it cannot write. Its contract is
[`catalog.graphqls`](../../apps/api/src/main/resources/graphql/catalog.graphqls). "Mi cuenta" uses it.

Partner systems can read the result of an auction over SOAP (GPW-158): `POST /api/soap`, with its WSDL at
`/api/soap/auctions.wsdl`. Its contract is [`auctions.xsd`](../../apps/api/src/main/resources/soap/auctions.xsd).

The landing page (`apps/landing`, Astro) is a separate static site: it reads `GET /api/auctions` of QA
when Cloudflare Pages builds it, and runs no server. Its CMS (`apps/cms`, Strapi) runs only on the computer of a
developer (GPW-69).

## 5. Software, low level

### 5.1 API: features and hexagonal layers

The API is organized by feature (`auction`, `user`, `payment`, `assistant`) and, inside each one, by hexagonal
layer ([ADR-0003](adr/0003-hexagonal-api.md)). `domain` and `application` import no framework; the
adapters connect them to HTTP, the scheduler, the database, STOMP and Stripe through ports.

```mermaid
flowchart LR
    subgraph In["adapter/in (driving)"]
        AC["AuctionController"]
        BC["BidController"]
        SAC["StaffAuctionController"]
        GQL["CatalogGraphQlController<br/>(GraphQL)"]
        ARE["AuctionResultEndpoint<br/>(SOAP)"]
        CRC["CardRegistrationController"]
        AuC["AuthController<br/>SignInLimitPerClient"]
        SW["StripeWebhookController<br/>StripeSignatureVerifier"]
        CS["ClosingScheduler"]
        PRS["PaymentRetryScheduler"]
        CWO["ChargeWinnerOnClose"]
        ATC["AuditTrailController"]
        ASI["AuctionSearchController<br/>AssistantController"]
    end

    subgraph App["application"]
        PIn["port/in<br/>PlaceBidUseCase, PublishAuctionUseCase,<br/>ListAuctionsUseCase, GetAuctionUseCase,<br/>BidHistoryUseCase, LatestBidsUseCase,<br/>CloseAuctionUseCase, CurrentAuctionUseCase,<br/>ListAuctionsForStaffUseCase, LoginUseCase, RegisterUseCase,<br/>CurrentUserUseCase, ChargeWinnerUseCase, ConfirmPaymentUseCase,<br/>RegisterCardUseCase, VerifyCardUseCase,<br/>EndRecoveryUseCase"]
        Svc["Services<br/>AuctionCommandService, AuctionQueryService,<br/>StaffAuctionService, BiddingService, ClosingService,<br/>UserService, ChargeWinnerService, ConfirmPaymentService,<br/>RegisterCardService, VerifyCardService, EndRecoveryService"]
        POut["port/out<br/>AuctionRepository, AuctionQueries, StaffAuctions,<br/>BidRepository, RejectedBids, UnpaidPurchases, BidderCards,<br/>Transactions, AuctionEvents, WinnerPayments,<br/>UserAccounts, PendingPayments, PasswordHasher,<br/>TokenIssuer, LoginAttempts, PaymentProvider,<br/>PaymentAttempts, PaymentCards, CardProvider,<br/>CardVerifications, AuctionSettlement, ProviderEvents,<br/>PaymentNotifications, PaymentAlerts"]
        PIn --> Svc --> POut
    end

    subgraph Dom["domain (business rules)"]
        D1["Auction, Bid, AuctionStatus, Winner"]
        D2["UserAccount, Credentials, Role"]
        D3["PaymentAttempt, PaymentStatus,<br/>CardRegistration, SavedCard"]
    end

    subgraph Out["adapter/out (driven)"]
        JPA["Persistence<br/>AuctionPersistenceAdapter, BidPersistenceAdapter,<br/>ReplicaFirstAuctionQueries, JdbcStaffAuctions,<br/>JdbcRejectedBids, SpringTransactions,<br/>UserAccountsAdapter, CardVerificationsAdapter,<br/>JdbcPaymentStore, JdbcPaymentCards,<br/>JdbcPendingPayments"]
        RT["Realtime<br/>StompAuctionEvents, AuctionStatusNotifier"]
        SEC["Security<br/>BCryptPasswordHasher, JwtTokenIssuer,<br/>SharedLoginAttempts"]
        STR["Stripe<br/>StripePaymentProvider, StripeCardProvider<br/>(DisabledPaymentProvider and<br/>DisabledCardProvider without keys)"]
        LOGS["Monitoring<br/>ChargeFailedLog"]
        OPT["Optional, each with its variable<br/>cache, audit trail, notices and e-mails,<br/>vectors and language model"]
    end

    PG[("PostgreSQL")]
    WS(("WebSocket clients"))
    StripeAPI["Stripe API"]

    In --> PIn
    Svc --> Dom
    POut -.->|implemented by| Out
    JPA --> PG
    RT --> WS
    STR --> StripeAPI
```

The diagram has the ports of the main flow. The ports of each module, with the optional pieces and the
assistant, and the calls between modules are drawn in [`hexagonal-ports.md`](hexagonal-ports.md). Cross-cutting pieces in `shared/`: `SecurityConfiguration` (which routes need a JWT),
`DocsSecurityConfiguration` (Swagger behind its own sign-in), `WebSocketConfiguration` (`/ws`, broker
`/topic`), `CorsConfiguration`, `ApiExceptionHandler`, `OpenApiConfiguration`, `StaffSecurityConfiguration` (the staff
routes, with Keycloak), `SharedLiveMessages` (the live events between instances, with Valkey),
`RequestLimitFilter` (GPW-226) and `monitoring/` (the lines that the alarms read, GPW-91).

Some pieces work only when their variable has a value. The local stack can use all of them; QA and PROD use
none yet, and the API does not need any of them to sell an auction. The Compose file of Beanstalk passes only the
first two, so the others also need a change there:

| Piece | Variable | What it does |
|---|---|---|
| Valkey | `APP_VALKEY_URL` | Cache of the auction queries (GPW-148); live events and limits shared by the instances (GPW-150) |
| Read replica | `APP_READ_DATASOURCE_URL` | The queries of the auctions read a copy of the database (GPW-227) |
| MongoDB | `APP_MONGODB_URI` | Audit trail of each auction, for the staff (GPW-149) |
| Notification service, gRPC | `APP_NOTIFICATIONS_ADDRESS` | A notice of each closed auction (GPW-157) |
| n8n | `APP_N8N_WEBHOOK_URL` | The e-mails of a closed auction (GPW-154) and of a declined charge (GPW-85) |
| Keycloak | `APP_STAFF_ISSUER` | Sign-in of the staff, for their list of auctions and the audit trail (GPW-146). Without it those routes answer `404` |
| pgvector and Google Gemini | `APP_AI_API_KEY`, `APP_AI_MODEL`, `APP_AI_EMBEDDING_MODEL` and `APP_VECTOR_DATASOURCE_URL` | Search by meaning and questions about the rules (GPW-153, [embeddings.md](embeddings.md)). Without them, `503` |

### 5.2 Web app layers

Pages use the API only through the `AuctionApi` interface, so the mock and the real back end are
interchangeable ([ADR-0001](adr/0001-web-app-react-vite.md)).

```mermaid
flowchart TB
    Pages["pages/<br/>AuctionList, AuctionRoom, Sell, Account, Auth"]
    Comp["components/<br/>Layout, AuctionCard, ThemeToggle, Icon"]
    Q["lib/queries.ts<br/>TanStack Query: server state and cache"]
    St["stores/<br/>Zustand: session, ui (theme)"]
    Client["api/client.ts<br/>AuctionApi interface, chosen by VITE_API_MODE"]
    Mock["api/mock/<br/>in-browser API (mode mock)"]
    Http["api/http/httpApi.ts + httpClient.ts<br/>fetch /api with the JWT (mode http)"]
    Rt["api/http/realtime.ts<br/>STOMP client on /ws"]

    Pages --> Comp
    Pages --> Q
    Pages --> St
    Q --> Client
    Client --> Mock
    Client --> Http
    Rt -->|"updates the query cache"| Q
```

## 6. Placing a bid (sequence)

The whole path of one request: security, concurrency, database and realtime
([ADR-0002](adr/0002-bid-concurrency.md)).

```mermaid
sequenceDiagram
    autonumber
    actor Buyer as Buyer (browser)
    participant NG as Cloudflare and Nginx
    participant Sec as Spring Security
    participant BC as BidController
    participant BS as BiddingService
    participant DB as PostgreSQL
    participant ST as StompAuctionEvents
    actor Others as Other browsers in the room

    Buyer->>NG: POST /api/auctions/{id}/bids<br/>Authorization: Bearer JWT, Idempotency-Key
    NG->>Sec: course domain, then Nginx proxies /api to the API
    Sec->>Sec: validate the JWT (401 if missing or invalid)
    Sec->>BC: authenticated request
    BC->>BS: place(auctionId, bidderId, newBid)
    BS->>DB: BEGIN, SELECT ... FOR UPDATE on the auction row
    BS->>BS: rules: same Idempotency-Key returns the first result, no payment pending,<br/>open, not the seller, amount at least price + minimum raise
    BS->>DB: INSERT bid, UPDATE current price, COMMIT
    BS->>ST: after the commit
    ST-->>Others: /topic/auctions/{id}/price and /bids
    BC-->>Buyer: 201 Created (200 on a retry with the same key,<br/>403 SELLER_CANNOT_BID, 409 AUCTION_CLOSED, BID_TOO_LOW, PAYMENT_PENDING or CARD_REQUIRED)
    Note over BS,DB: a bid that breaks a rule rolls back and leaves<br/>a row in rejected_bids, in its own transaction (GPW-80)
```

## 7. Data model (as built)

The tables that Flyway creates in `V1` to `V7`. The model of GPW-33
([`gpw-33-relational-model.md`](../diagrams/gpw-33-relational-model.md)) is the Sprint 1 target. Two of its
tables are different here: `payment_cards` became `payment_customers` and `card_registrations`, which keep
only the ids of Stripe (GPW-237), and `withdrawals` is not built (GPW-87).

```mermaid
erDiagram
  USERS ||--|{ USER_ROLES : has
  USERS ||--o{ ITEMS : sells
  ITEMS ||--|| AUCTIONS : "is listed in"
  USERS ||--o{ BIDS : places
  AUCTIONS ||--o{ BIDS : receives
  USERS |o--o{ AUCTIONS : leads
  BIDS |o--o| AUCTIONS : wins
  BIDS ||--o{ PAYMENT_ATTEMPTS : "charged through"
  AUCTIONS ||--o{ REJECTED_BIDS : refuses
  USERS ||--o{ REJECTED_BIDS : tried
  USERS ||--o| PAYMENT_CUSTOMERS : "is in Stripe as"
  PAYMENT_CUSTOMERS ||--o{ CARD_REGISTRATIONS : registers
  USERS {
    uuid id PK
    varchar email UK "lower case"
    varchar password_hash "BCrypt"
    varchar display_name
    varchar city
    boolean card_verified
    timestamptz created_at
  }
  USER_ROLES {
    uuid user_id PK,FK
    varchar role PK "BUYER, SELLER, ADMIN"
  }
  ITEMS {
    uuid id PK
    uuid seller_id FK
    varchar title
    varchar description
    varchar category "CAMERAS, MUSIC, BIKES, HOME"
    varchar image_url
    numeric starting_price
    varchar idempotency_key
    varchar request_fingerprint
    timestamptz created_at
  }
  AUCTIONS {
    uuid id PK
    uuid item_id FK,UK
    varchar status "SCHEDULED, OPEN, CLOSED"
    varchar outcome "PENDING, SOLD, CLOSED_WITHOUT_SALE"
    numeric current_price
    numeric minimum_raise
    int bid_count
    uuid leader_id FK
    uuid winner_bid_id FK
    timestamptz closes_at
    bigint version
    timestamptz created_at
  }
  BIDS {
    uuid id PK
    uuid auction_id FK
    uuid user_id FK
    numeric amount
    varchar status "ACCEPTED, OUTBID, WON, LOST"
    varchar idempotency_key
    timestamptz created_at
  }
  PAYMENT_ATTEMPTS {
    uuid id PK
    uuid bid_id FK
    int attempt_number
    varchar status "PENDING, SUCCEEDED, FAILED"
    numeric amount
    varchar currency
    varchar provider_reference UK "Stripe PaymentIntent"
    varchar customer_reference
    varchar payment_method_reference "the card of this charge"
    varchar send_error
    timestamptz recovery_deadline "24 h after a decline"
    timestamptz created_at
    timestamptz updated_at
  }
  REJECTED_BIDS {
    uuid id PK
    uuid auction_id FK
    uuid user_id FK
    numeric amount
    varchar reason "AUCTION_CLOSED, SELLER_CANNOT_BID, BID_TOO_LOW, PAYMENT_PENDING, CARD_REQUIRED"
    timestamptz created_at
  }
  PAYMENT_CUSTOMERS {
    uuid user_id PK,FK
    varchar customer_reference UK "Stripe Customer"
    timestamptz created_at
  }
  CARD_REGISTRATIONS {
    uuid id PK
    uuid user_id FK
    varchar setup_reference UK "Stripe SetupIntent"
    varchar payment_method_reference "empty until it is verified"
    timestamptz created_at
    timestamptz verified_at
  }
  PROVIDER_EVENTS {
    varchar event_id PK "Stripe event id"
    varchar type
    timestamptz received_at
  }
```

| Rule | Where |
|---|---|
| A retry of the same bid by the same bidder finds the first one; two bidders never collide | `UNIQUE (auction_id, user_id, idempotency_key)` on `bids` (ADR-0002) |
| The winning bid belongs to the same auction | `FOREIGN KEY (id, winner_bid_id) REFERENCES bids (auction_id, id)` |
| One item is listed in one auction | `UNIQUE (item_id)` on `auctions` |
| A winning bid has one first charge, however many times the closing runs | `UNIQUE (bid_id, attempt_number)` on `payment_attempts` |
| A retried publication makes one auction | `UNIQUE (seller_id, idempotency_key)` on `items` (GPW-229) |
| A charge keeps its card, also in a retry | `customer_reference` and `payment_method_reference` on `payment_attempts`, both or none (`CHECK`) |
| A registration has a card only when Stripe verified it | `CHECK` on `card_registrations` |
| Each Stripe event is applied once | `provider_events.event_id` as primary key |
| Prices are positive, with two decimals | `CHECK` constraints and `NUMERIC(12, 2)` |

Indexes: open auctions by closing time `(status, closes_at)`, bid history `(auction_id, created_at)`,
bids of a user `(user_id, created_at)`, items of a seller `(seller_id)`, rejected bids of an auction
`(auction_id, created_at)`, the card in use of a user `(user_id, created_at)` of `card_registrations`
(partial), the payment attempts that never reached Stripe (`created_at`, partial) and the ones that wait for
another card (`recovery_deadline`, partial). `provider_events` has no link to the other tables on
purpose: it only remembers which events were already applied.

## Sources

| Diagram | Checked against |
|---|---|
| 1, 2.1 | `infra/aws/cloudfront/README.md`, `infra/beanstalk/README.md`, `infra/beanstalk/docker-compose.yml`, `infra/beanstalk/create-environment.sh`, `apps/landing/README.md` |
| 2.2 | `infra/aws/README.md`, `.github/workflows/ci-cd.yml` (no lab deploy job) |
| 3 | `.github/workflows/` |
| 4, 5.1 | `apps/api/src/main/java/com/liveauctions/api/`, `db/migration/V1` to `V7` |
| 5.2 | `apps/web/src/` |
| 6 | `BidController`, `BiddingService`, `BidRepository.lockAuction`, `StompAuctionEvents`, `apps/web/nginx.conf` |
| 7 | `apps/api/src/main/resources/db/migration/V1` to `V7` |
