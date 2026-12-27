# GPW-199 — High availability in QA and PROD: API Gateway, load balancer, shared database and broker

| Field | Value |
|---|---|
| Status | Approved (third version, after the reviews of 2026-12-22) |
| Owner | Steven (Tech Lead + Backend) |
| Reviewer | Joel (Scrum Master + DevOps) |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 |
| Jira | GPW-199; story GPW-150 (US-41); carried out by GPW-200 (QA), GPW-201 (PROD), GPW-205 (apps) |
| Requirements | Instructor's requirements 12 (API Gateway), 13 (load balancer) and 17 (high availability) in QA and PROD; part of 11 (the cache database) and the read database of GPW-227 |
| Decision record | [ADR-0006](../architecture/adr/0006-high-availability.md) |

## Context

QA and PROD each run as one Elastic Beanstalk instance (GPW-196): Nginx, the API and PostgreSQL in Docker Compose on one `t3.small`, with an Elastic IP and no load balancer. Requirements 12, 13 and 17 are mandatory in both environments and are not met. The Sprint 4 review ([Recommendations for Sprint 5](../sprints/sprint-4-review.md#recommendations-for-sprint-5)) lists what has to be decided first; this spec decides each point, and ADR-0006 records the options. The instructor's feedback of 2026-12-22 adds CQRS with a read database (GPW-227), a cache in front of the reads (GPW-148) and a limit of 10 requests a minute per host (GPW-226); this spec gives them their place in the infrastructure and their cost. Nothing in the infrastructure or the code changes until the Product Owner approves this spec.

## Domain model (DDD)

- **Bounded contexts:** Realtime (events of every auction), Accounts (sign-in limits), Bidding and Payments (the closing and payment-retry jobs), Catalog (the reads that CQRS moves to the read side).
- **Invariants this task must protect:** an auction closes once and has at most one winner; a winner is charged at most once; every connected buyer sees every accepted bid, whichever instance accepted it; the sign-in and request limits count across the whole environment; the rules of a bid always read the primary database (ADR-0002).
- **Domain events:** `BidAccepted`, `AuctionClosed`, payment status changes. They are now published to every instance, not only the one that produced them.
- **New terms:** *instance* (one copy of the web and API containers behind the load balancer), *event fan-out* (every instance forwards an event to its own STOMP clients), *gateway header* (the secret header that proves a request came through the API Gateway).

## Decisions

### 1. Topology (per environment)

```
Browser, Android, Windows ─HTTPS─> Cloudflare grupo2qa | grupo2prod (Full (strict)) ─HTTPS 443─> ALB ─> instance 1 or 2: Nginx (web, /ws, /health/api) ─> API
                          └HTTPS─> API Gateway HTTP API (stage qa | prod) ─VPC link, HTTPS 443─> ALB /api/* ─> Nginx ─> API
QA web on CloudFront:  /api/* ─HTTPS─> API Gateway (origin path /qa)   /ws* ─HTTPS─> grupo2qa domain ─> ALB
API instances ─> Amazon RDS for PostgreSQL: primary (commands) and read replica (queries, GPW-227)
API instances ─> Amazon ElastiCache for Valkey (one node): event fan-out, counters and read cache
```

- **Load balancer, in a new environment:** the load balancer type can only be chosen when an environment is created, and `LoadBalancerType` defaults to `classic`. The current environments also keep their database on the disk of their instance, which Beanstalk deletes if it replaces that instance. So the current environments are **not changed in place**: a new load balanced environment is created next to each one, `live-auctions-qa-ha` and `live-auctions-prod-ha`, with `EnvironmentType: LoadBalanced` and `LoadBalancerType: application`: one Application Load Balancer and **two instances in two Availability Zones** (min 2, max 2), idle timeout 120 seconds (see the STOMP heartbeats in point 8). The old environment keeps serving until the new one passes its checks and the domain moves (point 6). The deploy jobs (`beanstalk-environment` in `ci-cd.yml`) and the deploy roles get the new environment names in the same change.
- **Health check that reaches the API, and only what an instance needs.** `/health` is a fixed answer of Nginx and stays for the uptime checks. The load balancer checks a new path, **`/health/api`**, which Nginx sends to a health group of the API, **`/actuator/health/lb`**, that includes only `ping` and the primary database (`management.endpoint.health.group.lb.include`). By default Spring Boot adds every Redis connection and every data source to `/actuator/health`, so with Valkey or the read replica down both instances would answer `503`: the load balancer fails open, but the environment turns red and deployments stop. That would contradict point 4 (sign-in works without Valkey) and point 9 (queries fall back to the primary). `SecurityConfiguration`, which today permits only `/actuator/health`, also permits `/actuator/health/lb`. An instance whose API is down or cannot reach the primary answers `503` and leaves the target group. Interval 15 s, 2 checks to leave and 2 to come back.
- **Deployment policy: rolling, one instance at a time** (`DeploymentPolicy: Rolling`, `BatchSizeType: Fixed`, `BatchSize: 1`). Beanstalk updates one instance, waits until it passes the health check and only then updates the other, so a release never stops both. Configuration changes that replace instances use the same rolling rule (`RollingUpdateEnabled`, `MaxBatchSize: 1`, `MinInstancesInService: 1`).
- **API Gateway:** one Amazon API Gateway **HTTP API per environment** (stage `qa` or `prod`), route `ANY /api/{proxy+}`, throttling 50 requests/s and burst 100 as in GPW-113. Its CORS settings stay off, so the API answers the preflight requests itself, as today.
- **Gateway to load balancer:** a private integration through a **VPC link** to the HTTPS listener of the load balancer, with the domain as the server name to verify (`tlsConfig.serverNameToVerify`), so the hop that carries passwords and tokens is encrypted and checked. Parameter mapping of the integration: the path becomes `$request.path` (without the stage), the header `X-Client-Ip` is overwritten with `$context.identity.sourceIp`, and the gateway header `X-Origin-Verify` is set to the secret of the environment. AWS documents the VPC link with internal load balancers; ours is internet-facing, so the first QA step proves it. If it does not work, the integration calls `https://<domain>/api/{proxy}` instead, which is also HTTPS with a verified certificate.
- **Nobody skips the gateway:** the load balancer forwards `/api/*` only when `X-Origin-Verify` has the secret value; any other `/api/*` request gets `403`. The web, `/ws` and `/health*` go straight to the instances.

### 2. Client addresses (option A, corrected)

Option A stays: the domain points to the load balancer, which serves the web and `/ws`, and `/api` goes through the gateway's own address. The first version said the apps already supported this; they do not, and the review showed two gaps in the code:

- `apiBaseUrl()` (`apps/web/src/api/http/httpClient.ts`) ignores `VITE_API_BASE_URL` in the browser and calls `/api` on its own origin. On the domain that is the load balancer, which now answers `403`.
- `brokerUrl()` (`apps/web/src/api/http/realtime.ts`) builds the WebSocket address from the API address. The Android and Windows apps would open `/ws` on the HTTP API, which does not carry WebSockets.

So every build needs two addresses:

| Client | `/api` | `/ws` |
|---|---|---|
| Web on the domain (Beanstalk image) | Gateway address, from a new build variable `VITE_WEB_API_BASE_URL` | Its own origin, as today |
| Web on CloudFront (QA, S3) | Its own origin: CloudFront sends `/api/*` to the gateway | Its own origin: CloudFront sends `/ws*` to the domain |
| Android and Windows apps | Gateway address (`VITE_API_BASE_URL`) | The domain, from a new build variable `VITE_WS_BASE_URL` |
| Local (Vite, Compose) | Its own origin | Its own origin |

Changes for **GPW-205** (Jhon), which this spec corrects:

1. `apiBaseUrl()` uses `VITE_WEB_API_BASE_URL` in the browser when the build sets it; empty keeps the same origin.
2. `brokerUrl()` uses `VITE_WS_BASE_URL` when it is set; empty keeps today's rule. Both with unit tests.
3. **Both Content-Security-Policies change.** The browser applies the Nginx header and the `<meta>` tag that `vite.config.ts` writes from `src/csp.ts` in every build, the web image included, so a change to only one of them blocks the calls:
   - `appContentSecurityPolicy()` takes the API address and the WebSocket address. The web build for the domain passes `VITE_WEB_API_BASE_URL`, so its tag allows the gateway; the app builds pass `VITE_API_BASE_URL` and `VITE_WS_BASE_URL`, so their tag allows the gateway and `wss://` to the domain. `vite.config.ts` reads the three variables.
   - `apps/web/nginx.conf` adds `https://*.execute-api.us-east-1.amazonaws.com` to `connect-src`. `csp.test.ts`, which requires the tag and the header to match, is updated with both cases.
   - `apps/web/Dockerfile` passes each variable by name to `npm run build`, so it gets `ARG VITE_WEB_API_BASE_URL=` and `ARG VITE_WS_BASE_URL=` and passes them in the `RUN` line; otherwise the image build never sees them.
   - The CloudFront response headers policy does not change, because there the web calls its own origin.
4. New Actions variables per environment (`VITE_WEB_API_BASE_URL_QA`, `VITE_WS_BASE_URL_QA` and the same for PROD), read by `scripts/api-build-config.sh`; `docs/ci-cd/README.md` lists them.
5. The API's `APP_CORS_ALLOWED_ORIGINS` has the domain of the environment (GPW-202) and the app origins it already has.

### 3. Current users of the Elastic IP

The Elastic IPs go away when the old single instance environments are terminated, so each user moves first:

| User | Today | After |
|---|---|---|
| QA CloudFront distribution `E1GDJOQNXKQWI5`, `/api/*` | Origin `beanstalk-api`: the QA Elastic IP, HTTP 80 | New origin: the QA gateway address, HTTPS, origin path `/qa`. The function `live-auctions-api-same-origin` stays. The old origin stays in the distribution for one release, as GPW-138 did, to go back quickly |
| QA CloudFront, `/ws*` | Same Elastic IP origin | New origin: `grupo2qa.programacionwebuce.net`, HTTPS. A certificate for the load balancer's own AWS name does not exist, so the domain is the HTTPS name that works |
| Stripe test webhook of QA | `https://d3c4b42o70et93.cloudfront.net/api/webhooks/stripe` | Same URL; it now reaches the API through CloudFront and the gateway. The gateway passes the body unchanged, so the signature still verifies. Checked with one test charge in the QA checklist |
| `deploy-api-beanstalk.yml`: `curl http://$cname/health`, `/api/auctions` and the summary line | `$cname` is the Elastic IP | `$cname` becomes the load balancer: `/api/auctions` there gets `403` by design. The job checks `https://<domain>/health/api` and `<gateway>/api/auctions`, from two new repository variables (`APP_DOMAIN_QA`, `API_GATEWAY_URL_QA` and the PROD pair), and writes the domain in the summary |
| `deploy-web-s3.yml`: `curl $PUBLIC_URL/` and `$PUBLIC_URL/api/auctions` | Through CloudFront to the Elastic IP | No change; it now proves the path CloudFront → gateway |
| Android and Windows QA builds | `VITE_API_BASE_URL_QA` = CloudFront | Gateway address, and `VITE_WS_BASE_URL_QA` = the domain |
| README, `infra/beanstalk/README.md`, Postman, the instructor's workbook | IP and CloudFront | The domains (GPW-202). The Postman QA environment keeps CloudFront (#168), which still works |

### 4. What breaks with two instances

| Today | Decision |
|---|---|
| Each instance runs its own PostgreSQL container | **Amazon RDS for PostgreSQL 17**, one `db.t4g.micro` primary per environment, 20 GiB gp3, automatic backups 7 days, in a security group that accepts port 5432 only from the instances of the same environment. PROD is **Multi-AZ during the grading** if the credit check allows it (about USD 6 for 13 days); otherwise Single-AZ stays as an accepted risk. The local database leaves through the profiles of point 6, not by deleting it from the shared bundle. Because both instances share one database during a rolling deployment, **every migration must also work with the previous version of the API**: add first, remove in a later release |
| In-memory STOMP broker (`enableSimpleBroker`) | **Event fan-out through Valkey pub/sub.** `StompAuctionEvents` publishes each event, after commit, to a Valkey channel; every instance subscribes and sends it to its own STOMP clients through the in-memory broker. A WebSocket stays on the instance that accepted it, so no sticky sessions are needed. A STOMP broker relay (Amazon MQ) was rejected for cost and setup (ADR-0006) |
| Sign-in limits in memory (`InMemoryLoginAttempts`, `SignInLimitPerClient`) | **Counters in Valkey**, with a key per e-mail and per client IP and a 15-minute expiry (`INCR` + `EXPIRE`). If Valkey is down, sign-in keeps working with the in-memory counters and logs a warning. The request limit of GPW-226 uses the same counters (point 9) |
| Closing job on every instance | **No lock needed.** `ClosingService.closeLocked` reads the auction again under `SELECT ... FOR UPDATE`, and only the transaction that closes it charges the winner. An integration test with two concurrent closers on PostgreSQL proves it |
| Payment-retry job on every instance | **No lock in this change.** The first version asked for ShedLock because of Stripe's `409`; that reason was wrong. Two instances that send the same attempt use the same idempotency key, Stripe charges once, and the `409` of the second send is already retryable (`StripePaymentProvider.failure`, `StripeFailureTest`), so its next retry reads the result Stripe stored. A test with two retry jobs on the same attempt goes in the test plan; ShedLock is reconsidered only if that test fails |
| Each environment has an Elastic IP | The load balancer replaces it, after every user of point 3 has moved. The domains become the only official address first (GPW-202) |

**Client IP behind the gateway.** The gateway sends a load balancer request from AWS addresses, so the address Tomcat sees is never the client. The gateway writes the client's own address in `X-Client-Ip` (overwriting anything the client sent), and the API reads that header **only** when the request carries the valid gateway header; otherwise it uses the address of the connection. This replaces the first version's rule based on `X-Forwarded-For`, which a client can fill. A whole classroom behind one public IP counts as one host: point 9 says how the demo avoids blocking it.

### 5. HTTPS

HTTPS is now in scope, because GPW-200 (step 5) and GPW-121 need it and the gateway hop carries passwords and tokens.

1. **Certificates:** one public certificate in AWS Certificate Manager per environment, for `grupo2qa.programacionwebuce.net` or `grupo2prod.programacionwebuce.net`, validated by DNS. ACM public certificates cost nothing and renew on their own while the validation record exists.
2. **One request to the instructor per environment**, with everything his Cloudflare account needs at once: the validation `CNAME` (DNS only, not proxied), the new target of the domain (the load balancer's name, proxied), and a **Configuration Rule** that sets SSL to *Full (strict)* only for our hostname, so the rest of his zone stays as it is.
3. **Load balancer:** HTTPS listener on 443 with that certificate. The HTTP listener on 80 redirects to HTTPS only after the rule of step 2 is active; with *Flexible* the redirect would loop.
4. **Gateway hop:** HTTPS through the VPC link, with the domain verified (point 1).
5. **HSTS:** Nginx sends `Strict-Transport-Security` only when the load balancer says the request came over HTTPS (`X-Forwarded-Proto: https`), which closes GPW-121 for the environments with a load balancer. The Let's Encrypt container of #162 is not needed there; Joel decides whether #162 closes or stays for the single-instance fallback.
6. **After HTTPS:** the web is a secure context again (`crypto.subtle`, installable PWA), and Swagger UI can be turned on in PROD behind its login (GPW-167, GPW-201).

### 6. PROD stays safe while QA changes

QA and PROD share one bundle, `infra/beanstalk/docker-compose.yml`, which today always starts the `db` container and has the host `db` written in `SPRING_DATASOURCE_URL`. So:

1. The `db` service moves to a Compose profile, `local-db`, and the API takes `SPRING_DATASOURCE_URL: ${SPRING_DATASOURCE_URL:-jdbc:postgresql://db:5432/${POSTGRES_DB}}` with `depends_on.db.required: false`. An environment property `COMPOSE_PROFILES=local-db` keeps the local database running.
2. **Both current environments, QA and PROD, set `COMPOSE_PROFILES=local-db` before the bundle with profiles is deployed to them**, so each keeps its container and its data. The new load balanced environments do not set it, because they use RDS. The CI job "Beanstalk bundle - safe defaults" also checks that the bundle with the property still starts the `db` service, and the first QA deployment proves that Beanstalk passes the property to Compose before PROD receives the bundle.
3. **A backup before every change of an environment**, with the backups of GPW-92 (#211): `backup-database.sh` sends a checked `pg_dump` to the private S3 bucket of the environment, and `restore-backup.sh` proves the newest copy restores. Before each change the team runs it once by hand and records the file name and size; no change starts without it. That script reads the `db` container, so after the move to RDS it dumps the RDS primary instead, with the address and credentials of `SPRING_DATASOURCE_URL` (one change in GPW-200), and the RDS automatic backups (7 days) and a manual snapshot before each change are added.
4. **Migration and going back:** in an announced window when nobody uses the environment, a `pg_dump` of its container is restored into RDS, Flyway validates the schema, and the row count of every table is compared. The new environment is tested on its own address, and only then the domain and the CloudFront origins move to it. The old environment and its volume stay until the release checklist passes. **Going back** is pointing the domain and the origins to the old environment again. Writes made in the new environment after the move are copied back the same way: backup of the old container, `pg_dump` of RDS, `pg_restore --clean` into the old container, row counts compared. Then the old environment is terminated.
5. **Checkpoint:** if QA does not pass the release checklist on 31/12, PROD stays as it is and the review reports it.

### 7. Keep QA and PROD apart

One load balancer, API Gateway, VPC link, RDS primary and replica, Valkey node, certificate, secrets and deploy role per environment. Security groups reference each other only inside an environment (load balancer → instances → RDS and Valkey; the VPC link → load balancer), so a QA instance cannot reach the PROD database or node. Same AWS account and default VPC, as the instructor allowed.

### 8. STOMP connections through the load balancer

The client already sends and expects heartbeats every 10 seconds. The server's simple broker sends one every 10 seconds too, and expects one from the client every 60 (`setHeartbeatValue(10000, 60000)` with a task scheduler): a browser may slow the timers of a background tab to one a minute, and the server disconnects a client after three silent intervals. Also, the load balancer's idle timeout is 120 seconds, so a quiet room is not disconnected. A disconnected client reconnects after 5 seconds and reloads what it missed (GPW-78).

### 9. CQRS read database, read cache and request limit

The instructor's feedback of 2026-12-22 (Joel's comment on this task):

- **Read database (GPW-227):** one **RDS read replica** `db.t4g.micro` per environment, from the same primary. ADR-0007 (GPW-227) decides how the code uses it; this spec reserves it in the infrastructure and the budget. Queries (list, detail, bid history) read the replica, commands and the rules of a bid read the primary. If the replica stops, queries fall back to the primary and bidding is not affected. It is turned on after the GPW-227 code is in QA (about 29/12) and in PROD with the rest on 02/01.
- **Read cache (GPW-148):** the same Valkey node, with its own key prefix and a short time to live, cleared when an auction is published, receives a bid or closes. The 0.5 GiB of `cache.t4g.micro` is enough for the catalogue, the counters and the channel.
- **10 requests a minute per host (GPW-226):** counted in the API with the Valkey counters, per `X-Client-Ip` and group of endpoints, answering `429` with `Retry-After`. The gateway's throttling (50/s, burst 100) is one limit for the whole stage, not per client: HTTP APIs have no per-client limits. So both live together: the gateway protects the instances from a flood, the API applies the per-host rule. With its CORS settings off, the gateway's own `429` probably has no CORS headers, so the web on the domain would see a network error instead of a `429`; the QA checklist checks it before the web relies on treating both the same way. Through CloudFront, `$context.identity.sourceIp` is a CloudFront server, not the user, so several QA users share one limit: the same known limit that #198 (GPW-226) accepts for the QA CloudFront path. The limits are configuration values, so the Postman runs in CI and the classroom demo use higher ones, set in GPW-226.

### 10. Cost (us-east-1, on demand, 730 hours a month)

| Item per environment | USD a month |
|---|---|
| 2 × EC2 `t3.small` (USD 0.0208/h) with public IPv4 (USD 0.005/h) and 8 GiB disk | 39.0 |
| Application Load Balancer (USD 0.0225/h, about 1 LCU-hour a day at our traffic) and its 2 public IPv4 | 24.0 |
| RDS primary `db.t4g.micro` (USD 0.016/h) and 20 GiB gp3 | 14.0 |
| RDS read replica `db.t4g.micro` and 20 GiB gp3 (GPW-227) | 14.0 |
| ElastiCache for Valkey `cache.t4g.micro` (USD 0.0128/h) | 9.4 |
| API Gateway HTTP API (USD 1 per million requests); the VPC link price is checked before QA | under 0.5 |
| ACM certificate | 0 |
| **Total per environment** | **about 101** (today about 20) |
| PROD Multi-AZ primary during the grading | about 14 a month more |

A full month of both is about USD 201 against a credit balance of USD 158.53, so it does not fit. **The plan uses only the dates the course needs** (grading assumed on 15/01; Julián confirms it with the instructor):

| Period | What runs | USD |
|---|---|---|
| 22/12 to 29/12 (QA) and 22/12 to 04/01 (PROD) | Single instance, as today (USD 0.65 a day each), including two days next to the new environment until its checks pass | 13.0 |
| 27/12 to 15/01 | QA highly available, without replica | 54.2 |
| 29/12 to 15/01 | QA read replica | 7.8 |
| 02/01 to 15/01 | PROD highly available, with replica and Multi-AZ primary | 49.0 |
| | **Total from today** | **about 124** |

The balance Jhon read in the console on 2026-12-22 is **USD 158.53, valid until 2027-04-22**. With about USD 124 planned, about **USD 34** stay as margin, roughly **5 more days** of both environments. If the balance on the day of the first QA change leaves a margin under USD 20, the team stops and asks the Product Owner, who shortens the PROD dates before cutting the tests in QA. **Gate:** before any QA change, Jhon confirms the credit balance on that day, the account plan and its expiry date (Julián's answer of 2026-12-22). On the AWS free plan the account closes when the credits run out or six months after it opened, so if the account is on that plan the team upgrades it to a paid plan before the balance reaches zero or the date arrives, or scales down first (point 11); if the balance is lower, the read replicas and Multi-AZ are the first to go, then QA's second instance after the checklist. AWS Budgets alerts at USD 50, 120 and 150.

### 11. After the grading: back to one instance, with the data

Leaving min 1 is not an option: the load balancer, RDS and Valkey would still cost about USD 67 a month per environment (USD 81 with the read replica). Julián approved scaling both down after the grading. A script, `infra/beanstalk/scale-down.sh <qa|prod>` (GPW-200 and GPW-201), with a dry run first:

1. Backup as in point 6.3, and an RDS snapshot.
2. A new *single instance* environment is created with `COMPOSE_PROFILES=local-db` (or the old one is kept, if it still exists), and the dump is restored into its container; the row counts are compared. The domain moves to it, and the load balanced environment is terminated, which removes its load balancer and instances.
3. Delete the API Gateway, the VPC link, the Valkey node, the read replica and the RDS primary (its final snapshot is deleted once the restored data is checked).
4. The new Elastic IP is the target of the domain: one request to the instructor, with the same rule of *Flexible* or a certificate on the instance (#162).

Cost after it: about USD 20 a month per environment, as today, or nothing if the team terminates the environment after keeping the dump.

### 12. Order

1. This spec and ADR-0006 approved. Jhon's credit gate passed.
2. Code, one pull request each to `dev`: Valkey event fan-out, Valkey counters, client IP from the gateway header, STOMP heartbeats, `/health/api` and an `X-Instance` response header in Nginx, Compose profiles; the apps' addresses (GPW-205).
3. QA and PROD get `COMPOSE_PROFILES=local-db`; backup of QA.
4. QA (GPW-200): RDS and Valkey, the new environment `live-auctions-qa-ha` (Application Load Balancer, rolling policy) next to `live-auctions-api-qa`, data migration, certificate and the instructor's request, VPC link and gateway, listener rule, CloudFront origins, web and app builds with the new addresses, deploy jobs and checks with the new names and variables. `live-auctions-api-qa` is terminated after the checklist.
5. Release checklist in QA on 31/12, including stopping one instance and one test charge with the webhook. If it fails, PROD stays as it is (point 6.5).
6. PROD the same way from 02/01 (GPW-201), after its backup, with `live-auctions-prod-ha` next to `live-auctions-prod`.
7. After the grading: point 11.

## Acceptance criteria

1. **Given** a buyer connected to instance 1 and a bid accepted by instance 2, **when** the bid commits, **then** the buyer sees the new price within 2 seconds without reloading.
2. **Given** both instances run the closing and the payment-retry jobs, **when** an auction is due or an attempt is retried, **then** it closes once, with one winner, and Stripe charges once.
3. **Given** five failed sign-ins for one e-mail spread over both instances, **when** a sixth arrives on either instance, **then** it is blocked.
4. **Given** one instance stopped, **when** a buyer signs in, bids and an auction closes and is charged, **then** everything works through the domain and the gateway.
5. **Given** the API container of one instance stopped while Nginx runs, **then** the load balancer stops sending traffic to that instance within a minute.
6. **Given** a release deployed while a buyer is connected, **then** at least one instance serves during the whole deployment.
7. **Given** a request to `/api/*` on the load balancer without the gateway header, **then** it gets `403`; **given** a client that sends its own `X-Client-Ip`, **then** the API sees the address the gateway wrote.
8. **Given** the domain of each environment, **then** it answers over HTTPS with a valid certificate, HTTP redirects to HTTPS, `Strict-Transport-Security` is sent, and the gateway-to-load-balancer hop uses HTTPS.
9. **Given** the web on the domain, the web on CloudFront, Android and Windows, **then** each signs in, bids and receives live prices, with no CSP or CORS error.
10. **Given** the QA change, **then** the Stripe webhook of QA still verifies and the deploy jobs check the new addresses.
11. **Given** the bundle with profiles deployed to PROD before its migration, **then** PROD keeps its local database and data.
12. **Given** any change to an environment, **then** a checked backup of its database exists from before the change.
13. **Given** a QA instance, **when** it tries to reach the PROD database or Valkey node, **then** the connection is refused.
14. **Given** the scale-down script run on an environment, **then** it serves from one instance with the same row counts, and no load balancer, gateway, RDS or Valkey of that environment is left.
15. **Given** Valkey and the read replica stopped, **when** the load balancer checks `/health/api`, **then** both instances answer `200` and the environment stays healthy; **given** the primary database stopped, **then** they answer `503`.
16. **Given** the web build for the domain and the Android and Windows builds, **then** the `<meta>` policy and the Nginx header both allow the gateway, and the app builds allow `wss://` to the domain.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Test with two application contexts on one Valkey (Testcontainers); manual check in QA with two browsers on different instances (`X-Instance` response header from Nginx) | Integration, manual |
| 2 | Two threads calling `closeDueAuctions` on the same due auction against PostgreSQL (Testcontainers); two retry jobs on the same attempt with a fake provider that answers `409` to the second | Integration |
| 3 | Counter tests against Valkey (Testcontainers); manual check in QA | Integration, manual |
| 4, 5, 6 | Release checklist in QA: stop one instance from the console; `docker stop` the API on one instance; deploy during a session with two browsers | Manual |
| 7, 13 | `curl` to the load balancer without the header and with a forged `X-Client-Ip`; `nc` from a QA instance to the PROD endpoints | Manual |
| 8 | `curl -I http://` and `https://` on each domain; SSL Labs; the VPC link integration settings | Manual |
| 9, 10 | Release checklist items 3.1, 5.x and 6.1 through the new addresses; one test charge in QA | Manual |
| 11 | CI job "Beanstalk bundle - safe defaults" with and without `COMPOSE_PROFILES`; PROD row counts before and after the deployment | CI, manual |
| 12, 14 | The run record of each change lists the backup file; scale-down dry run and real run in QA with row counts | Manual |
| 15 | Integration test of `/actuator/health/lb` with Valkey and the replica stopped (Testcontainers); in QA, Valkey's security group closed for a few minutes while the environment health is watched in the console | Integration, manual |
| 16 | `csp.test.ts` with the web and app variables; the browser console on each client in the QA checklist | Unit, manual |

## Out of scope

- The code of CQRS (GPW-227), the read cache (GPW-148), the request limit (GPW-226) and the document database (GPW-149). This spec gives them their infrastructure and cost. Requirement 11 asks for four databases; with this change there are the primary, the read replica and the cache, and the document database is GPW-149, which must say where MongoDB runs without breaking these costs.
- A WAF in front of the gateway or the load balancer.
- Separate AWS accounts or VPCs (the instructor said one account is enough).

## Answers of the Product Owner (2026-12-22)

1. Both environments may be scaled down after the grading, following point 11. Julián confirms the grading date with the instructor.
2. Before any QA change, Jhon confirms the credit balance, the account plan and its expiry date. It is a gate (point 10).
