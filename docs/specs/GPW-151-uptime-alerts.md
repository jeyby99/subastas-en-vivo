# GPW-151 — Uptime checks and alerts

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Steven Morales and Jhon Avila |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-31 ([#328](https://github.com/jeyby99/subastas-en-vivo/pull/328)) |
| Jira | GPW-151 (US-42), epic GPW-144. Tasks: GPW-222 (Site24x7), GPW-127 (failed sign-ins), GPW-91 (errors and charges) |
| Requirements | Requirement 16 of the course (monitoring and alerting); NFR-033 |

## Context

Today nobody finds out that QA or PROD is down until a person opens it. The alerts of GPW-127, GPW-91 and Sentry (GPW-142) start in our own API, so they say nothing when the API itself is down. A check from outside covers that case.

This story joins the pieces. The only new one is Site24x7; the others have their own spec. It says which alert covers each failure, so none is missing and none arrives twice.

## Domain model (DDD)

Not applicable: it watches the environments from outside and changes no domain rule.

## Which alert covers each failure

| Failure | Who notices | Task |
|---|---|---|
| The server, the domain or Cloudflare does not answer | Site24x7, on `/health` | GPW-222 |
| The web answers, but the API or its database does not | Site24x7, on `/api/auctions` | GPW-222 |
| 20 failed sign-ins in 5 minutes | CloudWatch | GPW-127 |
| More than 5% of errors, a failed charge, a user who insists on the bid limit | CloudWatch | GPW-91 |
| A new kind of error in the API or in the web | Sentry | GPW-142 |

## Acceptance criteria

1. **Given** QA and PROD, **then** Site24x7 checks the web server and the API of each one, four monitors in total, every 5 minutes, and keeps their availability and response time.
2. **Given** an environment whose web answers but whose API does not, **then** the monitor of the API is down.
3. **Given** a monitor that goes down, **then** the four members get an e-mail with the environment and the part that failed, and another one when it is up again.
4. **Given** 20 failed sign-ins in 5 minutes in one environment, **then** the four members get an e-mail (criterion 5 of GPW-127).
5. **Given** the repository, **then** `docs/devops/` has a guide with the monitors, the evidence and what to do when an alert arrives. It has no e-mail address, password or key.

## Contract

| Interface | Change |
|---|---|
| Endpoints, database, code | No change |
| Site24x7 | A team account on the free plan, with four website monitors and the group address as its contact |
| `docs/devops/uptime-alerts.md` | New guide |

| Monitor | Address | Expected |
|---|---|---|
| QA - web | `https://grupo2qa.programacionwebuce.net/health` | `200` |
| QA - API | `https://grupo2qa.programacionwebuce.net/api/auctions` | `200` |
| PROD - web | `https://grupo2prod.programacionwebuce.net/health` | `200` |
| PROD - API | `https://grupo2prod.programacionwebuce.net/api/auctions` | `200` |

## Decisions

- **`/health` alone is not enough.** Nginx answers it without asking the API, so it says `UP` with the API down. That is why each environment has two monitors, although the story only names `/health`.
- **`/api/auctions` and not `/health/api`, for now.** `/health/api` asks the API and its database, but PROD does not have it yet: on 2026-12-29 it answered `200` with the page of the web app, so a monitor there would always be up. When the release with GPW-200 reaches PROD, both API monitors change to `/health/api`. It also avoids a trap of the read cache (GPW-148): a list answered from the cache can hide a database that is down.
- **A group address for the e-mails.** The free plan is for one user. The alerts go to one group with the four members, so a change in the team does not touch the monitors.
- **Site24x7 and not a job of our own.** The instructor asked for it. A scheduled GitHub Actions job may start late, and CloudWatch Synthetics has a cost.

## Plan

1. Joel creates the group and the account, and types the password. The team asks nobody for a card: the free plan does not need one.
2. The four monitors, and a fifth one on an address that answers `404`, only to test the e-mail. It is deleted afterwards. PROD is never stopped to test an alert.
3. The guide, with two screenshots and the e-mail addresses hidden.
4. Jhon runs `enable-alerts.sh` in QA and PROD (GPW-127), at an agreed time because the app may restart.

| Risk | How we reduce it |
|---|---|
| The pages of Site24x7 do not agree: one says 50 monitors every 5 minutes and another 5 monitors | We use four, five during the test, so both are enough. The real interval is written in the guide |
| A deployment leaves `/api` without an answer for about a minute and sends an alert | The guide says so: look first at the last deployment. With two instances (GPW-200) it should not happen |
| The checks come from one city, Quito, because Cloudflare blocks the other locations we tried | A failure that only affects other countries is not seen. Our users are in Ecuador |
| The checks use the request limits | They are 24 requests an hour for each environment, far from the 100 reads a minute of GPW-226 |

## Tasks

- [x] Log of failed sign-ins and the script of its alarm (#197, #275)
- [x] Account, four monitors and the test of the e-mail, on 2026-12-30 (GPW-222)
- [x] Guide in `docs/devops/` (GPW-222, #358)
- [ ] Group with the four members, and the screenshot of the "down" e-mail (GPW-222)
- [x] `enable-alerts.sh` in QA, on 2027-01-01 (GPW-127, Jhon)
- [ ] Its test in QA, and then the script in PROD (GPW-127, with Jhon)
- [ ] API monitors on `/health/api` after the release of GPW-200 (15 min)

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Screenshot of the four monitors up, with their response time | Manual |
| 2 | `/health` answers `200` with the API container stopped, and `/api/auctions` answers `502`, in the local stack | Manual |
| 3 | The fifth monitor sends the e-mail, and each member confirms that it arrived | Manual |
| 4 | `enable-alerts.sh qa --test` | Manual |
| 5 | Review of the guide | Review |

## Out of scope

- Alerts to WhatsApp or Slack, and a public status page.
- The alarms of GPW-91 and the errors in Sentry: they have their own specs.
- A dashboard for the administrator (GPW-161).

## Questions, answered by the Product Owner (2026-12-31)

1. Two monitors for each environment and not only `/health`. **Answer:** yes, because `/health` says `UP` with the API down.
2. If the free plan checks every 10 minutes and not every 5, is it enough? **Answer:** yes. The guide says the real interval.
3. When is the story done? **Answer:** when the four monitors work, the test e-mail of Site24x7 and the one of the failed sign-ins in QA have arrived, and the alarm is also on in PROD, without testing it there. The PROD part waits for the release 1.2.0.

## Sources

[Free website monitoring of Site24x7](https://www.site24x7.com/free-website-monitoring-tool.html), [plans of Site24x7](https://www.site24x7.com/site24x7-pricing.html).
