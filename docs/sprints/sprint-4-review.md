# Sprint 4 review: result of each item

Sprint *Sprint 4 - Charging in QA and release readiness*, 2026-12-13 to 2026-12-17. Prepared by the Product Owner for GPW-176.

**Status of this document: final, 2026-12-17, corrected on 2026-12-22 after the review of Julián.** The tables below keep the state at 15:30 (Ecuador time), before the review of 18:00. The final result of each item is in [Result of the review](#result-of-the-review).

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

The practice of the Cloud Computing course shares the sprint but not its goal. Its evidence is in the repository `UCE-Cloud-Lab-2026/cloud-platforms-practice`. On 2026-12-22, GPW-178 to GPW-189, GPW-194 and GPW-195 are *Listo* in Jira, and GPW-190 to GPW-193 are *En curso*. Jhon confirmed the submission of the report to uvirtual (GPW-191). Heroku (GPW-190) was only built and run on a computer: it has no public QA or PROD, so its criteria are not met.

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
6. **2026-12-22, GPW-171.** Accepted with two deviations from its definition of done. The properties were set on Thursday 2026-12-17 at 11:50 instead of Wednesday at 14:00, and there is no screenshot with the property names, because that AWS page also shows the values in plain text. The review by Julián is the evidence that the properties work in QA.

## Recommendations for Sprint 5

Written by the Product Owner on 2026-12-17, after the instructor approved release 1.1.0 (#174). They are for **Joel, Scrum Master of Sprint 5**, so that the sprint planning turns each point into a Jira task with an owner, a spec and acceptance criteria. Nothing below is built yet.

### 1. Why: three mandatory requirements are not met

The instructor's requirements mark **12 API Gateway**, **13 Load Balancer** and **17 High availability** as mandatory in QA and in PROD. They were built in Sprint 2 on the lab accounts (GPW-113), but QA and PROD now run in the team AWS account as one Elastic Beanstalk instance each, with no load balancer and no API Gateway (GPW-196 left them out to save credits). The instructor asked us to add them following industry practice.

### Instructor's decision: one AWS account is enough

On 2026-12-17 Jhon asked the instructor whether QA and PROD can stay in the same AWS account, kept apart as they are today, instead of moving to two accounts. **The instructor said yes.** No task is needed for separate accounts or separate VPCs.

Today QA and PROD share the account and its default VPC, and each one has its own instance, security group (only port 80 open, no rule between the two), database, secrets, fixed IP and deploy role. **The new resources of this section must keep that separation:** one load balancer, API Gateway stage, database and broker per environment, with security groups that do not let QA reach PROD.

### 2. The domains of the instructor come first

On 2026-12-17 the instructor's workbook gave us `grupo2prod.programacionwebuce.net` and `grupo2qa.programacionwebuce.net`, served through Cloudflare. Checked that day: both answer over HTTPS and reach the right environment (PROD serves the build of 1.1.0, QA the build of 1.1.0-qa.371).

- **The domains stay when the infrastructure changes.** Today Cloudflare points them to the fixed IPs. With a load balancer, the instructor only changes the target of each record to the new address; nobody needs a new domain. The DNS is in the instructor's Cloudflare account, so each change is a request to him.
- **Task: add each domain to the allowed origins of its environment** (`APP_CORS_ALLOWED_ORIGINS`, which also feeds the WebSocket endpoint). Until then the pages load, but sign-in and bids are rejected: a `POST` with the domain as origin gets `403` today. It restarts the API once; in PROD it needs the agreement of the team.
- **Decide the official address** for the instructor, the README and the apps: the domains, not the IPs, because the IPs go away with the load balancer (point 5).
- **Cloudflare SSL mode.** Our servers answer plain HTTP on port 80 without redirecting, which is why our domains work in mode *Flexible* while other groups get a redirect loop. Keep it that way until the load balancer has a certificate (point 4).

### 3. The WebSocket stays apart from the API Gateway

The instructor recommends serving the real-time channel (`/ws`, STOMP) **separately**. Amazon API Gateway HTTP APIs do not carry WebSockets, and in Cloudflare each domain has **one** target, so `/api` and `/ws` cannot go to different places on the same domain. Today `/ws` works on our domains (checked: `101` on `grupo2qa.programacionwebuce.net/ws`) only because the whole domain still goes to one server.

The spec chooses one of these two options:

| | Option A (recommended): the AWS address of the API Gateway | Option B: one more subdomain per environment |
|---|---|---|
| Our domain points to | The load balancer: web and `/ws` | The API Gateway: web and `/api` |
| `/api` goes to | The API Gateway, through its own free address (`https://<id>.execute-api.us-east-1.amazonaws.com/<stage>`) | The same domain |
| `/ws` goes to | The same domain, through the load balancer | `grupo2qa-ws.programacionwebuce.net` and `grupo2prod-ws.programacionwebuce.net`, pointing to the load balancer |
| New request to the instructor | None (only the change of target of point 2) | Two new subdomains |
| Changes in the apps | The web calls the API on another origin: allow it in CORS and in the Content-Security-Policy. The apps already support a separate API address (`VITE_API_BASE_URL`, used in Sprint 2 by Android and Windows) | The apps need a separate WebSocket address in their build settings (a code change with its own spec) |

For option B, name the subdomains `grupo2qa-ws` and not `ws.grupo2qa`: the free Cloudflare certificate covers one level only (`*.programacionwebuce.net`), so `ws.grupo2qa...` would fail over HTTPS.

Message for the instructor if option B is chosen: *"Siguiendo su recomendación de separar el WebSocket, ¿podría crearnos dos subdominios más para el Grupo 2: grupo2qa-ws.programacionwebuce.net y grupo2prod-ws.programacionwebuce.net? Le pasaremos el destino de cada uno cuando tengamos el load balancer."*

Not recommended: a Network Load Balancer with our current Elastic IPs in front of the Application Load Balancer would avoid even the change of target, but it costs about USD 16 more a month per environment.

### 4. API Gateway and load balancer

- **Amazon API Gateway** (the AWS service, HTTP API) as the single entry point of `/api`, with the rate limits of GPW-113, in front of the load balancer.
- **An Application Load Balancer**, by changing each Beanstalk environment from single instance to load balanced, with **at least two instances in two Availability Zones** and auto scaling. This also covers GPW-150 (two API replicas) and requirement 17.
- Health check on `/health` (public). `/api/actuator/health` needs authentication.
- **No HTTP-to-HTTPS redirect on the load balancer while Cloudflare is in *Flexible* mode**, or we get the same redirect loop as other groups. The clean path is a certificate on the load balancer (AWS Certificate Manager) and Cloudflare in mode *Full (strict)*, so the traffic between Cloudflare and AWS is encrypted too.
- PROD over HTTPS through the domain may replace the Let's Encrypt approach of #162; Joel and the team decide.

### 5. What breaks with two instances, found in the code

These have to be solved **before** the second instance goes live:

| Today | What breaks with two instances | What the spec has to decide |
|---|---|---|
| Each instance runs its own PostgreSQL container (`infra/beanstalk/docker-compose.yml`) | Each instance would have its own data: a user or a bid would exist on one and not on the other | Move the database out of the instances (Amazon RDS, or another managed PostgreSQL) and migrate the QA and PROD data |
| The WebSocket uses Spring's in-memory broker (`enableSimpleBroker` in `WebSocketConfiguration`) | A bid placed on instance A is pushed only to buyers connected to A; buyers on B stop seeing the live price | A shared broker (for example Redis pub/sub or a STOMP relay), or sticky sessions as a stopgap |
| The sign-in limits keep their counters in memory (`InMemoryLoginAttempts`, `SignInLimitPerClient`) | The limits of 5 failures per e-mail and 20 per IP become per instance, so an attacker gets twice as many tries | Keep the counters in a shared store (Redis also counts as the cache database of requirement 11) |
| The closing and payment-retry jobs run on every instance (`ClosingScheduler`, `PaymentRetryScheduler`) | Both instances try to close the same auction and retry the same charge | Confirm with a test that the row locks (`SELECT ... FOR UPDATE`) already prevent a double close and a double charge, or add a job lock |
| Each environment has an Elastic IP | The load balancer releases it; the IPs in the instructor's workbook stop working | Move everyone to the domains first (point 2) and tell the instructor |

### 6. Cost, order and definition of done

- **Cost against the credits**, in the spec: a load balancer is about USD 16 to 20 a month per environment, plus the second instance, the managed database and the shared broker. Decide whether QA needs two instances or only PROD (the requirements mark both).
- **Order:** QA first. Only when QA passes the release checklist, repeat in PROD and then ask the instructor to change the records of `grupo2prod`.
- **Update** `infra/beanstalk/README.md`, `docs/architecture/as-built.md` (diagram and cost), the Postman environments and the release checklist (item 2.3 stops being *n/a*).
- **Done** means: the domain still answers, sign-in, bid, outbid notice, closing and charge pass in QA with two instances, and stopping one instance does not stop the app.

## Result of the review

The review took place on 2026-12-17 at 18:00. The instructor approved and merged the pull request `test` → `main` (#174) at 18:37 (Ecuador time). The PROD deployment ran at 18:47 and release [`v1.1.0`](https://github.com/jeyby99/subastas-en-vivo/releases/tag/v1.1.0) was published with the Android and Windows apps. Checked in PROD the same evening, read-only: the web app shows *Versión 1.1.0* and uses the real API, `/health` answers `200`, `/api/auth/me` without a session `401`, an unsigned Stripe event `400`, Swagger UI is off (`404`) and the WebSocket connects. Sentry and the Stripe charge stay off in PROD, as #174 states.

**Sprint goal: met in QA.** The two points that were open at 15:30 were checked by Julián the same day: the Android and Windows apps of `v1.1.0-qa.371` show an auction as sold, and an event of the API reached the Sentry project `live-auctions-api` with the environment `qa` (GPW-170, comment of 2026-12-17 at 16:37).

### Stories

| Story | Final result | Reason |
|---|---|---|
| GPW-59 US-01 Delivery pipeline | **Accepted** | Every criterion has evidence, AC2 since 2026-12-15, and the instructor approved #174 |
| GPW-60 US-02 Create an account | **Pending: acceptance by Steven** (GPW-129) | Approved by the instructor in #174. Jhon owns it, so Steven decides |
| GPW-62 US-04 Validate the token | **Pending: acceptance by Steven** (GPW-129) | As GPW-60; AC2 passed in the checklist (#172) |
| GPW-72 US-14 Place a bid | **Pending: acceptance by Steven** (GPW-129) | As GPW-60; AC1 passed in the checklist (#172) |
| GPW-81 US-23 Automatic closing | **Accepted** | AC1 passed in the checklist (#172) and the instructor approved #174 |
| GPW-82 US-24 Single winner | **Accepted** | Met in QA and approved by the instructor in #174 |
| GPW-83 US-25 Closed status and final price | **Accepted** | AC1 passed in the checklist (#172) and the instructor approved #174 |
| GPW-84 US-26 Automatic charge | **Not accepted; goes to Sprint 5** | The charge works in QA, but AC4 (the process for a declined charge) is not built. The criteria do not change |

### Tasks

| Task | Owner | Final result | Reason or what is left |
|---|---|---|---|
| GPW-129 Accept the Sprint 3 stories | Steven | **Done when #173 is merged** | The final result of each story is in #173, approved by Julián |
| GPW-140 GitHub releases | Jhon | **Done** | `v1.1.0` published on 2026-12-17 with the PROD APK and Windows app, after the instructor's approval |
| GPW-169 As-built architecture | Jhon | **Accepted** | #146 |
| GPW-170 Charging, Sentry, Swagger and the real API in QA | Julián | **Done in QA; pending: review of the evidence by Joel** | Criteria 1 to 6 are met (GPW-170, comment of 2026-12-17 at 16:37). Only the last item of the definition of done is open |
| GPW-171 QA properties | Jhon | **Accepted with two deviations** (decision 6) | The three criteria are met by their effect in QA (GPW-171, comment of 2026-12-17 at 16:39). |
| GPW-172 Scrum events and records | Julián | **Pending: retrospective** | Julián runs the retrospective, records it in Confluence and closes the sprint in Jira |
| GPW-173 Release 1.0.0 in PROD | Joel | **Partially accepted** (decision 1) | The version is on screen since 1.1.0. Missing: the changes requested in #158 |
| GPW-174 Tech Lead review | Joel | **Accepted** | Reviews and merges of the sprint; `dev` is protected |
| GPW-175 Release checklist in QA | Steven | **Done when #175 is merged** | Run on 2026-12-17. #175 replaces #172, whose branch name did not pass the check |
| GPW-176 Backlog, specs and this review | Jhon | **Done with the merge of this document** | Reviewer: Julián |
| GPW-196 QA and PROD with a fixed IP | Jhon | **Accepted** | First PROD deployment from the pipeline on 2026-12-17 (release 1.1.0). The read-only IAM user of the Tech Lead exists with MFA required |

### Goes to Sprint 5

To be moved in Jira when Sprint 5 is created on 2026-12-18:

- **GPW-84 US-26:** the process for a declined charge (AC4), with GPW-85 to GPW-90 of the backlog.
- **GPW-170:** only the review of the evidence by Joel.
- **The domains of the instructor:** add them to the allowed origins of each environment (see [Recommendations for Sprint 5](#recommendations-for-sprint-5), point 2).
- **API Gateway, load balancer and high availability** (requirements 12, 13 and 17): the task that Joel creates from the recommendations, with GPW-150.
- Not finished from this sprint, outside the plan: #162 (GPW-121, conflicts) and #161 (GPW-78, in review).
