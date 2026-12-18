# Sprint 4 review: result of each item

Sprint *Sprint 4 - Charging in QA and release readiness*, 2026-12-13 to 2026-12-17. Prepared by the Product Owner for GPW-176.

**Status of this document: draft of 2026-12-17 at 15:30 (Ecuador time), before the review of 18:00.** It uses the pull requests and Jira as they were at that time. The results marked *Pending* are filled in at the review, with their evidence.

Rules:
- An item is accepted only with evidence for every criterion. No criterion is reduced without a dated decision of the Product Owner.
- Stories also need the instructor's approval of a pull request `test` → `main`.
- The stories owned by Jhon (GPW-60, GPW-62, GPW-72) are accepted or not by Steven in GPW-129, not by their owner.

## Sprint goal

> In QA, when an auction closes with bids, the winner is charged through Stripe test mode and the result shows on web, Android and Windows against the real API; errors reach Sentry and Swagger UI answers with its own login. The release checklist has passed before the pull request to main, and Sprint 3 is closed with an explicit decision on every item.

**On 2026-12-17 at 15:30 the goal is partly met.** QA runs `1.1.0-qa.371` since the promotions #170 and #171. See [Checks in QA](#checks-in-qa). Steven ran the release checklist (GPW-175, record in #172) and recorded the final result of the Sprint 3 stories (GPW-129, #173); both pull requests wait for a review. Missing: the result of a sale seen on Android, and one Sentry event from the API.

## Checks in QA

Made by Jhon on 2026-12-17 between 13:05 and 13:11, on `1.1.0-qa.365`, through the CloudFront address. After #171, which changes only the web app, these were repeated on `1.1.0-qa.371` at 13:53 and passed: health, auction list, Swagger login prompt, unsigned Stripe event, WebSocket handshake and version. The checks with two buyers were made from 15:18 to 15:28 on `1.1.0-qa.371`, with auction `c53cc331-39cb-4c25-a92b-66e39757097f`. None of them replaces the release checklist of Steven (GPW-175).

| Check | Result |
|---|---|
| An auction with one bid closes and the winner is charged | Passed: auction `6342bb8d-23cc-4982-a417-118278487de9` went to `SOLD` for USD 60 in Stripe test mode. The web app shows it as *Vendida* |
| A Stripe event without a signature | Passed: 400 `INVALID_SIGNATURE` |
| Swagger UI without its login | Passed: 401 with `WWW-Authenticate: Basic`. An invalid bearer token gets 401 too |
| Swagger UI with its login | Passed: Jhon opened it with the user and password of QA |
| A web error reaches Sentry, and the alert e-mail arrives | Passed. The alert fired only after its two projects were selected by name |
| An API error reaches Sentry | Not checked |
| Postman collection, folders 1 to 4 | Passed: 57 of 57, with a wait of 70 seconds instead of 61 in folder 4 |
| WebSocket handshake | Passed: 101 |
| The web app shows its version | Passed: `Versión 1.1.0-qa.365` |
| Reason of a failed bid (GPW-76) | Passed for a bid below the minimum: *La puja mínima es $50.* A bid rejected by the server was not reproduced by hand; automatic tests cover it |
| Bid status with two buyers (GPW-77) | Passed: buyer A saw *Vas ganando con $50.* and, after the bid of buyer B, *Te superaron con $55. Vuelve a pujar.* without reloading |
| The seller bids on their own item | Passed: the room shows *Es tu subasta: no puedes pujar en ella.* and no bid form |
| A closing time in the past | Passed: *El cierre debe ser en el futuro.* |
| Windows app: sign-in, bid, win and charge | Passed, started from the source code of this version: the auction closed at 15:27 for USD 55, the payment is `SUCCEEDED` and the winner saw *Pago confirmado. ¡Es tuyo!* |
| Packaged Windows app (`.exe`) | Opens on the computer of Steven (GPW-175). Smart App Control of Windows 11 blocks it on the computer of Jhon, because the file has no code signature |
| Android app | Installs, lists the auctions and shows the detail on the phone of Steven (GPW-175). Bidding and the result of a sale are not checked |

Auctions that closed with bids before this version stay `PENDING`: the API charges an auction when it closes, not afterwards.

## Stories

| Story | Result on 2026-12-17, 15:30 | Evidence and what is missing |
|---|---|---|
| GPW-59 US-01 Delivery pipeline | *Pending* | The missing criterion, AC2, is now on: `dev` needs one approval since 2026-12-15 (GPW-174). Missing: the result recorded in GPW-129 and the instructor's approval. |
| GPW-60 US-02 Create an account | *Pending* | Proposed as Met in the [Sprint 3 review](sprint-3-review.md). Missing: the result recorded by Steven and the instructor's approval. |
| GPW-62 US-04 Validate the token | *Pending* | As GPW-60. AC2 (expired token) passed in QA (#172). |
| GPW-72 US-14 Place a bid | *Pending* | As GPW-60. AC1 (the bid shows as pending) passed in QA (#172). |
| GPW-81 US-23 Automatic closing | *Pending* | In QA, auctions closed at their time during the checks above. AC1 (no client connected) passed in the release checklist (#172). Missing: the instructor's approval. |
| GPW-82 US-24 Single winner | *Pending* | Proposed as Met. Missing: the instructor's approval. |
| GPW-83 US-25 Closed status and final price | *Pending* | Already *Listo* in Jira. Its final result is in #173, which waits for a review. |
| GPW-84 US-26 Automatic charge | *Pending* | The charge works in QA (see above). AC4 (the declined-charge process) is not built, so the story cannot be fully accepted in this sprint. |

## Tasks

| Task | Owner | Result on 2026-12-17, 15:30 | Evidence and what is missing |
|---|---|---|---|
| GPW-129 Accept the Sprint 3 stories | Steven | *Pending* (*Listo* in Jira, ready for acceptance) | The proposals are in the Sprint 3 review (#141, #145) and the final result of each story in #173. Missing: the merge of #173. |
| GPW-140 GitHub releases | Jhon | *Pending* | `v1.0.0` is published with the APK and the Windows app. The rule for stable releases is documented (#165). Missing: `v1.1.0`, only after the instructor approves. |
| GPW-169 As-built architecture | Jhon | *Pending* (*Listo* in Jira, ready for acceptance) | #146, merged on 2026-12-14: `docs/architecture/as-built.md` with 8 diagrams. |
| GPW-170 Charging, Sentry, Swagger and the real API in QA | Julián | *Pending* | Spec approved (#163) and code merged to `dev` (#167). The web Sentry variable exists and the promotion #170 is in QA. Missing: one Sentry event from the API, and a sale seen on Android. |
| GPW-171 QA properties | Jhon | *Pending* | The 7 properties are set in `live-auctions-api-qa` since 2026-12-17. The charge, the webhook and the Swagger login prompt work with them. Missing: the review by Julián. |
| GPW-172 Scrum events and records | Julián | *Pending* | Sprint record in Confluence. Missing: the review and the retrospective. |
| GPW-173 Release 1.0.0 in PROD | Joel | **Partially accepted** (decision 1) | Run `49017086597` is green, `v1.0.0` is published and PROD ran only approved code. Criterion 2 is not met: the web app does not show its version. Missing: the PROD screenshot and the merge of the record (#158). |
| GPW-174 Tech Lead review | Joel | *Pending* (*Listo* in Jira, ready for acceptance) | Reviews and merges of 2026-12-15 and 2026-12-16; `dev` is protected. |
| GPW-175 Release checklist in QA | Steven | *Pending* (*Listo* in Jira, ready for acceptance) | Run on 2026-12-17 from 14:00 to 14:40, record in #172. Missing: the merge of #172. |
| GPW-176 Backlog, specs and this review | Jhon | *Pending* | Specs of GPW-170 and GPW-167 approved (#163, merged on 2026-12-16). The backlog is ordered (decision 4). Missing: the final version of this document. |
| GPW-196 QA and PROD with a fixed IP | Jhon | *Pending* | #157, merged on 2026-12-16. Both environments run with their own IP. The budget alert of USD 50 a month is set and its e-mail address is verified, and both addresses are in the instructor's workbook (2026-12-17). The first automatic deployment to QA is green (run `50119698806`). Missing: the first one to PROD, with the next release. |

### Cloud platforms practice (GPW-177)

The practice of the Cloud Computing course shares the sprint but not its goal. Its evidence is in the repository `UCE-Cloud-Lab-2026/cloud-platforms-practice`. GPW-182 to GPW-187, GPW-189, GPW-194 and GPW-195 are *Listo* in Jira. GPW-178 to GPW-181, GPW-188 and GPW-190 to GPW-193 are *En curso*. Jhon confirmed the submission of the report to uvirtual (GPW-191). Heroku (GPW-190) was only built and run on a computer: it has no public QA or PROD, so its criteria are not met.

## Work outside the sprint plan

| Jira | Work | State |
|---|---|---|
| GPW-167 | Swagger UI stays off in PROD until HTTPS | #155, merged on 2026-12-16 |
| GPW-162 | WhatsApp notice when a pull request to `main` is opened | #139, merged on 2026-12-16 |
| GPW-121 | PROD over HTTPS with HSTS | #162, approved, with conflicts to resolve |
| GPW-76, GPW-77 | Reason of a failed bid, and bid status | Specs approved by the Product Owner on 2026-12-17 (decision 5). #159 and #160 are in QA since #171 and were checked there with two buyers |
| GPW-78 | Lost connection | #161, in review |
| GPW-197 | Version on screen | #169, merged on 2026-12-17. Seen on the web app and on the Windows app in QA; Android not checked |

## Decisions of the Product Owner

1. **2026-12-16, GPW-173 criterion 2.** The web app of 1.0.0 does not show its version. The criterion is not dropped: the version has to be on screen in v1.1.0. Release 1.0.0 stays as it is, with the deviation in its record.
2. **2026-12-16, GPW-170.** Spec approved. The GPW-133 integration test is enough for the failed-payment path of that task. The criteria of US-26 do not change.
3. **2026-12-16, GPW-167.** Spec approved on the condition that Swagger UI stays off in PROD until it is served over HTTPS (GPW-121).
4. **2026-12-16, GPW-176.** Order of the backlog, applied in Jira:

| Order | Group | Items |
|---|---|---|
| 1 | Base of v1.1.0: HTTPS, version on screen, security scan that stops the deployment | GPW-121, GPW-197, GPW-168 |
| 2 | Bidding experience: failed bid, bid status, lost connection | GPW-76, GPW-77, GPW-78 |
| 3 | Being allowed to bid: payment card and ineligible bids | GPW-66, GPW-73 |
| 4 | When the payment fails: notice, block, next bidder, no sale, penalty, record | GPW-85, GPW-86, GPW-88, GPW-89, GPW-87, GPW-90 |
| 5 | Stories already started: sign-in, publish an item, live price, simultaneous bids | GPW-61, GPW-65, GPW-75, GPW-74 |
| 6 | The rest, in the order it had: improvements, audit, backups and course requirements | GPW-67 and the following |

5. **2026-12-17, GPW-76 and GPW-77.** Specs approved. Both enter QA in this sprint, ahead of the order above.

## Recommendations for Sprint 5

Written by the Product Owner on 2026-12-17, after the instructor approved release 1.1.0 (#174).

### For the Tech Lead (Joel): create the task for an API Gateway and a load balancer

The instructor's requirements mark three items as mandatory in QA and in PROD: **12 API Gateway**, **13 Load Balancer** and **17 High availability**. They were built in Sprint 2 on the lab accounts (GPW-113), but QA and PROD now run in the team AWS account as one Elastic Beanstalk instance each, with no load balancer and no API Gateway (GPW-196 left them out to save credits). Today none of the three is met in the environments the instructor uses.

Recommendation: Joel creates the Sprint 5 task, with its spec, to add in front of each environment:

- **Amazon API Gateway** (the AWS service, HTTP API), as the single entry point of `/api` and `/ws`, with the rate limits of GPW-113.
- **An Application Load Balancer**, by changing the Beanstalk environments from single instance to load balanced, with at least two instances in two Availability Zones. This also covers GPW-150 (two API replicas) and requirement 17. The database has to move out of the instance first (for example to Amazon RDS), or two instances would each have their own data.

Points the spec must answer: the monthly cost against the credits (a load balancer is about USD 16 to 20 a month per environment, plus the second instance and the database), and whether QA and PROD both need it or PROD only.

### The Cloudflare domains of the instructor

On 2026-12-17 the instructor's workbook gave us `grupo2prod.programacionwebuce.net` and `grupo2qa.programacionwebuce.net`. Checked that day: both answer over HTTPS through Cloudflare and reach the right environment (PROD serves the build of 1.1.0, QA the build of 1.1.0-qa.371).

They help us:

- **HTTPS for PROD without a certificate on the server.** That is what Swagger UI in PROD (GPW-167), the Stripe charge in PROD and the PROD Android and Windows apps were waiting for. It may replace the Let's Encrypt approach of #162.
- **They solve the conflict between a fixed IP and a load balancer.** A load balancer has no fixed IP, but Cloudflare can point the domain to its DNS name, so the instructor keeps one address per environment.

Before we use them:

- **Add each domain to the allowed origins of its environment** (`APP_CORS_ALLOWED_ORIGINS`). Until then the pages load but sign-in and bids are rejected: a `POST` with the domain as origin gets `403` today.
- Cloudflare talks to our servers over plain HTTP on port 80 (SSL mode *Flexible*). The traffic between Cloudflare and AWS is not encrypted; with a load balancer and a certificate it can become *Full*.
- Decide which address we give from now on: the domains, the fixed IPs or both.

## Result of the review

To be filled in on 2026-12-17: the final result of each item, who checked it, and the items that go to Sprint 5.
