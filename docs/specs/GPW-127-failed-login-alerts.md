# GPW-127 — Alert on spikes of failed sign-ins

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 (#197) |
| Jira | GPW-127; also serves GPW-91 and GPW-151 |
| Requirements | NFR-033, OWASP A09 (`docs/security/owasp.md`) |

## Context

The API blocks an e-mail after 5 failed sign-ins (GPW-95) and an IP after 20 (GPW-120), but it leaves no trace of either, so nobody would notice an attack. This task writes those events to the log and warns the team when they grow. It replaces the spec of pull request 102, which described the lockout and was closed.

## Domain model (DDD)

- **Bounded context:** Accounts (sign-in). The log is a cross-cutting concern in `shared/security`; no aggregate changes.

## Acceptance criteria

1. **Given** a failed sign-in, a `403` answer or a rate-limit hit, **then** the API writes one JSON line with `event`, `status`, `method`, `path`, `requestId` and, if the user is signed in, `userId`.
2. **Given** any of those lines, **then** it has no e-mail, IP, password, token, query string or body.
3. **Given** any answer of the API, **then** the `X-Request-Id` header has the ID of its log lines, and an ID sent by the client is ignored.
4. **Given** QA and PROD, **then** their logs reach CloudWatch Logs.
5. **Given** 20 failed sign-ins in 5 minutes in one environment, **then** the four members get an e-mail.

## Contract

| Interface | Change |
|---|---|
| Every `/api` answer | New header `X-Request-Id` (UUID). The docs pages have their own chain and do not send it |
| API log | Events `SIGN_IN_FAILED`, `ACCESS_DENIED` and `RATE_LIMITED`, at `WARN` |
| `infra/beanstalk/docker-compose.yml` | `LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash` for the API: every log line of QA and PROD becomes JSON. Local development keeps plain text |

## Plan

**Part 1, code (first pull request).** One filter in the security chain, `SecurityEventLog`, reads the status of each answer. *Alternative considered:* a logger call in every handler. Rejected: a new endpoint could forget it, and the `403` of Spring Security never reaches the handlers.

**Part 2, AWS (Jhon and Joel, second pull request).** Joel's IAM user is read-only, so Jhon applies the changes. `infra/beanstalk/enable-alerts.sh` does steps 1 to 4, and step 5 with `--test`:

1. Turn on log streaming to CloudWatch in both Beanstalk environments, with 14 days of retention, and give the instance profile permission to write logs.
2. Create a metric filter with the text pattern `"SIGN_IN_FAILED"`. A text pattern also works if Docker Compose adds the container name before the JSON.
3. Create an alarm: sum of 20 or more in 5 minutes, missing data counts as "not breaching".
4. Send it to an SNS topic with the four e-mails; each member confirms the subscription.
5. Test it in QA with 20 failed sign-ins from one computer. That IP stays blocked for 15 minutes.

**Risks**

- An attacker can fill the log on purpose. The lines are short and are not `ERROR`, so they use no Sentry quota.
- The IP is left out of the API log because it is personal data. The access log of Nginx has it, with the time of each request, and reaches CloudWatch with the rest: that is why it is kept only 14 days.

## Tasks

- [x] Filter, JSON format and tests (#197)
- [x] Script for the log streaming, metric filter, alarm and e-mails, checked in CI against a pretend AWS (#275)
- [x] Script run in QA (2027-01-01)
- [ ] Script run in PROD, after 1.2.0
- [ ] Alarm tested in QA, with a screenshot

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | `SecurityEventLogTest`, `SecretsStayOutOfLogsTest` | Integration |
| 4 | The log group of each environment shows new lines | Manual |
| 5 | 20 failed sign-ins in QA, and the e-mail arrives | Manual |

## Out of scope

- Alerts on failed charges and on the error rate (GPW-91), and uptime checks (GPW-151, GPW-222).

## Answers of the Product Owner (2026-12-24)

- 20 failed sign-ins in 5 minutes is the threshold for the demo.
- The rule of criterion 2 also applies to the request limit (GPW-226): the application log has no IP. This filter already writes `RATE_LIMITED` for every `429`, so GPW-226 adds the request group to that line instead of writing a second one.
- GPW-127 stays open until the alarm e-mail of QA arrives.
