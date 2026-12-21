# GPW-199 — High availability in QA and PROD: API Gateway, load balancer, shared database and broker

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven (Tech Lead + Backend) |
| Reviewer | Joel (Scrum Master + DevOps) |
| Approved by (Product Owner) and date | |
| Jira | GPW-199; story GPW-150 (US-41) |
| Requirements | Instructor's requirements 11 (cache database), 12 (API Gateway), 13 (load balancer) and 17 (high availability), in QA and PROD |
| Decision record | [ADR-0006](../architecture/adr/0006-high-availability.md) |

## Context

QA and PROD each run as one Elastic Beanstalk instance (GPW-196): Nginx, the API and PostgreSQL in Docker Compose on one `t3.small`, with an Elastic IP and no load balancer. Requirements 12, 13 and 17 are mandatory in both environments and are not met. The Sprint 4 review ([Recommendations for Sprint 5](../sprints/sprint-4-review.md#recommendations-for-sprint-5)) lists what has to be decided first; this spec decides each point, and ADR-0006 records the options. Nothing in the infrastructure or the code changes until the Product Owner approves this spec.

## Domain model (DDD)

- **Bounded contexts:** Realtime (events of every auction), Accounts (sign-in limits), Bidding and Payments (the closing and payment-retry jobs).
- **Invariants this task must protect:** an auction closes once and has at most one winner; a winner is charged at most once; every connected buyer sees every accepted bid, whichever instance accepted it; the sign-in limits (5 failures per e-mail, 20 per client IP, 15 minutes) count across the whole environment.
- **Domain events:** `BidAccepted`, `AuctionClosed`, payment status changes. They are now published to every instance, not only the one that produced them.
- **New terms:** *instance* (one copy of the web and API containers behind the load balancer), *event fan-out* (every instance forwards an event to its own STOMP clients).

## Decisions

### 1. Topology (per environment)

```
Browser and apps ──HTTPS──> Cloudflare (grupo2qa / grupo2prod) ──> ALB ──> instance 1 or 2: Nginx (web, /ws) ─> API
                   └─HTTPS─> API Gateway (HTTP API, stage qa|prod) ──> ALB /api/* ──> Nginx ─> API
API instances ──> Amazon RDS for PostgreSQL (one per environment)
API instances ──> Amazon ElastiCache for Valkey (one node per environment): event fan-out and counters
```

- **Load balancer:** each Beanstalk environment changes from *single instance* to *load balanced*: one Application Load Balancer, **two instances in two Availability Zones** (min 2, max 2), health check on `/health`.
- **API Gateway:** one Amazon API Gateway **HTTP API per environment** (stage `qa` or `prod`), route `ANY /api/{proxy+}` to the load balancer, throttling 50 requests/s and burst 100 as in GPW-113.
- **No HTTP-to-HTTPS redirect on the load balancer** while Cloudflare is in *Flexible* mode (redirect loop). HTTPS between Cloudflare and AWS (ACM certificate, *Full (strict)*) is out of scope.

### 2. `/ws`: option A

The domain points to the load balancer, which serves the web and `/ws`. The web and the apps call `/api` on the API Gateway's own address (`https://<id>.execute-api.us-east-1.amazonaws.com/<stage>`).

Reasons: it needs no new subdomain from the instructor, only the change of target of the existing records; the apps already support a separate API address (`VITE_API_BASE_URL`); API Gateway HTTP APIs do not carry WebSockets anyway. Consequences: the domain must be in `APP_CORS_ALLOWED_ORIGINS`, and the gateway address in the Content-Security-Policy `connect-src` of each build.

So that nobody skips the gateway, the gateway adds a header `X-Origin-Verify` with a secret value (an environment property, never in Git), and an ALB listener rule answers `403` to `/api/*` without it. `/ws` and the web keep going straight to the load balancer.

### 3. What breaks with two instances

Every row of the Sprint 4 review, with its decision:

| Today | Decision |
|---|---|
| Each instance runs its own PostgreSQL container | **Amazon RDS for PostgreSQL 17**, one `db.t4g.micro` per environment, Single-AZ, 20 GiB gp3, automatic backups 7 days, in a security group that accepts port 5432 only from the instances of the same environment. The `db` service leaves `infra/beanstalk/docker-compose.yml`. QA and PROD data move with `pg_dump` / `pg_restore` in a maintenance window. |
| In-memory STOMP broker (`enableSimpleBroker`) | **Event fan-out through Valkey pub/sub.** `StompAuctionEvents` publishes each event, after commit, to a Valkey channel; every instance subscribes and sends it to its own STOMP clients through the in-memory broker. A WebSocket stays on the instance that accepted it, so no sticky sessions are needed. A STOMP broker relay (Amazon MQ) was rejected for cost and setup (ADR-0006). |
| Sign-in limits in memory (`InMemoryLoginAttempts`, `SignInLimitPerClient`) | **Counters in Valkey** with a key per e-mail and per IP and a 15-minute expiry (`INCR` + `EXPIRE`). This is also the cache database of requirement 11. If Valkey is down, sign-in keeps working with the in-memory counters and logs a warning. |
| Closing and payment-retry jobs on every instance | **Closing:** no lock needed. `ClosingService.closeLocked` reads the auction again under `SELECT ... FOR UPDATE` and only the transaction that closes it charges the winner; an integration test with two concurrent closers on PostgreSQL proves it. **Payment retry:** a job lock with **ShedLock (JDBC, table `shedlock`)**, because `findUnsent` takes no lock and two instances could send the same attempt at the same moment; Stripe's idempotency key avoids a double charge, but its answer to a concurrent request with the same key would be stored as a permanent send error. |
| Each environment has an Elastic IP | The load balancer replaces it. The domains become the only official address (README, apps, instructor's workbook) **before** the change, and the instructor changes the target of each record to the load balancer. |

**Client IP behind the gateway.** Tomcat reads `X-Forwarded-For` only from private proxies, and the API Gateway calls the load balancer from public addresses. The per-IP limit would then count every client as the gateway. The API takes the client IP from the gateway's `X-Forwarded-For` only on requests that carry the valid `X-Origin-Verify` header.

### 4. Keep QA and PROD apart

One load balancer, API Gateway, RDS database, Valkey node, secrets and deploy role per environment. Security groups reference each other only inside an environment (ALB → instances → RDS and Valkey), so a QA instance cannot reach the PROD database or node. Same AWS account and default VPC, as the instructor allowed.

### 5. Cost (us-east-1, on demand, 730 hours a month)

| Item per environment | USD a month |
|---|---|
| 2 × EC2 `t3.small` (USD 0.0208/h) with public IPv4 (USD 0.005/h) and 8 GiB disk | 39.0 |
| Application Load Balancer (USD 0.0225/h, about 1 LCU-hour a day at our traffic) and its 2 public IPv4 | 24.0 |
| RDS `db.t4g.micro` (USD 0.016/h) and 20 GiB gp3 | 14.0 |
| ElastiCache for Valkey `cache.t4g.micro` (USD 0.0128/h) | 9.4 |
| API Gateway HTTP API (USD 1 per million requests) | under 0.1 |
| **Total per environment** | **about 86.5** (today about 20) |

Both environments for a full month: about USD 173, against USD 180 of credits at the start of GPW-196, of which about USD 10 were spent by 2026-12-21 (estimate: two environments at USD 0.65 a day since 15/12; open question 2). **A full month of both does not fit, so the plan uses only the dates the course needs:** QA highly available from about 26/12, PROD from 02/01, both until the instructor's grading, about USD 60 for QA and USD 40 for PROD until 15/01. After the grading each environment goes back to one instance (min 1) or is stopped. The AWS Budgets alert of USD 50 stays, with a second alert at USD 120. Two instances in QA are kept because the requirements mark both environments and the checklist of 31/12 must prove the failover in QA before PROD.

### 6. Order

1. This spec and ADR-0006 approved.
2. Code (one PR each, to `dev`): Valkey event fan-out, Valkey counters, ShedLock and the two-closer test, client IP from the gateway, RDS-ready configuration (`SPRING_DATASOURCE_URL` already comes from the environment).
3. QA: RDS and Valkey, data migration, environment to load balanced, API Gateway, listener rule, web build with the gateway address, CORS with the domain, instructor changes the `grupo2qa` record.
4. Release checklist in QA, including stopping one instance.
5. PROD the same way only after QA passes, then the instructor changes `grupo2prod`.

## Acceptance criteria

1. **Given** a buyer connected to instance 1 and a bid accepted by instance 2, **when** the bid commits, **then** the buyer sees the new price within 2 seconds without reloading.
2. **Given** both instances run the closing job, **when** an auction is due, **then** it closes once, with one winner and at most one payment attempt.
3. **Given** five failed sign-ins for one e-mail spread over both instances, **when** a sixth arrives on either instance, **then** it is blocked.
4. **Given** one instance is stopped, **when** a buyer signs in, bids and an auction closes and is charged, **then** everything works through the domain and the gateway.
5. **Given** a request to `/api/*` on the load balancer without the gateway header, **then** it gets `403`.
6. **Given** a QA instance, **when** it tries to reach the PROD database or Valkey node, **then** the connection is refused.
7. **Given** the domain of each environment, **then** sign-in and bids work with it as origin (CORS) and the web reaches the gateway (CSP).

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Test with two application contexts on one Valkey (Testcontainers); manual check in QA with two browsers on different instances (`X-Instance` response header from Nginx) | Integration, manual |
| 2 | Two threads calling `closeDueAuctions` on the same due auction against PostgreSQL (Testcontainers); ShedLock test for the retry job | Integration |
| 3 | Counter tests against Valkey (Testcontainers); manual check in QA | Integration, manual |
| 4 | Release checklist in QA with one instance stopped from the Beanstalk console; item 2.3 stops being *n/a* | Manual |
| 5, 6 | `curl` to the load balancer without the header; `nc` from a QA instance to the PROD endpoints | Manual |
| 7 | Release checklist items 3.1 and 6.1 through the domains | Manual |

## Out of scope

- HTTPS between Cloudflare and AWS (ACM certificate and *Full (strict)*), and Multi-AZ RDS.
- A WAF in front of the gateway or the load balancer.
- Separate AWS accounts or VPCs (the instructor said one account is enough).

## Open questions for the Product Owner

1. Is turning both environments back to one instance after the instructor's grading acceptable, or must they stay highly available longer (then the credits do not last)?
2. Can Jhon, as account owner, confirm the credit balance in Billing before the QA change?
