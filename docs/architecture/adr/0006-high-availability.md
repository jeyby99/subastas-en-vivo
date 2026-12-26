# ADR-0006: High availability with a load balancer, API Gateway, RDS and Valkey

- **Jira:** GPW-199 (spec: [`GPW-199-high-availability.md`](../../specs/GPW-199-high-availability.md)), story GPW-150
- **Status:** Accepted. Approved by Julián Guevara (Product Owner) on 2026-12-24, after the reviews of 2026-12-22.
- **Date:** 2026-12-21, revised 2026-12-22 and 2026-12-23

## Context

The instructor's requirements 12 (API Gateway), 13 (load balancer) and 17 (high availability) are mandatory in QA and PROD. Since GPW-196 each environment is one Elastic Beanstalk instance with Nginx, the API and PostgreSQL in Docker Compose, and an Elastic IP. The feedback of 2026-12-22 adds CQRS with a read database (GPW-227), a cache in front of the reads (GPW-148) and a limit of 10 requests a minute per host (GPW-226).

The code assumes one instance in four places (Sprint 4 review, point 5): the database is a container on the instance, the STOMP broker is in memory, the sign-in limits count in memory, and the scheduled jobs run on every instance. The clients also assume one origin: in the browser `apiBaseUrl()` always calls `/api` on the page's own origin, and `brokerUrl()` derives the WebSocket address from the API address. The domains `grupo2qa` and `grupo2prod` are in the instructor's Cloudflare account, one target each, in *Flexible* SSL mode. Amazon API Gateway HTTP APIs do not carry WebSockets. The QA CloudFront distribution, the QA Stripe webhook and the deploy checks use the Elastic IPs. QA and PROD share one Beanstalk bundle. The account has free-plan credits, not a budget for a production system.

## Options

### Where `/ws` goes

| | A. Domain to the load balancer; `/api` on the gateway's own address | B. Domain to the gateway; `/ws` on new `-ws` subdomains |
|---|---|---|
| Request to the instructor | Change the target of the two records (with the certificate records and the SSL rule of HTTPS) | Two new subdomains and their targets, plus the same HTTPS records |
| Web app changes | `apiBaseUrl()` must call the gateway's address from the browser (new build variable); CSP `connect-src` adds the gateway | `brokerUrl()` must use the `-ws` subdomain; CSP adds it |
| Android and Windows changes | A separate WebSocket address (the domain), because today the apps build `/ws` from the gateway's address | A separate WebSocket address (the `-ws` subdomain), the same code change |
| Risk | The `execute-api` address is less readable | Depends on the instructor's time for new records |

The first version said option A needed no new client code; that was wrong. Both options need two addresses in the clients; A keeps the request to the instructor smaller.

### How every instance sees every event

| | Valkey pub/sub fan-out | STOMP broker relay (Amazon MQ for RabbitMQ) | Sticky sessions only |
|---|---|---|---|
| Correct with two instances | Yes | Yes | No: a bid accepted on instance B never reaches buyers on A |
| Cost a month | About USD 9 (one `cache.t4g.micro` node, also the read cache of GPW-148) | About USD 25 for the smallest broker (`mq.t3.micro`, meant for evaluation), and a cache would still be needed | None |
| Code | A publisher after commit and a listener per instance | Change the broker configuration only | None |

### Shared counters and jobs

- **Sign-in and request counters:** in Valkey (chosen), in PostgreSQL (a write per request on the main database), or left per instance (doubles an attacker's tries).
- **Closing job:** the existing row lock (chosen, proven by a test), or a job lock.
- **Payment-retry job:** nothing new (chosen: the `409` of a concurrent send with the same idempotency key is already retryable, and Stripe charges once), ShedLock on JDBC (the first version's choice, based on a wrong reading of that `409`), or `FOR UPDATE SKIP LOCKED` around the send (keeps a transaction open during a network call to Stripe).

### Client IP behind the gateway

`X-Forwarded-For` from the gateway (the first version; a client can fill it), or a header that the gateway overwrites with `$context.identity.sourceIp` and the API trusts only with the gateway header (chosen).

### Gateway to load balancer

Public HTTP integration (the first version; passwords and tokens in clear between AWS and the load balancer), a VPC link to the HTTPS listener with the domain verified (chosen), or a public HTTPS integration through the domain (fallback if the VPC link does not attach to our internet-facing load balancer).

### Database

Amazon RDS for PostgreSQL `db.t4g.micro` with a read replica (chosen; Multi-AZ primary in PROD during the grading if the credits allow it), RDS Multi-AZ everywhere (twice the price of the primary), or one instance keeping the database container (the second instance would have no data).

### How each environment becomes load balanced

Change the current environment in place (the load balancer type can only be chosen when an environment is created and defaults to `classic`, and the database volume on the instance's disk is lost if Beanstalk replaces the instance), or create a new load balanced environment with an Application Load Balancer next to the current one, move the domain after its checks, and terminate the old one after the checklist (chosen: going back is pointing the domain to the old environment).

### Health check of the load balancer

The default `/actuator/health` (includes Valkey and the read replica, so one of them down marks both instances unhealthy and stops deployments), or a health group with only `ping` and the primary database (chosen).

### After the grading

Leave the environments with min 1 (about USD 67 a month each for a load balancer, RDS and Valkey nobody uses), or go back to one instance with the data restored and delete the managed services (chosen).

## Decision

1. **New load balanced Beanstalk environments** (`live-auctions-qa-ha`, `live-auctions-prod-ha`) next to the current ones: an Application Load Balancer and two `t3.small` instances in two Availability Zones per environment; health check on `/health/api`, which reaches a health group of the API with only the primary database; rolling deployments one instance at a time; idle timeout 120 seconds with STOMP heartbeats.
2. **Amazon API Gateway HTTP API per environment** in front of `/api/*`, throttling 50/100, through a VPC link to the load balancer's HTTPS listener. The gateway writes `X-Client-Ip` and the secret `X-Origin-Verify` header; the load balancer answers `403` to `/api/*` without it.
3. **Option A for `/ws`:** the domain points to the load balancer; the web on the domain and the apps call the gateway for `/api`, and the apps call the domain for `/ws` (GPW-205). The QA CloudFront distribution sends `/api/*` to the gateway and `/ws*` to the domain.
4. **HTTPS end to end:** an ACM certificate on the load balancer per domain, Cloudflare *Full (strict)* for our two hostnames through a Configuration Rule, HTTP to HTTPS redirect after it, HSTS.
5. **Amazon RDS for PostgreSQL** per environment, primary and read replica, reachable only from the instances of the same environment. The shared bundle keeps the local database behind a Compose profile, so the current QA and PROD environments keep their data until their migration; every change starts with a checked backup from the GPW-92 job. Migrations must also work with the previous version of the API, because rolling deployments share one database.
6. **Amazon ElastiCache for Valkey** per environment for the event fan-out, the sign-in and request counters and the read cache.
7. **Jobs:** the closing job keeps its row lock; the payment-retry job stays as it is, proven by a test with two retry jobs.
8. **Order and lifetime:** QA first; PROD only after the QA checklist of 31/12 passes, otherwise PROD stays as it is. Both go back to one instance after the instructor's grading, with a script that keeps the data, because two environments cost about USD 201 a month against a credit balance of USD 158.53 (read on 2026-12-22, valid until 2027-04-22); the dates of the spec use about USD 124 of it and leave about USD 34, roughly 5 more days of both environments.

## Consequences

- Requirements 12, 13 and 17 are met in QA and PROD; requirement 11 gets its cache and read database, and still needs the document database of GPW-149. Item 2.3 of the release checklist applies. GPW-121 is closed by the load balancer's HTTPS.
- The Elastic IPs are released after the CloudFront origins, the deploy checks and the app builds have moved. The domains become the only address; the instructor gets one request per environment (validation record, new target, SSL rule).
- New code in `apps/api`: Valkey client (Spring Data Redis), event publisher and listener, counters, client IP rule, broker heartbeats. In `apps/web`: two build variables (also as `ARG`s of the Dockerfile), `apiBaseUrl()`, `brokerUrl()`, both Content-Security-Policies (the Nginx header and the `<meta>` tag of `csp.ts`), and the `/health/api` route in Nginx. In the API: the `lb` health group, public in `SecurityConfiguration`. In `infra/beanstalk` and CI: Compose profiles, rolling options, the new environment names in the deploy jobs and roles, deploy checks with the new addresses, and the scale-down script.
- New environment properties: datasource URLs of the primary and the replica, Valkey address, gateway secret, `COMPOSE_PROFILES`. `infra/beanstalk/README.md`, `infra/aws/cloudfront/README.md`, `docs/architecture/as-built.md`, the Postman environments and the release checklist must be updated.
- Four more managed services per environment to watch, and a data migration with a short maintenance window in each environment. For about two days per environment the old and the new environment run together.
- Single points of failure that remain: one Valkey node, and RDS Single-AZ in QA (and in PROD if the credits do not allow Multi-AZ). Losing Valkey stops the live fan-out between instances (each instance still pushes its own events) and the counters fall back to memory; losing the primary stops the app. Both are accepted for the course.

## Evidence

- [Sprint 4 review, Recommendations for Sprint 5](../../sprints/sprint-4-review.md#recommendations-for-sprint-5); review of the first version on pull request 183 (2026-12-22).
- Code: `shared/realtime/WebSocketConfiguration.java`, `user/adapter/out/security/InMemoryLoginAttempts.java`, `user/adapter/in/web/SignInLimitPerClient.java`, `auction/application/ClosingService.java`, `payment/adapter/out/stripe/StripePaymentProvider.java`, `apps/web/src/api/http/httpClient.ts`, `apps/web/src/api/http/realtime.ts`, `apps/web/nginx.conf`, `infra/beanstalk/docker-compose.yml`, `.github/workflows/deploy-api-beanstalk.yml`, `infra/aws/cloudfront/README.md`.
- Amazon Web Services. (n.d.). *Create private integrations for HTTP APIs in API Gateway*. https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-develop-integrations-private.html
- Amazon Web Services. (n.d.). *Configuring an Application Load Balancer*. https://docs.aws.amazon.com/elasticbeanstalk/latest/dg/environments-cfg-alb.html
- Amazon Web Services. (n.d.). *Elastic Load Balancing pricing*. https://aws.amazon.com/elasticloadbalancing/pricing/
- Amazon Web Services. (n.d.). *Amazon RDS for PostgreSQL pricing*. https://aws.amazon.com/rds/postgresql/pricing/
- Amazon Web Services. (n.d.). *Amazon ElastiCache pricing*. https://aws.amazon.com/elasticache/pricing/
- Amazon Web Services. (n.d.). *Amazon MQ pricing*. https://aws.amazon.com/amazon-mq/pricing/
- Cloudflare. (n.d.). *Configuration Rules settings*. https://developers.cloudflare.com/rules/configuration-rules/settings/
