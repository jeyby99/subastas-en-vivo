# ADR-0006: High availability with a load balancer, API Gateway, RDS and Valkey

- **Jira:** GPW-199 (spec: [`GPW-199-high-availability.md`](../../specs/GPW-199-high-availability.md)), story GPW-150
- **Status:** Proposed. Waiting for the review of Joel and the approval of the Product Owner.
- **Date:** 2026-12-21

## Context

The instructor's requirements 12 (API Gateway), 13 (load balancer) and 17 (high availability) are mandatory in QA and PROD. Since GPW-196 each environment is one Elastic Beanstalk instance with Nginx, the API and PostgreSQL in Docker Compose, and an Elastic IP. Requirement 11 asks for a cache database, which the project does not have.

The code assumes one instance in four places (Sprint 4 review, point 5): the database is a container on the instance, the STOMP broker is in memory, the sign-in limits count in memory, and the scheduled jobs run on every instance. The domains `grupo2qa` and `grupo2prod` are in the instructor's Cloudflare account, one target each, in *Flexible* SSL mode. Amazon API Gateway HTTP APIs do not carry WebSockets. The account has free-plan credits, not a budget for a production system.

## Options

### Where `/ws` goes

| | A. Domain to the load balancer; `/api` on the gateway's own address | B. Domain to the gateway; `/ws` on new `-ws` subdomains |
|---|---|---|
| Request to the instructor | Change the target of the two records | Two new subdomains and their targets |
| App changes | Gateway address in the builds (`VITE_API_BASE_URL` exists), CSP and CORS | A separate WebSocket address in every build: new code |
| Risk | The `execute-api` address is less readable | Depends on the instructor's time for new records |

### How every instance sees every event

| | Valkey pub/sub fan-out | STOMP broker relay (Amazon MQ for RabbitMQ) | Sticky sessions only |
|---|---|---|---|
| Correct with two instances | Yes | Yes | No: a bid accepted on instance B never reaches buyers on A |
| Cost a month | About USD 9 (one `cache.t4g.micro` node, also the cache of requirement 11) | About USD 25 for the smallest broker (`mq.t3.micro`, meant for evaluation), and requirement 11 would still need a cache | None |
| Code | A publisher after commit and a listener per instance | Change the broker configuration only | None |

### Shared counters and jobs

- **Sign-in counters:** in Valkey (chosen), in PostgreSQL (a write per failed sign-in on the main database), or left per instance (doubles an attacker's tries).
- **Closing job:** the existing row lock (chosen, proven by a test), or a job lock.
- **Payment-retry job:** ShedLock on JDBC (chosen), `FOR UPDATE SKIP LOCKED` around the send (keeps a transaction open during a network call to Stripe), or nothing (a concurrent send with the same idempotency key is stored as a permanent error).

### Database

Amazon RDS for PostgreSQL `db.t4g.micro` Single-AZ (chosen), RDS Multi-AZ (twice the price), or one instance keeping the database container (the second instance would have no data).

## Decision

1. **Load balanced Beanstalk environments:** an Application Load Balancer and two `t3.small` instances in two Availability Zones per environment, health check `/health`, no HTTPS redirect while Cloudflare is *Flexible*.
2. **Amazon API Gateway HTTP API per environment** in front of `/api/*`, throttling 50/100, with a secret `X-Origin-Verify` header that the load balancer requires on `/api/*`.
3. **Option A for `/ws`:** the domain points to the load balancer; the clients call the gateway's address for `/api`.
4. **Amazon RDS for PostgreSQL** per environment, Single-AZ, reachable only from the instances of the same environment.
5. **Amazon ElastiCache for Valkey** per environment for the event fan-out and the sign-in counters.
6. **Jobs:** the closing job keeps its row lock; the payment-retry job takes a ShedLock lock.
7. **Order and lifetime:** QA first, PROD only after the QA checklist passes; both go back to one instance after the instructor's grading, because two highly available environments cost about USD 173 a month against USD 180 of credits.

## Consequences

- Requirements 11, 12, 13 and 17 are met in QA and PROD, and item 2.3 of the release checklist applies.
- The Elastic IPs are released. The domains become the only address; the instructor changes two DNS targets.
- New code in `apps/api`: Valkey client (Spring Data Redis), event publisher and listener, counters, ShedLock and its migration, client IP rule. The in-memory broker stays, now fed by the listener.
- `infra/beanstalk/docker-compose.yml` loses the `db` service; new environment properties: datasource URL of RDS, Valkey address, gateway secret. `infra/beanstalk/README.md`, `docs/architecture/as-built.md`, the Postman environments and the release checklist must be updated.
- Two more managed services per environment to watch, and a data migration with a short maintenance window in each environment.
- Single points of failure that remain: RDS Single-AZ and one Valkey node. Losing Valkey stops the live fan-out between instances (each instance still pushes its own events); losing RDS stops the app. Both are accepted for the course.

## Evidence

- [Sprint 4 review, Recommendations for Sprint 5](../../sprints/sprint-4-review.md#recommendations-for-sprint-5).
- Code: `shared/realtime/WebSocketConfiguration.java`, `user/adapter/out/security/InMemoryLoginAttempts.java`, `user/adapter/in/web/SignInLimitPerClient.java`, `auction/application/ClosingService.java`, `payment/application/ChargeWinnerService.java`, `infra/beanstalk/docker-compose.yml`.
- Amazon Web Services. (n.d.). *Elastic Load Balancing pricing*. https://aws.amazon.com/elasticloadbalancing/pricing/
- Amazon Web Services. (n.d.). *Amazon RDS for PostgreSQL pricing*. https://aws.amazon.com/rds/postgresql/pricing/
- Amazon Web Services. (n.d.). *Amazon ElastiCache pricing*. https://aws.amazon.com/elasticache/pricing/
- Amazon Web Services. (n.d.). *Amazon MQ pricing*. https://aws.amazon.com/amazon-mq/pricing/
