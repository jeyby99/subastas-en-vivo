# GPW-226 — Limit requests per host to 10 per minute on the write endpoints and answer 429

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven (Tech Lead + Backend) |
| Reviewer | Joel (Scrum Master + DevOps) |
| Approved by (Product Owner) and date | |
| Jira | GPW-226; story GPW-79 (US-21) |
| Requirements | Instructor's feedback of 2026-12-22 (10 requests a minute per host); FR-024, NFR-016, PO-10 (GPW-79) |
| Depends on | [GPW-199](GPW-199-high-availability.md), points 4 and 9 (client IP behind the gateway, shared counters in Valkey) |

## Context

The instructor asked for a limit of 10 requests a minute per host. Today the API only limits failed sign-ins (`InMemoryLoginAttempts` per e-mail and `SignInLimitPerClient` per IP, GPW-120). Ten requests a minute for every endpoint would break the app: opening the catalogue and one auction room already takes several requests, and the web refreshes them on every live event. So the limit applies to the endpoints that **write**, which are the ones a bot would flood, and reads get a higher limit. The same work covers GPW-79 (10 bids a minute per user).

## Domain model (DDD)

- **Bounded context:** shared infrastructure in front of Accounts, Catalog and Bidding. The limit is not a business rule of the aggregates: it rejects a request before any use case runs.
- **Invariants this task must protect:** within one fixed minute, one host gets at most 10 writes and 100 reads processed, and one user at most 10 bids; the count is the same whichever instance receives the request; a rejected request changes no data.
- **Domain events:** none. Each rejection is a log line (and the input of the unusual-activity alert of GPW-79).
- **New terms:** *host* (the client IP that the API trusts, as decided in GPW-199), *request group* (writes, bids, reads), *window* (one fixed minute per counter).

## Decisions

| Request group | Endpoints | Limit | Counted per |
|---|---|---|---|
| Writes | `POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auctions`, `POST /api/auctions/{id}/bids` | 10 a minute, shared by the four | Host |
| Bids | `POST /api/auctions/{id}/bids` | 10 a minute (GPW-79) | Signed-in user |
| Reads | Every `GET /api/**` | 100 a minute | Host |
| Not limited | `POST /api/webhooks/stripe` (Stripe's retries must arrive), `/actuator/health`, `/health`, `/ws`, `OPTIONS` preflight | — | — |

- **Fixed window of one minute.** Each counter is a key with the group, the host or user and the minute, increased with `INCR` and given a 60-second expiry on its first use. A sliding window would be smoother, but a fixed window is exactly "10 a minute", needs one command and is easy to explain. Accepted consequence: a client can send 10 at the end of one minute and 10 at the start of the next.
- **Answer:** `429` with the header `Retry-After` (seconds until the window ends) and the body `{ "code": "TOO_MANY_REQUESTS", "message": "...", "params": { "retryAfterSeconds": n } }`. The failed sign-in limits stay as they are and keep answering `TOO_MANY_ATTEMPTS`.
- **Host:** one shared component, `ClientAddress`, gives the client IP for this limit and for `SignInLimitPerClient`: the address of the connection, or the gateway's `X-Client-Ip` only when the request carries the valid gateway header (GPW-199, point 4).
- **Host behind Cloudflare and CloudFront (found on 22/12).** Since GPW-202 the official addresses go through Cloudflare, and the QA web app through CloudFront. The API sees the address that Nginx passes in `X-Forwarded-For`, and Tomcat trusts only private proxies, so the "host" is the Cloudflare or CloudFront server that forwarded the request, not the user. Many users share a few of those servers, so they would share the 10 writes. The same happens today to `SignInLimitPerClient` (20 failed sign-ins per address). The fix goes in the Nginx of the web container, the first server of ours: `set_real_ip_from` with the published address ranges of Cloudflare and CloudFront, and `real_ip_header` set to `CF-Connecting-IP` (Cloudflare) or `CloudFront-Viewer-Address` (CloudFront, added by an origin request policy). A client that calls the fixed IP directly cannot fake those headers, because Nginx trusts them only from those ranges. Without this fix the limit must stay off in QA and PROD.
- **Counters:** a port `RequestCounter` with two adapters. In memory by default (local runs and tests); in Valkey when the environment has its address (GPW-199), so two instances share the count. If Valkey does not answer, the API counts in memory and logs a warning instead of rejecting every request. QA and PROD must use the Valkey adapter **before** they run two instances, or each instance would allow 10.
- **Configuration:** `app.rate-limit.writes-per-host`, `app.rate-limit.bids-per-user`, `app.rate-limit.reads-per-host` and `app.rate-limit.enabled`, with the values above as defaults. CI raises them for the Newman runs, which send more than 10 writes in a minute from one address.
- **A classroom behind one IP.** Every student of the lab goes out through the same public address, so 10 writes a minute is shared by the whole room. For the demo the team sets `APP_RATE_LIMIT_WRITES_PER_HOST` higher in QA for the session and back to 10 after it, and records it in the release checklist. The instructor's own computer is one host and sees the limit as asked.
- **Web, Android and Windows:** the message for `TOO_MANY_REQUESTS` says how many seconds to wait. The API Gateway can also answer `429` when its stage throttling (50/s) is reached; that answer has no `code`, so the clients show the same message for any `429`.
- **Log:** each rejection writes one `WARN` line with the group, the host, the user id if any and the path, without the request body.

## Acceptance criteria

1. **Given** 10 writes in one minute from one host, **then** all are processed; **when** the 11th arrives in the same minute, **then** it gets `429` with `Retry-After` and code `TOO_MANY_REQUESTS`, and nothing is written.
2. **Given** that host was limited, **then** another host is not affected, and the first host is processed again after the minute ends.
3. **Given** a signed-in user who placed 10 bids in one minute, possibly from two hosts, **when** the 11th arrives, **then** it gets `429` (GPW-79).
4. **Given** 100 reads in one minute from one host, **when** the 101st arrives, **then** it gets `429`; the Stripe webhook and the health checks are never limited.
5. **Given** two instances sharing Valkey, **when** a host sends 6 writes to each, **then** the 11th and 12th are rejected.
6. **Given** Valkey is down, **then** the API keeps answering and counts per instance.
7. **Given** a `429`, **then** the web shows how many seconds to wait, and a log line records the rejection.
8. **Given** `docs/api/openapi.yaml`, **then** every limited operation lists `429`, the error code and the `Retry-After` header, and Postman documents it.
9. **Given** two users who reach QA through the course domain from two different addresses, **then** each one has their own 10 writes, even when Cloudflare forwards both through the same server.

## Contract

| Interface | Change |
|---|---|
| `docs/api/openapi.yaml` | New `ErrorCode` `TOO_MANY_REQUESTS`; `429` with `Retry-After` on the four writes and on the `GET` operations; a "Request limits" section in the description |
| `OpenApiConfiguration.CONTRACT` | The same status codes, so `OpenApiContractTest` passes |
| `apps/web/src/api/types.ts`, `httpClient.ts` | The new code and its Spanish message with the seconds |
| Postman | The `429` response saved as an example on one write |

## Plan

- `shared/web/ClientAddress.java`: the host rule; `SignInLimitPerClient` uses it.
- `shared/ratelimit/`: `RequestLimitFilter` (a servlet filter after the security filter, so it knows the user), `RequestGroup`, port `RequestCounter`, adapters `InMemoryRequestCounter` and `ValkeyRequestCounter` (the second one together with the Valkey client of GPW-199).
- `ApiError` for `TOO_MANY_REQUESTS`; `application.properties` with the four properties; `infra/beanstalk/README.md` and `docs/release/checklist.md` with the classroom setting.
- Risk: the filter runs on every request. It does one counter operation per request (two for a bid) and nothing else.

## Tasks

- [ ] Nginx: the real client address from Cloudflare and CloudFront, with a test of the configuration
- [ ] `ClientAddress` and its use in `SignInLimitPerClient`, with tests
- [ ] `RequestCounter` port, in-memory adapter and `RequestLimitFilter`, with tests of criteria 1 to 4
- [ ] Contract, `OpenApiConfiguration`, Postman example and CI properties
- [ ] Web message for `429`
- [ ] Valkey adapter and the two-instance test (with the GPW-199 code)

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3, 4 | MockMvc tests with a fixed clock and a limit of 10: the 11th write, another host, the next minute, the 11th bid from two hosts, the 101st read, the webhook | Integration |
| 5 | Two application contexts on one Valkey (Testcontainers) | Integration |
| 6 | Valkey adapter test with the server stopped | Integration |
| 7 | Web unit test of the message; the log line checked in the filter test | Unit |
| 8 | `OpenApiContractTest`; Postman example | Integration |
| 9 | Request to QA through the domain from two networks (phone data and Wi-Fi); the log lines show two different hosts | Manual |

## Out of scope

- Per-client limits in the API Gateway (HTTP APIs have none) and a WAF.
- Blocking a host for longer than the window, or a list of blocked hosts.
- The unusual-activity alert itself (GPW-79 only asks that the rejections be recorded).

## Open questions for the Product Owner

1. Is the split in writes (10), bids per user (10) and reads (100) what the instructor expects, or must every request count against 10? Julián confirms it with him.
2. Is raising the write limit in QA during the classroom demo acceptable, as long as the checklist records it?
