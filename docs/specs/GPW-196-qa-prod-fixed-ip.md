# GPW-196 — Run QA and PROD in the team AWS account with a fixed IP each

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila |
| Reviewer | Joel Paredes (Tech Lead) |
| Approved by (Product Owner) and date | Steven Morales, 2026-12-14 (Jhon is the Product Owner of Sprint 4 and the owner of this task, so he does not approve his own spec, as in GPW-176). Reviewed by Joel Paredes, 2026-12-14 |
| Jira | GPW-196 (epic GPW-58) |
| Requirements | AWS hosting (requirement 6), QA and PROD environments (instructor request of 14/12) |

## Context

The instructor collects the QA and PROD address of every group in a shared workbook (sheet "CloudFlare"). Group 2 lists the AWS Academy lab server, `32.199.131.132`, ports `8091` (QA) and `8093` (PROD). The lab server answers only while a lab session runs, so most of the time the instructor finds both addresses down.

On 14/12 Joel asked to run both environments in the team AWS account (account `876875539579`, owned by Jhon), which keeps running without a lab session and has enough free-plan credits for the semester, and to give the instructor one address per environment.

Today the team account runs only part of QA: the web app on S3 and CloudFront (GPW-138) and the API on Elastic Beanstalk (GPW-139). The Beanstalk address serves the API only, and CloudFront has a host name, not an IP. PROD does not exist in the team account.

## Domain model (DDD)

Not applicable: this task changes where the app runs, not the domain.

## Acceptance criteria

1. **Given** the QA environment, **when** `http://<QA IP>/`, `http://<QA IP>/api/auctions` and `http://<QA IP>/health` are opened, **then** the web app, the API and the health check answer `200` from the same address, and a user signs in and places a bid.
2. **Given** the PROD environment, **when** the same paths are opened on `http://<PROD IP>/`, **then** they answer `200` and the app is release 1.0.0 (the code the instructor approved in pull request #147), with no Sprint 3 code.
3. **Given** two browser windows on the same auction, **when** one places a bid, **then** the other sees it without reloading, in QA and in PROD (WebSocket through the same address).
4. **Given** a new version of each environment is deployed, **then** its IP stays the same.
5. **Given** a push to `test`, **when** the pipeline finishes, **then** QA runs the images of that commit, as it does today. **Given** PROD, **then** it only ever runs images tagged `prod`, which the pipeline builds from `main`.
6. **Given** the repository, Jira, Confluence, the team chat and the run logs, **then** no database password, JWT key or AWS key appears in them. GitHub reaches AWS only through OIDC, and the PROD role trusts only the `production` environment of GitHub.
7. **Given** the HTTPS address of QA, `https://d3c4b42o70et93.cloudfront.net`, **then** it keeps working, with `/api` and `/ws` going to the same QA environment.
8. **Given** a teammate who works on QA or PROD, **then** they sign in to the AWS console with their own IAM user and MFA, never with the account owner's credentials, and they can only manage the two Beanstalk environments, the web bucket and the CloudFront distribution. Every action is recorded in CloudTrail under their name.
9. **Given** the monthly cost goes over USD 50, **then** AWS Budgets e-mails the account owner.
10. **Given** the workbook, **then** the Group 2 row lists both IPs, and `infra/beanstalk/README.md` lists the cost per day, how to roll back and how to delete both environments.

## Contract

| Interface | Change |
|---|---|
| Bundle `infra/beanstalk/docker-compose.yml` | Adds the `web` container (the Nginx image of `apps/web`, already used on the lab servers). It publishes port 80 and forwards `/api` and `/ws` to the `api` container, which no longer publishes a port. One bundle for both environments; the image tag is set per environment |
| Beanstalk environments | `live-auctions-api-qa` (exists) and a new `live-auctions-prod`, both single instance |
| Environment properties of PROD | `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `APP_JWT_SECRET` (new values, different from QA), `APP_CORS_ALLOWED_ORIGINS` (the PROD IP and the Android and Windows apps), `APP_DOCS_ENABLED=false` (GPW-167) |
| Environment property of QA | `APP_CORS_ALLOWED_ORIGINS` adds `http://<QA IP>` and the Android (`https://localhost`) and Windows (`app://web`) apps to the CloudFront address |
| IAM | New role `live-auctions-prod-deploy`, trusted only by the `production` environment of the repository, allowed to update only the PROD environment |
| CI | New job "Deploy PROD to Beanstalk" in `ci-cd.yml`, on push to `main`, in the `production` environment (it waits for the instructor or the reviewer of that environment). The lab jobs `deploy-qa` and `deploy-prod` are removed, and the GitHub release depends on the two Beanstalk jobs (decision on question 4) |

## Plan

| Piece | Decision |
|---|---|
| Fixed IP | A single-instance Beanstalk environment gets an Elastic IP. It stays while the environment exists, also across new versions and restarts. It changes only if the environment is terminated or rebuilt |
| Whole app on one address | Nginx in the `web` container serves the app and forwards `/api` and `/ws`, as on the lab servers (`apps/web/nginx.conf`, upstream `api:8080`). No CloudFront needed for the IP addresses |
| Instance | `t3.small` (2 GiB) for both: three containers do not fit well in the 1 GiB of `t3.micro`. Memory limits: PostgreSQL 256 MiB, API 512 MiB, web 64 MiB |
| PROD contents | Images tagged `prod`, built by the pipeline from `main` (run 49017086597 of release 1.0.0 already pushed them). PROD is created once with the creation script and those images; after that, only the pipeline of `main` updates it |
| When PROD updates itself | The new PROD job lives in `dev` and reaches `main` with the next release that the instructor approves. Until then PROD stays on release 1.0.0, which is correct: PROD runs only what was approved |
| Lab servers | Replaced by the team account (decision on question 4). The pipeline stops deploying to them; GPW-173 (Joel) uses them one last time to publish release 1.0.0 |
| HTTPS | Out of scope: both IPs answer on HTTP, port 80. If the instructor puts Cloudflare in front of the IPs, Cloudflare gives HTTPS; then its host names are added to `APP_CORS_ALLOWED_ORIGINS` |
| Cost | Free-plan credits, not real money. About USD 0.65 a day per environment (`t3.small`, its public IPv4 and an 8 GiB disk), so about USD 40 a month for both. With USD 180 of credits that is over four months. CloudFront and S3 stay in the free tier |
| Team access | An IAM group `live-auctions-devops` with a policy limited to the two environments, the web bucket and the distribution, and an MFA condition. One IAM user per teammate who needs it (console only, no access keys), each with a password the teammate sets on first sign-in. Nobody gets the root user or the owner's password. Changes to the app keep going through the pipeline; the console is for checking health, logs and environment properties |
| Cost alert | An AWS Budgets monthly budget of USD 50 with an e-mail alert at 80 % and 100 % |
| Rollback | QA: deploy the previous application version from the Beanstalk console or re-run the previous pipeline. PROD: redeploy the previous `prod` version. The database volume is kept in both cases |

## Tasks

- [ ] Spec approved (Steven) and reviewed (Joel).
- [ ] Bundle: add the `web` container; the `api` container stops publishing port 80.
- [ ] QA: new version through the pipeline (`dev` → `test`); add the QA IP to `APP_CORS_ALLOWED_ORIGINS`; move QA to `t3.small` if memory is short.
- [ ] PROD: role `live-auctions-prod-deploy`; environment `live-auctions-prod` created with the `prod` images; its properties generated by the creation script, never typed into a chat.
- [ ] CI: job "Deploy PROD to Beanstalk" on push to `main`, in the `production` environment.
- [ ] IAM group `live-auctions-devops`, its policy and one user per teammate who asks for access; AWS Budgets alert.
- [ ] Checks of the test plan with evidence in GPW-196; both IPs in the workbook.
- [ ] `infra/beanstalk/README.md`: both environments, cost, rollback and deletion.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2 | `curl -i` on the three paths of each IP; sign in and bid in a browser | Manual |
| 3 | Two windows on the same auction, in QA and in PROD | Manual |
| 4 | IP before and after a new version | Manual |
| 5 | Pipeline run on `test`; the running version and image tags of each environment in the console | CI, manual |
| 6 | Search the repository and the run logs; the trust policy of the PROD role | Manual |
| 7 | Sign in and bid on the CloudFront address | Manual |
| 8 | A teammate signs in with MFA, sees the environments, and is denied on another service (for example EC2 outside Beanstalk or IAM) | Manual |
| 9 | The budget and its alert in the Billing console | Manual |
| 10 | The workbook row and the README | Manual |

## Out of scope

- HTTPS on the IP addresses, and a domain of our own (GPW-121).
- A load balancer, auto scaling and Amazon RDS (cost).
- Deleting the lab servers (GPW-173 uses them one last time).
- Swagger UI in PROD (GPW-167: off until HTTPS).

## Open questions

Approved with these questions open. Until Joel answers 3, the plan uses its default.

1. Does the instructor need a bare IP, or is a host name also fine? The plan gives IPs, which work for both cases.
2. Will the instructor put Cloudflare in front of the IPs? If so, the host names he creates go into `APP_CORS_ALLOWED_ORIGINS`.
3. Which teammates need console access, and to which environment? Default: no IAM user is created until a teammate asks; access is read and operate (health, logs, restart), not delete.
4. Joel: after this, should GPW-173 still deploy release 1.0.0 to the lab, or does PROD in the team account replace it? **Answered by Joel on 2026-12-15 (review of pull request #157):** the team account replaces the lab for QA and PROD, because the lab credits are almost gone. GPW-173 publishes release 1.0.0 in one last lab session.
