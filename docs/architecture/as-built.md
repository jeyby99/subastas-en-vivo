# As-built architecture (end of Sprint 3)

Jira GPW-169. The architecture that runs on 2026-12-10, from the infrastructure down to the code. The
diagrams in [`docs/diagrams/`](../diagrams/) (GPW-31, GPW-32, GPW-33) are the target agreed in
Sprint 1: they still show the Nginx gateway as the only entry point.

The page goes from the widest view to the most detailed one:

| Level | Infrastructure (where it runs) | Software (how it is built) |
|---|---|---|
| High | [1. Infrastructure, high level](#1-infrastructure-high-level) | [4. Software, high level](#4-software-high-level) |
| Low | [2. Infrastructure, low level](#2-infrastructure-low-level) and [3. CI/CD pipeline](#3-cicd-pipeline) | [5. Software, low level](#5-software-low-level) and [6. Placing a bid](#6-placing-a-bid-sequence) |

## 1. Infrastructure, high level

Three providers: GitHub keeps the code and runs the pipeline, Docker Hub keeps the images, and AWS
runs them. The team AWS account keeps QA and PROD, always on, each with a fixed IP (GPW-196). The
servers of GPW-113 in the AWS Academy lab stop when the lab session ends, and the pipeline no longer
deploys to them.

```mermaid
flowchart LR
    Internet(("Internet<br/>users"))

    subgraph GitHub["GitHub"]
        subgraph Owner["Account jeyby99"]
            subgraph Repo["Repository subastas-en-vivo<br/>branches dev, test, main"]
                GA["GitHub Actions<br/>CI/CD"]
            end
        end
    end

    subgraph DockerHub["Docker Hub (registry)"]
        Img["Repositories<br/>live-auctions-web<br/>live-auctions-api"]
    end

    subgraph Team["AWS, team account · Region us-east-1 (N. Virginia) · QA and PROD, always on"]
        CF["CloudFront"]
        S3["S3<br/>web app files"]
        EB["Elastic Beanstalk, QA and PROD<br/>web + API + PostgreSQL"]
        IAM["IAM<br/>OIDC provider + one deploy<br/>role per environment"]
    end

    subgraph Lab["AWS Academy lab · Region us-east-1 · QA and PROD (GPW-113)"]
        EC2["EC2 servers<br/>web + API + PostgreSQL"]
        ALB["Application Load Balancer<br/>and API Gateway"]
    end

    Stripe["Stripe<br/>test mode"]

    Internet -->|"HTTPS (QA)"| CF
    Internet -->|"HTTP, fixed IP of QA or PROD"| EB
    Internet -->|"HTTP (while the lab runs)"| ALB
    GA -->|"docker push"| Img
    GA -->|"OIDC, temporary credentials"| IAM
    GA -->|"upload the build"| S3
    GA -->|"new version"| EB
    Img -->|"docker pull"| EB
    Img -->|"docker pull"| EC2
    CF --> S3
    CF --> EB
    ALB --> EC2
    EB <-->|"charge, signed webhook"| Stripe
```

| Element | Role | Environment |
|---|---|---|
| GitHub repository | Code, pull requests, branch rules: `dev` (integration), `test` (QA), `main` (PROD) | all |
| GitHub Actions | Tests, builds the images and the apps, deploys | all |
| Docker Hub | Registry of the tested images, tagged `qa`, `prod` and `sha-<commit>` | all |
| CloudFront + S3 | The web app of QA over HTTPS | QA (team account) |
| Elastic Beanstalk | The whole app of each environment on its fixed IP; QA is also the API of CloudFront | QA and PROD (team account) |
| EC2 servers of the lab | The QA and PROD servers of GPW-113, one Docker Compose per server | QA and PROD (lab) |
| Stripe | Charges the winner in test mode; confirms with a signed webhook | QA |

## 2. Infrastructure, low level

### 2.1 Team account: CloudFront, S3 and Elastic Beanstalk

CloudFront and S3 are regional or global services that live outside any VPC. The only server is the
Beanstalk instance, inside the default VPC.

```mermaid
flowchart LR
    U(("Browser"))

    subgraph Edge["CloudFront edge locations (global)"]
        CF["Distribution E1GDJOQNXKQWI5<br/>d3c4b42o70et93.cloudfront.net<br/>HTTP to HTTPS (301)<br/>headers policy live-auctions-web-security-headers"]
        B1["Behavior *<br/>CachingOptimized<br/>function live-auctions-spa-rewrite"]
        B2["Behaviors /api/* and /ws*<br/>CachingDisabled<br/>function live-auctions-api-same-origin"]
        CF --> B1
        CF --> B2
    end

    subgraph Region["Region us-east-1"]
        S3["S3 bucket live-auctions-web-qa-jhon1209<br/>private, Block Public Access, SSE-S3<br/>policy: only this distribution"]
        IGW["Internet Gateway"]
        subgraph VPC["Default VPC"]
            subgraph AZ["One Availability Zone"]
                subgraph Subnet["Public subnet"]
                    subgraph SG["Security group created by Beanstalk<br/>inbound TCP 80 only"]
                        subgraph EC2["EC2 t3.micro · Amazon Linux 2023 · Docker"]
                            API["Container api<br/>host port 80 to 8080<br/>512 MiB"]
                            DB[("Container db<br/>PostgreSQL 17<br/>no published port<br/>256 MiB")]
                            Vol[["Docker volume db-data"]]
                            API -->|"JDBC db:5432"| DB
                            DB --- Vol
                        end
                    end
                end
            end
        end
        Bundles["S3 bucket elasticbeanstalk-us-east-1-...<br/>application versions"]
    end

    U -->|HTTPS| CF
    B1 -->|"Origin access control (signed requests)"| S3
    B2 -->|"HTTP port 80<br/>origin beanstalk-api"| IGW
    IGW --> API
    Bundles -.->|"Beanstalk deploys a version"| EC2
```

- **One instance, no load balancer**: there is nothing to balance with one instance, and a load
  balancer costs about USD 16 a month. Beanstalk gives the instance a public address and opens only
  port 80.
- **PostgreSQL runs next to the API** and publishes no port: only the `api` container reaches it. The
  volume survives restarts and new versions; it is lost only when the environment is terminated.
- **The origin `qa-server`** (the lab server, port 8091) stays in the distribution, so the `/api/*`
  and `/ws*` behaviors can point back to it.
- Details: [`infra/aws/cloudfront/README.md`](../../infra/aws/cloudfront/README.md) and
  [`infra/beanstalk/README.md`](../../infra/beanstalk/README.md).

### 2.2 AWS Academy lab: QA and PROD servers

One CloudFormation stack per environment, from
[`infra/aws/live-auctions-environment.yaml`](../../infra/aws/live-auctions-environment.yaml). The
load balancer needs two public subnets in different Availability Zones; the server goes in the first one.
The **AWS environment** workflow creates the load balancer and API Gateway only while they are needed.

```mermaid
flowchart LR
    Br(("Browser"))
    Apps(("Android and<br/>desktop apps"))
    Team(("Team IPs"))

    subgraph Region["Region us-east-1"]
        APIGW["API Gateway HTTP API<br/>stage qa or prod<br/>50 requests/s, burst 100"]
        IGW["Internet Gateway"]
        subgraph VPC["Default VPC"]
            subgraph AZ1["Availability Zone A · public subnet"]
                subgraph SGALB["SG live-auctions-env-alb<br/>TCP 80 from anywhere"]
                    ALB["Application Load Balancer<br/>/api/*, /ws, /actuator/health to the API<br/>everything else to the web"]
                end
                subgraph SGSRV["SG live-auctions-env-server<br/>web and API ports only from the ALB SG<br/>TCP 22 only from team IPs"]
                    subgraph EC2["EC2 t3.medium · Amazon Linux 2023 · Elastic IP"]
                        Web["web: Nginx<br/>QA 8091, PROD 8092"]
                        Api["api: Spring Boot<br/>QA 8181, PROD 8281"]
                        Pg[("db: PostgreSQL<br/>not published")]
                        Api --> Pg
                    end
                end
            end
            AZ2["Availability Zone B · public subnet<br/>second subnet of the load balancer"]
        end
    end

    Br -->|HTTP| IGW
    Apps -->|"HTTPS /qa/api/*"| APIGW
    APIGW --> IGW
    IGW --> ALB
    ALB --> Web
    ALB --> Api
    Team -->|"SSH 22"| EC2
    ALB -.- AZ2
```

### What the infrastructure does not use, and why

| Not used | Why | When it would make sense |
|---|---|---|
| AWS Amplify | S3 + CloudFront does the same for a static app, with more control over the headers and the routing of `/api` | A team that wants hosting and CI in one console |
| AWS WAF | About USD 5 a month plus rules; QA has the API checks, the bucket is private and the sign-in is rate limited | PROD with real traffic |
| A load balancer on Beanstalk | One instance; about USD 16 a month | Two or more instances in different Availability Zones |
| Amazon RDS | Cost; QA keeps PostgreSQL in a Docker volume | PROD: automatic backups and Multi-AZ (proposed for Sprint 4) |

Single points of failure in QA: the one Beanstalk instance and its database. The PROD design would add
a load balancer, two instances in two Availability Zones and RDS Multi-AZ.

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
    EXE["Windows app"]
    PUB["Docker Hub:<br/>push the tested images"]
    DS3["Deploy QA web to S3<br/>(OIDC)"]
    DEB["Deploy QA to Beanstalk<br/>(OIDC)"]
    DP["Deploy PROD to Beanstalk<br/>(OIDC, main only, approved)"]
    REL["GitHub release<br/>APK and Windows app"]

    Push --> V & WT & AT
    WT --> SQ
    WT & AT --> DI
    AT --> AI
    WT & V --> APK & EXE
    DI --> E2E & K6
    E2E & K6 & AI & V --> PUB
    PUB --> DEB & DP
    E2E & K6 --> DS3
    DEB & DP & APK & EXE --> REL
```

Other workflows: `pr-checks.yml` (title and branch name of each pull request), `api-integration.yml`
(the Postman collection with Newman), `aws-environment.yml` (creates or deletes the lab stack), and the
reusable `deploy-web-s3.yml` and `deploy-api-beanstalk.yml`. `deploy-web.yml` (SSH to the lab) is no longer
called.

## 4. Software, high level

Three layers, the same on every server: front end, back end and database. Three clients use the same
API.

```mermaid
flowchart LR
    subgraph Clients["Clients"]
        Web["Web app<br/>React + Vite<br/>(browser)"]
        Android["Android app<br/>Capacitor (apps/mobile)"]
        Desktop["Windows desktop app<br/>Electron (apps/desktop)"]
    end

    Net(("Internet<br/>HTTPS"))

    subgraph Server["Server · Docker"]
        API["Container 1 · API<br/>Spring Boot, Java 17<br/>REST /api + STOMP over WebSocket /ws<br/>hexagonal"]
        DB[("Container 2 · PostgreSQL<br/>port 5432, internal<br/>Flyway migrations")]
        API -->|SQL| DB
    end

    Stripe["Stripe"]

    Web & Android & Desktop --> Net
    Net -->|"REST + JSON, JWT"| API
    Net <-->|"WebSocket, STOMP topics"| API
    API -->|"charge the winner"| Stripe
    Stripe -.->|"signed webhook"| API
```

| Layer | Technology | Folder | Responsibility |
|---|---|---|---|
| Front end (F) | React 19, Vite, TanStack Query, Zustand | `apps/web` | Screens, client state, calls to the API, live updates |
| Back end (B) | Spring Boot, Spring Security (JWT), STOMP | `apps/api` | Users, auctions, bids, closing, payments, realtime events |
| Database (D) | PostgreSQL 17, Flyway | `apps/api/src/main/resources/db/migration` | Tables `users`, `user_roles`, `items`, `auctions`, `bids`, `payment_attempts`, `provider_events` |

The contract between F and B is [`docs/api/openapi.yaml`](../api/openapi.yaml). `OpenApiContractTest`
fails if the controllers and the contract stop matching.

## 5. Software, low level

### 5.1 API: features and hexagonal layers

The API is organized by feature (`auction`, `user`, `payment`) and, inside each one, by hexagonal
layer ([ADR-0003](adr/0003-hexagonal-api.md)). `domain` and `application` import no framework; the
adapters connect them to HTTP, the scheduler, the database, STOMP and Stripe through ports.

```mermaid
flowchart LR
    subgraph In["adapter/in (driving)"]
        AC["AuctionController"]
        BC["BidController"]
        AuC["AuthController<br/>SignInLimitPerClient"]
        SW["StripeWebhookController<br/>StripeSignatureVerifier"]
        CS["ClosingScheduler"]
        PRS["PaymentRetryScheduler"]
        CWO["ChargeWinnerOnClose"]
    end

    subgraph App["application"]
        PIn["port/in<br/>PlaceBidUseCase, PublishAuctionUseCase,<br/>ListAuctionsUseCase, CloseAuctionUseCase,<br/>LoginUseCase, RegisterUseCase,<br/>ChargeWinnerUseCase, ConfirmPaymentUseCase"]
        Svc["Services<br/>AuctionService, BiddingService, ClosingService,<br/>UserService, ChargeWinnerService, ConfirmPaymentService"]
        POut["port/out<br/>AuctionRepository, BidRepository, Transactions,<br/>AuctionEvents, WinnerPayments, UserAccounts,<br/>PasswordHasher, TokenIssuer, LoginAttempts,<br/>PaymentProvider, PaymentAttempts"]
        PIn --> Svc --> POut
    end

    subgraph Dom["domain (business rules)"]
        D1["Auction, Bid, AuctionStatus, Winner"]
        D2["UserAccount, Credentials, Role"]
        D3["PaymentAttempt, PaymentStatus"]
    end

    subgraph Out["adapter/out (driven)"]
        JPA["Persistence<br/>AuctionPersistenceAdapter, BidPersistenceAdapter,<br/>UserAccountsAdapter, JdbcPaymentStore"]
        RT["Realtime<br/>StompAuctionEvents, AuctionStatusNotifier"]
        SEC["Security<br/>BCryptPasswordHasher, JwtTokenIssuer,<br/>InMemoryLoginAttempts"]
        STR["Stripe<br/>StripePaymentProvider<br/>(DisabledPaymentProvider without keys)"]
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

Cross-cutting pieces in `shared/`: `SecurityConfiguration` (which routes need a JWT),
`DocsSecurityConfiguration` (Swagger behind its own sign-in), `WebSocketConfiguration` (`/ws`, broker
`/topic`), `CorsConfiguration`, `ApiExceptionHandler`, `OpenApiConfiguration`.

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
    participant CF as CloudFront
    participant Sec as Spring Security
    participant BC as BidController
    participant BS as BiddingService
    participant DB as PostgreSQL
    participant ST as StompAuctionEvents
    actor Others as Other browsers in the room

    Buyer->>CF: POST /api/auctions/{id}/bids<br/>Authorization: Bearer JWT, Idempotency-Key
    CF->>Sec: behavior /api/*, no cache
    Sec->>Sec: validate the JWT (401 if missing or invalid)
    Sec->>BC: authenticated request
    BC->>BS: place(auctionId, bidderId, newBid)
    BS->>DB: BEGIN, SELECT ... FOR UPDATE on the auction row
    BS->>BS: rules: open, not the seller, amount at least price + minimum raise,<br/>same Idempotency-Key returns the first result
    BS->>DB: INSERT bid, UPDATE current price, COMMIT
    BS->>ST: after the commit
    ST-->>Others: /topic/auctions/{id}/price and /bids
    BC-->>Buyer: 201 Created (200 on a retry with the same key,<br/>403 SELLER_CANNOT_BID, 409 AUCTION_CLOSED or BID_TOO_LOW)
```

## Sources

| Diagram | Checked against |
|---|---|
| 1, 2.1 | `infra/aws/cloudfront/README.md`, `infra/beanstalk/README.md`, `infra/beanstalk/docker-compose.yml` |
| 2.2 | `infra/aws/README.md`, `infra/aws/live-auctions-environment.yaml`, `infra/compose.qa.yml` |
| 3 | `.github/workflows/ci-cd.yml` |
| 4, 5.1 | `apps/api/src/main/java/com/liveauctions/api/`, `db/migration/V1` to `V3` |
| 5.2 | `apps/web/src/` |
| 6 | `BidController`, `BiddingService`, `BidRepository.lockAuction`, `StompAuctionEvents` |
