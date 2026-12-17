# GPW-170 — Turn on Stripe charging, Sentry, Swagger UI and the real API for the Android and Windows apps in QA

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Julián Guevara (Scrum Master + DevOps) |
| Reviewer | Joel Paredes (Tech Lead) |
| Approved by (Product Owner) and date | Jhon Ávila, 2026-12-16 (GPW-176), with the decisions at the end of this document |
| Jira | GPW-170; sub-task GPW-171; stories GPW-84 (US-26), GPW-81 (US-23), GPW-83 (US-25) |
| Requirements | Course requirements 7 (payment gateway), 14 (webhooks), 16 (monitoring) and 18 (Swagger); built in GPW-133, GPW-142 and GPW-132; OWASP A02 and A09 (`docs/security/owasp.md`) |

## Context

Sprint 3 built three features that work locally but are off in QA:

- the charge of the winner in Stripe test mode, with a signed webhook (GPW-133);
- error monitoring with Sentry (GPW-142);
- Swagger UI behind its own login (GPW-132).

They are off because the QA API moved to Elastic Beanstalk in GPW-139, and the Beanstalk bundle [`infra/beanstalk/docker-compose.yml`](../../infra/beanstalk/docker-compose.yml) passes only the database, CORS and JWT variables to the API. As a result:

- auctions close without a charge;
- `/api/docs` answers `404`;
- the API sends nothing to Sentry.

The Android and Windows QA builds still show sample data. The repository variable `VITE_API_MODE_QA` is `http`, but `VITE_API_BASE_URL_QA` does not exist, so [`scripts/api-build-config.sh`](../../scripts/api-build-config.sh) falls back to mock mode.

This task is configuration and verification only. No application code changes. It makes the Sprint 3 stories demonstrable in QA before the release checklist (GPW-175) and the pull request to `main` (GPW-140).

### QA as it runs today (read on 13/12/2026)

| Part | Where | Notes |
|---|---|---|
| Web app (HTTPS) | CloudFront `https://d3c4b42o70et93.cloudfront.net` → S3 (GPW-138) | CSP `connect-src 'self' https://*.sentry.io` in `apps/web/nginx.conf` and the CloudFront response headers policy |
| API | Beanstalk `live-auctions-api-qa` (GPW-139), Jhon's AWS account, one `t3.micro`, Docker Compose with PostgreSQL | Plain HTTP on port 80. Reached over HTTPS only through CloudFront `/api/*` and `/ws*` (no cache, `AllViewerExceptHostHeader`) |
| API deployment | `ci-cd.yml` → `deploy-api-beanstalk.yml` on every push to `test`, through OIDC; swaps the image tag in the bundle | It never sees the environment properties |
| Environment properties | Set only by Jhon in the Beanstalk console (GPW-171) | Today: `POSTGRES_*`, `APP_JWT_SECRET` and `APP_CORS_ALLOWED_ORIGINS=https://d3c4b42o70et93.cloudfront.net` (`create-environment.sh`) |
| Apps | `android-apk` and `desktop-exe` jobs of `ci-cd.yml`, QA pre-release | Read `VITE_API_MODE_QA`, `VITE_API_BASE_URL_QA` and `VITE_SENTRY_DSN_QA`. The last two do not exist yet |

## Domain model (DDD)

- **Bounded context:** no domain change. The task turns on configuration around Payments, Bidding (closing and outcome), Realtime and the developer tooling.
- **Invariants that must keep holding in QA:**
  - one PaymentIntent per attempt (idempotency key = attempt id);
  - only a correctly signed Stripe event changes anything;
  - the same event is applied at most once;
  - the auction becomes `SOLD` only after `payment_intent.succeeded`;
  - the API refuses to start with a key that is not `sk_test_…`.

  All of these come from the approved spec GPW-133.
- **Domain events:** none new. `AuctionClosed`, `PaymentSucceeded` and `PaymentFailed` start flowing in QA.

## Acceptance criteria

These are the criteria of GPW-170, made testable. Criteria 7 and 8 make explicit two conditions the others depend on.

1. **Given** QA, **when** an auction with bids closes:
   - a PaymentIntent in Stripe **test mode** is created for the final price, in USD cents;
   - Stripe delivers the signed `payment_intent.succeeded` to `https://d3c4b42o70et93.cloudfront.net/api/webhooks/stripe`, and it answers `200`;
   - the auction shows as sold, with `paymentStatus` `SUCCEEDED`, on the web app, the Android APK and the Windows app.
2. **Given** QA, **when** Stripe sends a correctly signed event that the platform did not create (`stripe trigger payment_intent.payment_failed`), **then** the webhook answers `200` and changes nothing.

   The failure path itself (payment `FAILED`, outcome stays `PENDING`) cannot be produced in QA without a code change: the API always pays with `pm_card_visa`. It stays covered by the integration test of GPW-133 criterion 3. See *Open questions*.
3. **Given** a webhook call with no `Stripe-Signature` or a wrong one, **then** QA answers `400` and changes nothing.
4. **Given** an error forced in QA in the API and in the web app, **then** both appear in Sentry within one minute with `environment=qa`, and the alert e-mail of GPW-142 arrives.
5. **Given** QA through CloudFront (HTTPS):
   - without credentials, `/api/docs` answers `401` with `WWW-Authenticate: Basic`;
   - with the QA docs login, Swagger UI lists every endpoint;
   - a JWT sent instead of the docs login does not open the docs.
6. **Given** the QA pre-release, **then** the APK and the Windows app call the QA API (`VITE_API_BASE_URL_QA`), not sample data:
   - their requests are accepted by CORS;
   - their live updates (`/ws`) connect.
7. **Given** the repository, the workflow logs, Jira, Confluence and the evidence, **then** no key, secret, password or DSN value appears in any of them.
8. **Given** PROD, **then** nothing changes:
   - `infra/compose.prod.yml` and the PROD variables are not touched;
   - payments stay off and Swagger stays off.

   GPW-167 waits for HTTPS in PROD (GPW-121), and HTTP Basic over plain HTTP is not allowed.

## Contract

| Interface | Change |
|---|---|
| `infra/beanstalk/docker-compose.yml` (api service) | Adds `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, `SENTRY_DSN`, `SENTRY_ENVIRONMENT`, `APP_DOCS_ENABLED`, `APP_DOCS_USER`, `APP_DOCS_PASSWORD` and `APP_MONITORING_STARTUP_CHECK`. Each one is `${NAME:-<default>}`; the defaults below keep every feature off |
| Beanstalk environment properties (GPW-171, Jhon) | The 7 properties of GPW-171. **Plus one change found while writing this spec:** `APP_CORS_ALLOWED_ORIGINS` must also list `https://localhost` (Android) and `app://web` (Windows). Without them, criterion 6 fails on CORS. See *Open questions* |
| Repository variables (GitHub, needs admin) | New `VITE_API_BASE_URL_QA=https://d3c4b42o70et93.cloudfront.net` (not secret, HTTPS, so the Android app can call it) and `VITE_SENTRY_DSN_QA` (the DSN of the web Sentry project) |
| Stripe Dashboard, test mode | New webhook endpoint `https://d3c4b42o70et93.cloudfront.net/api/webhooks/stripe` for `payment_intent.succeeded` and `payment_intent.payment_failed` |
| Content-Security-Policy | No change. The web build calls its own origin. The app builds add the API origin and `wss://` host through `appContentSecurityPolicy(VITE_API_BASE_URL)` (`apps/web/src/csp.ts`). `https://*.sentry.io` is already allowed in Nginx, CloudFront and `csp.ts` |
| API code, endpoints, `docs/api/openapi.yaml` | No change |

### Variables of the QA API

| Name | Default in the bundle | Secret | Set by |
|---|---|---|---|
| `STRIPE_SECRET_KEY` | empty (no charge) | Yes, `sk_test_…` only | Jhon, property (GPW-171) |
| `STRIPE_WEBHOOK_SECRET` | empty (every webhook `400`) | Yes, `whsec_…` of the QA endpoint | Jhon, property |
| `SENTRY_DSN` | empty (Sentry off) | Not a password, kept out of Git | Jhon, property |
| `SENTRY_ENVIRONMENT` | `qa` | No | Bundle default; a property may repeat it |
| `APP_DOCS_ENABLED` | `false` (docs `404`) | No | Jhon, property `true` |
| `APP_DOCS_USER` | empty | No | Jhon, property |
| `APP_DOCS_PASSWORD` | empty | Yes | Jhon, property |
| `APP_MONITORING_STARTUP_CHECK` | `false` | No | Jhon, `true` for one restart during the Sentry check, then `false` |

## Plan

1. **Spec and approval (Mon).** This document, approved by the Product Owner (GPW-176) and reviewed by the Tech Lead before any code pull request.
2. **Stripe webhook (Mon, Julián, outside the repository).**
   - In the Stripe Dashboard, test mode only, create the endpoint above for the two events.
   - Its signing secret goes to Jhon only through the agreed private channel, never in the team chat, Jira, Confluence or Git.
   - The Stripe test secret key follows the same path.
3. **Pull request to `dev` (Tue morning, Julián), branch `chore/GPW-170-qa-integrations`.**
   - Edit the api service of `infra/beanstalk/docker-compose.yml` as in the contract. The defaults keep every feature off, so merging before GPW-171 cannot break QA.
   - Update `infra/beanstalk/README.md`: properties, where each value comes from, the Stripe endpoint, the CORS list and the checks of this spec. Point `infra/qa.env.example` to it, so it no longer says `<ApiGatewayUrl>`.
   - Add a line to `docs/ci-cd/README.md` about `VITE_API_BASE_URL_QA` and `VITE_SENTRY_DSN_QA`.
4. **Properties (Tue 19:00, Jhon, GPW-171).** Jhon sets the 7 properties and the CORS change. He waits for health to return to Green and shares a screenshot that shows names only.
5. **Repository variables (Tue, Joel or another repository admin).** Create `VITE_API_BASE_URL_QA` and `VITE_SENTRY_DSN_QA`. Julián has write access only, not admin.
6. **Promotion (Wed, GPW-174).** After Joel approves, `dev` → `test`. The pipeline:
   - deploys the new bundle to Beanstalk;
   - builds the QA web with `VITE_SENTRY_DSN`;
   - builds the APK and the Windows app with the real API.

   No manual change on the server.
7. **Verification (Wed 15:30–17:30, Julián).** Run the test plan below, record the evidence in GPW-170, and report *QA ready* or the blocker at the 18:00 checkpoint (GPW-172).

## Secrets management

- **Where values are created:**
  - The Stripe test key and the webhook secret come from the Stripe Dashboard in test mode.
  - The Sentry DSNs come from the Sentry projects of GPW-142.
  - The docs password is generated with `openssl rand -base64 24`, preferably by Jhon inside CloudShell of his account, as `create-environment.sh` already does for the other secrets. That way it never leaves the account.
- **Where values live:**
  - The API values exist only as Beanstalk environment properties.
  - The web DSN exists only as a GitHub variable.
  - The CI deploy job never reads them; it only changes the image tag.
- **How values move:** only through the agreed private channel, from the person who creates them to Jhon. The values are never posted in the team chat, Jira, Confluence, pull requests, commits, workflow logs or screenshots.
- **Evidence:** screenshots show property names, never values, and Stripe ids are cropped. The Sentry check uses the generic message of GPW-142.
- **Guards already in the code:**
  - The API refuses to start with a Stripe key that is not `sk_test_…`.
  - `api-build-config.sh` rejects a DSN that is not `sentry.io` and gives it only to deployment builds.
  - Gitleaks runs in CI.

## Tasks

- [x] Spec approved by the Product Owner (GPW-176), reviewed by Joel
- [ ] Stripe test-mode webhook endpoint registered; secrets handed to Jhon privately
- [ ] Pull request: `infra/beanstalk/docker-compose.yml`, `infra/beanstalk/README.md`, `infra/qa.env.example`, `docs/ci-cd/README.md`
- [ ] GPW-171 properties and the CORS change applied by Jhon; health Green
- [ ] `VITE_API_BASE_URL_QA` and `VITE_SENTRY_DSN_QA` created by a repository admin
- [ ] `dev` → `test` after Joel's approval; pipeline green
- [ ] Test plan run in QA; evidence in GPW-170; spec status *Done*

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| Bundle | `docker compose -f infra/beanstalk/docker-compose.yml config` with no variables set: valid, docs off, Stripe and Sentry empty. With dummy values: they reach the api service | CI step or manual run in the pull request |
| 1 | Web app in QA: create a short auction, bid with a second user, wait for the close. Then check: the Stripe test dashboard shows the PaymentIntent for the final price; the webhook delivery log shows `200`; the auction is *Sold* on web, APK and Windows | Manual, end to end |
| 2 | `stripe trigger payment_intent.payment_failed` with the Stripe CLI, sent to the QA endpoint: delivery `200`, nothing changes. The failure path is shown by the GPW-133 integration test run in CI | Manual and existing integration test |
| 3 | `curl -i -X POST https://d3c4b42o70et93.cloudfront.net/api/webhooks/stripe -d '{}'` gives `400`; nothing changes in the database | Manual |
| 4 | Web: in the browser console of QA, `setTimeout(() => { throw new Error('GPW-170 web check') })`. API: one restart with `APP_MONITORING_STARTUP_CHECK=true`, then `false`. Both events appear in Sentry with `environment=qa`, and the alert e-mail arrives | Manual |
| 5 | `curl -i https://d3c4b42o70et93.cloudfront.net/api/docs` gives `401` with `WWW-Authenticate: Basic`; with the login, Swagger UI lists every endpoint; with `Authorization: Bearer <JWT>`, `401` | Manual |
| 6 | Install the QA pre-release APK and Windows app; open an auction; the network calls go to the CloudFront API, a bid appears live on the web app | Manual |
| 7 | `git grep` for `sk_test_`, `whsec_`, `sentry.io/` and the docs user outside `docs/`: nothing. Gitleaks green. Every screenshot reviewed before upload | CI and manual |
| 8 | `git diff` shows no change to `infra/compose.prod.yml`; PROD `/api/docs` unchanged; no PROD variable created | Review |
| Regression | Postman collection (Newman) against QA after the deployment, as in `api-integration.yml` | Automated |

## Rollback

- **Bad bundle or API that will not start** (for example, a wrong Stripe key format):
  - The Beanstalk deployment job already fails if Beanstalk rolls back.
  - By hand: Elastic Beanstalk > Applications > `live-auctions` > Application versions, choose the previous version, **Deploy** (`infra/beanstalk/README.md`).
  - Or revert the pull request on `dev` and promote again.
- **A feature misbehaves in QA:** Jhon clears its property, which turns that feature off without a new version:
  - Stripe: empty `STRIPE_SECRET_KEY` means auctions close without a charge.
  - Swagger: `APP_DOCS_ENABLED=false`.
  - Sentry: empty `SENTRY_DSN`.
- **Unexpected webhook traffic:** disable the endpoint in the Stripe Dashboard. Then Stripe stops sending, and pending payments stay `PENDING`.
- **Apps:** delete `VITE_API_BASE_URL_QA`; the next QA build goes back to sample data.
- **Leaked secret:** rotate it at the source (Stripe key roll, new webhook secret, new docs password, new Sentry key), update the property, and record the incident in the Sprint 4 record. Remove the leaked copy wherever it appeared.

## Evidence required (comment on GPW-170, no secret values)

1. Stripe test dashboard: the PaymentIntent of the demo auction (amount and status), with ids cropped, and the webhook delivery with `200`.
2. The sold auction on the web app, the Android APK and the Windows app.
3. Sentry: the web and API check events with `environment=qa`, and the alert e-mail (address cropped).
4. Terminal output of the `/api/docs` checks (`401`, `200` with the login, `401` with a JWT), with credentials not shown.
5. GPW-171 screenshot with property names only, and the green pipeline run of the promotion to `test`.
6. Newman report against QA.

## Dependencies

- **Blocked by:**
  - GPW-176 (Jhon: approval of this spec);
  - GPW-174 (Joel: review and `dev` → `test`);
  - GPW-171 (Jhon: properties, plus the CORS change);
  - a repository admin for the two GitHub variables;
  - Jhon's Beanstalk environment and CloudFront kept running during Sprint 4.
- **Blocks:** GPW-175 (release checklist) and GPW-140 (pull request to `main`).
- **Related:** GPW-84, GPW-81, GPW-83, GPW-132, GPW-133, GPW-139, GPW-142, GPW-167, GPW-121.

## Out of scope

- Any change in PROD, including payments and Swagger (GPW-167 waits for GPW-121).
- New application code, endpoints or database migrations.
- Real cards, card verification, the recovery window and refunds (GPW-133 out of scope).
- Sentry for the native shells themselves, source maps, tracing and replay (GPW-142 out of scope).
- Restricting the Beanstalk HTTP address to CloudFront (see *Risks*).

## Risks

| Risk | Mitigation |
|---|---|
| The Beanstalk address is plain HTTP and public, so `/api/docs` could be opened there with the Basic login over HTTP | The team uses only the CloudFront HTTPS address, and the README says so. A lasting fix restricts the security group to the CloudFront origin-facing prefix list (Jhon's account) and is proposed for the backlog |
| CORS without the app origins | Covered by the CORS change in GPW-171; checked by criterion 6 |
| Stripe delivers the webhook while the environment restarts | Stripe retries failed deliveries automatically, and a delivery can be resent from the Dashboard. Each event is applied once (`provider_events`) |
| t3.micro memory with Sentry and Stripe on | No new container; the API keeps its 512 MiB limit. Watch health after GPW-171 |
| QA environment stopped or out of credits during the week | Agreed in the Sprint 4 record: keep QA on only while GPW-170 and GPW-175 need it, check cost daily |

## Implementation notes (2026-12-16)

Found while building the pull request, after GPW-196 moved QA and PROD to one shared bundle. The
acceptance criteria do not change.

- **The bundle now serves PROD too.** Every default still keeps its feature off, and PROD sets none of
  the eight properties. `scripts/check-beanstalk-bundle.sh` proves both cases in CI (job *Beanstalk
  bundle - safe defaults*), and both Beanstalk deployments wait for it. `SENTRY_ENVIRONMENT` keeps the
  approved default `qa`; the README says that any other environment that sets `SENTRY_DSN` sets it too.
- **Order in QA.** `create-environment.sh qa` (GPW-196) already sets `APP_DOCS_ENABLED=true`, and the
  API refuses to start with docs on and no login. So "merging before GPW-171 cannot break QA" holds for
  `dev`, but **the promotion to `test` must wait until GPW-171 sets `APP_DOCS_USER` and
  `APP_DOCS_PASSWORD`**. Otherwise the QA API does not start and the deployment job fails.
- **CORS** for the apps was already applied by GPW-196; checked on 2026-12-16 through CloudFront:
  `https://localhost` and `app://web` answer `200`, an unknown origin `403`.
- **QA before the change** (2026-12-16, through CloudFront): `/api/docs` `404`, unsigned webhook `400`,
  `/ws` handshake `101`, `/api/auctions` `200`.

## Open questions, answered by the Product Owner (2026-12-16)

1. **CORS:** may GPW-171 include the change to `APP_CORS_ALLOWED_ORIGINS` (adding `https://localhost,app://web`) as an eighth property?
   **Yes.** It is already applied: GPW-196 added both origins to QA on 2026-12-15, and QA answers them with `200`.
2. **GitHub variables:** who creates `VITE_API_BASE_URL_QA` and `VITE_SENTRY_DSN_QA`?
   **Joel**, as the repository admin.
3. **Docs password:** may Jhon generate it in CloudShell, so it never leaves the AWS account?
   **Yes.** Julián only has to send Jhon the Stripe and Sentry values, through the private channel.
4. **Failed payment demo:** is the GPW-133 integration test enough evidence for the failure path (criterion 2)?
   **Yes**, for this task. Criterion 2 still needs the signed event that changes nothing in QA. This decision does not change the criteria of US-26 (GPW-84).
