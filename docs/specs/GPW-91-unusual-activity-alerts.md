# GPW-91 — Alerts for unusual activity

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-28 ([#280](https://github.com/jeyby99/subastas-en-vivo/pull/280)) |
| Jira | GPW-91 (US-33); also serves GPW-151 |
| Requirements | FR-039, NFR-033, FR-024; PO-01, PO-05 |

## Context

Sentry already e-mails the team when a new kind of error appears (GPW-142), but not when errors are many, when a charge fails or when somebody abuses the bids. PO-05 asks for an alert in three cases: a user who exceeds the bid limit again and again, too many errors, and a failed charge. GPW-127 already built the way to deliver them: the API writes a line in the log, CloudWatch counts it and sends an e-mail. This task adds the three lines and their alarms.

## Domain model (DDD)

- **Bounded context:** Payments (the failed charge). The other two are a cross-cutting concern in `shared`.
- **Invariants this task must protect:** an alert never changes a bid, a payment or an answer of the API. If writing it fails, the operation goes on. No alert line has an e-mail, an IP, a card or a token.
- **Domain events consumed:** none. A payment that moves to `FAILED` is read where it is saved, after the commit.

## Acceptance criteria

1. **Given** a signed-in user whose bids are rejected by the request limit in 3 different minutes within 10 minutes, **then** the API writes one line `BID_LIMIT_REPEATED` with the `userId`. It does not write another for that user in the next 10 minutes.
2. **Given** at least 20 requests to `/api` in the last 5 minutes and more than 5% answered with a `5xx`, **then** the API writes one line `ERROR_RATE_HIGH` with both numbers. While the problem goes on, it writes one every 5 minutes.
3. **Given** a charge that the bank declined, that Stripe refused for good or that could not be sent in 23 hours, **then** the API writes one line `CHARGE_FAILED` with the auction, the payment attempt and the reason. A repeated webhook does not write a second one.
4. **Given** any of those lines in QA or PROD, **then** the team gets an e-mail whose subject says which of the three happened. The one of `BID_LIMIT_REPEATED` says that it is a sign to check, not a proof of abuse.
5. **Given** a running API, **then** every 5 minutes it writes one line `API_STATS` with the requests, the `5xx` answers, the average time and the open live connections.

## Contract

| Interface | Change |
|---|---|
| API log | Events `BID_LIMIT_REPEATED`, `ERROR_RATE_HIGH` and `CHARGE_FAILED` at `WARN`; `API_STATS` at `INFO`. Same JSON format as GPW-127 |
| `infra/beanstalk/enable-alerts.sh` | Adds one metric filter and one alarm for each of the three events, on the same SNS topic. Same command |
| Endpoints and database | No change |

## Plan

1. **Failed charge.** New output port `PaymentAlerts` in Payments, called by `ConfirmPaymentService` after the commit and by `ChargeWinnerService` in its two final failures. An adapter writes the line.
2. **Error rate and statistics.** Spring Boot Actuator already keeps the count and the time of every request in memory (`http.server.requests`). A task reads it every minute, keeps the last 5 minutes and decides. It leaves out `/actuator`. The first step is a test that this meter has the status of each answer.
3. **Bid limit.** After GPW-226 (#257). The alert counts **every `429` of a signed-in user on the bid route**, whatever limit rejected it. The label `limit=bids` is not enough: a host may send 10 writes a minute and a user 10 bids a minute, so from one computer the limit of the host always rejects first and the line says `limit=writes`.
4. **Alarms.** After GPW-127 (#275): each alarm fires with 1 line in 5 minutes.

**Alternatives considered for the error rate.** The metrics of the load balancer are ready to use, but the environments with one instance have no load balancer, and the beta may go to PROD with one. An alarm on each `5xx` would send an e-mail for one isolated error, which Sentry already does.

| Risk | How we reduce it |
|---|---|
| The API is down, so it writes nothing | It is not covered here: the uptime check of GPW-222 is for that |
| Two instances: each one counts its own requests | Good enough for the error rate. For the bids, a user split between both may be noticed later; the shared counters of GPW-150 fix it |
| In a classroom everybody shares one address, so the limit of the host can reject a user who bids normally, and the alert names that person | The e-mail says that it is a sign to check, not a proof of abuse (criterion 4) |
| A test in QA with a declined card sends an e-mail | Expected. It is also how we test criterion 3 |
| Cost of CloudWatch | The first 10 alarms and 10 metrics are free. QA and PROD would use 8 of each with GPW-127, and the load balancers may add some. After that, an alarm costs about US$0.10 a month and a metric US$0.30 |

## Tasks

- [x] `CHARGE_FAILED`, tests first (2 h): #281, `ChargeFailedLogTest`
- [x] `ERROR_RATE_HIGH` and `API_STATS`, tests first (3 h): #286 and #287, `ApiHealthTest` and `ApiHealthTaskTest`
- [x] `BID_LIMIT_REPEATED`, tests first, after #257 (2 h): #320, `RepeatedBidLimitTest` and `BidLimitAlertFilterTest`
- [x] The three alarms in `enable-alerts.sh` and `check-alerts.sh`, after #275 (1 h): #292
- [x] Run it in QA with the account owner: the four alarms exist since 2027-01-01
- [ ] Evidence of the e-mails in QA (1 h)

Three pull requests to `dev`: the first two tasks, the third, and the fourth.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Rejections in 2 and in 3 minutes, a third one after 10 minutes, two users, and one user rejected by the limit of the host. The clock is a test clock | Unit, integration |
| 2 | 19 and 20 requests; exactly 5% and more than 5%; `4xx` answers do not count; one line while it goes on | Unit |
| 3 | A declined card, a refused request, an attempt that is too old, and the same webhook twice | Unit, integration |
| 1 to 3 | No line has an e-mail, an IP or a token (`SecretsStayOutOfLogsTest`) | Integration |
| 4 | `check-alerts.sh` with a pretend AWS. In QA, a declined test card and its e-mail | CI, manual |
| 5 | The line after some requests and with one live connection open | Integration |

## Out of scope

- Alerts to WhatsApp or Slack, and a dashboard: the one for administrators is GPW-161.
- Uptime checks: GPW-151 and GPW-222.
- Blocking the user of criterion 1. The alert only tells the team.
- The declined-charge notice to the winner: GPW-85.

## Decisions of the Product Owner, 2026-12-28

1. **"3 times" in the bid limit** means 3 different minutes. With 3 rejected bids, a person who clicks quickly three times would already send an alert.
2. **The 5% of errors needs at least 20 requests.** Without it, at night one error out of 10 requests would be 10%.
3. **Criterion 5 of the story no longer applies.** It says that there is no administrator role and no dashboard; GPW-146 and GPW-161 add both. This task still adds neither.
4. **It stays in Sprint 5:** the failed charge and the error rate now, and the bid limit when #257 is merged.
