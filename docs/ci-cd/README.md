# CI/CD with GitHub Actions

Jira: GPW-103 (story US-01, GPW-59). Workflows: [`.github/workflows/ci-cd.yml`](../../.github/workflows/ci-cd.yml) and the reusable [`deploy-api-beanstalk.yml`](../../.github/workflows/deploy-api-beanstalk.yml) and [`deploy-web-s3.yml`](../../.github/workflows/deploy-web-s3.yml). QA and PROD run on Elastic Beanstalk in the team AWS account (GPW-196, see [infra/beanstalk](../../infra/beanstalk/README.md)); the pipeline no longer deploys to the AWS Academy lab. The load balancer and API Gateway of the lab are created and deleted by hand with [`.github/workflows/aws-environment.yml`](../../.github/workflows/aws-environment.yml) (GPW-113, see [infra/aws](../../infra/aws/README.md#create-and-delete-with-github-actions)).

## Pipeline

```mermaid
flowchart LR
    subgraph S1[1. Quality]
        U[Web: npm audit + typecheck +<br/>unit tests + coverage]
        A[API: Maven verify]
        S[SonarCloud]
    end
    U --> S
    S -->|on main, the gate must pass| P
    U --> B[2. Build<br/>Docker images +<br/>Trivy scan]
    A --> B
    B --> E[3. E2E / functional<br/>Playwright]
    B --> L[3. Load test<br/>k6]
    E --> P[4. Push to<br/>Docker Hub]
    L --> P
    P -->|branch test| QA[5. Deploy QA<br/>Beanstalk]
    P -->|branch main| AP{{Manual approval}} --> PROD[5. Deploy PROD<br/>Beanstalk]
    E -->|branch test| S3[5. Deploy QA web<br/>S3 + CloudFront]
    L --> S3
    QA --> R[6. GitHub release<br/>APK + desktop installers]
    PROD --> R
```

| Stage | Job | What it does | Runs on |
|---|---|---|---|
| 0 | `version` | Works out the release version `MAJOR.MINOR.PATCH` from the pull request titles merged since the last `vX.Y.Z` tag (see [Versioning](#versioning)) and keeps the release notes | every push and PR |
| 1 | `web-unit-tests` | `npm ci`, then `npm audit` (fails on a high or critical advisory in the app dependencies; advisories in build tools go to the job summary as a warning), TypeScript check and Vitest unit tests with V8 coverage through Turborepo (`turbo run typecheck`, `turbo run test:coverage`) | every push and PR |
| 1 | `api-tests` | Downloads the libraries with up to three tries (`apps/api/scripts/download-dependencies.sh`, also used by the API image), then `mvn verify` in `apps/api` (unit and Testcontainers integration tests). Skipped with a notice while `apps/api/pom.xml` does not exist | every push and PR |
| 1 | `sonarcloud` | Static analysis, coverage and quality gate. On `main` a failed gate stops the publication and PROD (see [Quality gate before PROD](#quality-gate-before-prod)); elsewhere it is only reported. Skipped with a warning if SonarCloud is not configured, except on `main`, where it fails | every push and same-repo PR |
| 2 | `docker-image` | Builds `apps/web/Dockerfile` once (Vite mode `qa`, or `production` on `main`; mock data or the API, see [API of each environment](#api-of-each-environment)), scans it with Trivy (report of high and critical findings in the job summary; fails on a critical finding that has a fix) and keeps it as a run artifact | every push and PR |
| 2 | `api-image` | Builds `apps/api/Dockerfile` (multi-stage, non-root) once, scans it with Trivy like the web image and keeps it as a run artifact. Skipped with a notice while `apps/api/pom.xml` does not exist | every push and PR |
| 2 | `android-apk` | Builds the web app in Vite mode `qa` or `production`, with the API of that environment (see [API of each environment](#api-of-each-environment)), copies it into `apps/mobile` with Capacitor and builds `LiveAuctions-QA-<version>.apk` (debug) and `LiveAuctions-PROD-<version>.apk` (release, signed, checked with `apksigner verify`), with the release version as `versionName` and `versionCode`. Download them from the run's artifacts. See [release signing](../../apps/mobile/README.md#release-signing) | every push and PR |
| 2 | `desktop-exe` | On a Windows runner, builds the web app with the API of that environment and packages `apps/desktop` as `LiveAuctions-QA-<version>-setup.exe` (or `LiveAuctions-PROD-...` for `main`). Then it installs, starts and uninstalls the app | every push and PR |
| 2 | `desktop-mac` | The same on a macOS runner: a `.dmg` for Apple silicon and one for Intel (GPW-221). It checks the signature of both and starts the first one | every push and PR |
| 3 | `e2e-tests` | Starts that image and runs Playwright on desktop and mobile viewports: health, browse, search, deep link, sign-in and bid rules | every push and PR |
| 3 | `load-tests` | Starts that image and runs k6 with 20 virtual users. Fails if more than 1% of requests fail or p95 > 500 ms | every push and PR |
| 4 | `publish-image` | Pushes **the same tested images** to Docker Hub as `live-auctions-web` and `live-auctions-api`, each tagged `:qa` or `:prod`, `:sha-<commit>` and the release version (`:1.2.0` on `main`, `:1.2.0-qa.<run>` on `test`) | push to `test` or `main` |
| 5 | `deploy-api-beanstalk` | Writes the `sha-<commit>` tags of the web and API images into the Beanstalk bundle, deploys it to `live-auctions-api-qa` and checks the running version, `/health` and `/api/auctions` on its fixed IP | push to `test` |
| 5 | `deploy-qa-s3` | Builds the web app for QA, uploads it to S3 and refreshes CloudFront (HTTPS address of QA, GPW-138) | push to `test` |
| 5 | `deploy-prod-beanstalk` | Same as `deploy-api-beanstalk`, on `live-auctions-prod`. The `production` environment waits for a reviewer to approve | push to `main` |
| 6 | `release-apps` | After a successful Beanstalk deployment of that environment, creates the GitHub release `vX.Y.Z` (PROD) or `vX.Y.Z-qa.<run>` (QA, pre-release) with the list of changes, and attaches the APK and the desktop installers of that environment | push to `test` or `main` |

Pull requests run stages 1 to 3: nothing is published or deployed from a PR. The existing `PR checks` workflow still validates PR titles and branch names (except on Dependabot PRs).

## Quality gate before PROD

On a push to `main`, `sonarcloud` waits for the quality gate and `publish-image` needs that job (GPW-168):

| SonarCloud on `main` | Result |
|---|---|
| The gate passes | The images are published and PROD waits for its reviewer, as before |
| The gate fails | The run fails: no image, no PROD deployment, no release. PROD keeps the version it had |
| It does not answer, or its token or keys are missing | The same: the run fails with a message instead of deploying without the check |

To continue after a failed gate, open the link in the `Scan` step, fix the finding in a pull request and release again. If SonarCloud was down, use **Re-run failed jobs**. On `test` a failed scan is a warning, so an outage does not stop QA.

The gate also asks for 80% coverage on new code, not only for security, so check its result in the pull request to `main` before merging.

## Versioning

Every release has one version number, `MAJOR.MINOR.PATCH`, used by the Android APKs (`versionName`), the Windows app (file properties and file name), the Docker images (tag) and the GitHub release (tag and title). Nobody types it: the `version` job works it out with [`scripts/release-version.sh`](../../scripts/release-version.sh) from the titles of the pull requests merged since the last PROD release tag `vX.Y.Z`. That is why PR titles must follow the format in [CONTRIBUTING.md](../../CONTRIBUTING.md#commits-conventional-commits).

| Number | Meaning | Raised when the pull requests since the last release include | Example |
|---|---|---|---|
| MAJOR | Main version | a breaking change: `!` before the colon in the title, e.g. `feat(GPW-130)!: replace the bid API` | 1.4.2 -> 2.0.0 |
| MINOR | New features | at least one `feat(...)` | 1.4.2 -> 1.5.0 |
| PATCH | Fixes | only `fix(...)`, `docs`, `chore`, `ci` and the other types | 1.4.2 -> 1.4.3 |

Only the largest change counts: a release with three fixes and one feature raises MINOR once. The first PROD release is `1.0.0`.

| Run | Version | GitHub release | Example |
|---|---|---|---|
| Push to `main` (PROD) | `X.Y.Z` | `vX.Y.Z`, marked as latest | `v1.0.0` with `LiveAuctions-PROD-1.0.0.apk` and `LiveAuctions-PROD-1.0.0-setup.exe` |
| Push to `test` (QA) | `X.Y.Z-qa.<run>`: the version PROD will get, plus the run number | `vX.Y.Z-qa.<run>`, pre-release | `v1.0.0-qa.57` with `LiveAuctions-QA-1.0.0-qa.57.apk` |
| Pull request, `dev`, manual run | `X.Y.Z-dev.<run>` | none, run artifacts only | `LiveAuctions-PROD-1.0.0-dev.60.apk` |

The Android `versionCode` is `MAJOR * 1000000 + MINOR * 1000 + PATCH` (1.2.3 -> 1002003), so each new release installs over the previous one. MINOR and PATCH must stay below 1000.

The `version` job summary shows the version and the list of changes, and the release notes are that same list. To see the version a branch would get, run `bash scripts/release-version.sh dev 0` in Git Bash (it needs the tags: `git fetch --tags`).

**On screen (GPW-197).** The footer of the web, Android and Windows apps shows that same version, so anyone can tell which release is running: `Versión 1.1.0` in PROD, `Versión 1.1.0-qa.<run>` in QA. The `docker-image`, `android-apk`, `desktop-exe` and `deploy-qa-s3` jobs pass it to the web build as `VITE_APP_VERSION`. A build without it, such as a local one, says `Versión de desarrollo`.

Releases before versioning (`qa-<commit>`, `prod-<commit>`) keep their old names.

### Rule for stable releases

- **One release per stable version, only from `main`.** The pipeline creates it after a successful PROD deployment; nobody creates it by hand. The `-qa.<run>` pre-releases are not stable versions.
- **Never without the instructor's approval.** The pull request `test` -> `main` is opened only after the [release checklist](../release/checklist.md) passes in QA. Only the instructor approves and merges it.
- **Notes.** The pipeline writes the list of changes. The owner of the release then adds the known issues and the link to the sprint review.

## Dependency and image scans

OWASP A03, GPW-123. See [the OWASP mapping](../security/owasp.md#a03-software-supply-chain-failures) for the reasons.

| Tool | Where | Blocks the pipeline when |
|---|---|---|
| Dependabot version updates | [`.github/dependabot.yml`](../../.github/dependabot.yml): npm (root workspaces, `apps/landing`, `apps/cms`), Maven (`apps/api`), Docker (`apps/web`, `apps/api`), GitHub Actions. Weekly PRs into `dev`, minor and patch updates grouped | Never: it opens PRs, which run this pipeline like any other change |
| `npm audit` | `web-unit-tests` job | An app dependency has a high or critical advisory. Build tools are only reported |
| Trivy | `docker-image` and `api-image` jobs, on the image file, before the E2E tests and the push | The image has a critical vulnerability with a fixed version available |

To read the findings, open the run and then the job's **Summary**.

- A failing `npm audit`: run `npm audit` locally, then `npm audit fix` (never `--force` without reading what it changes), or wait for the Dependabot PR.
- A failing Trivy gate: rebuild on a newer base image (the Dependabot Docker PR), or update the package named in the report.
- The Actions cache (10 GB for the whole repository): pull requests do not store Docker layers or Trivy databases, they reuse those of their base branch. A run started by hand on another branch does not store them either. The layers are stored from `dev`, `test` and `main`, and the Trivy databases once a week from `dev`. To empty it: `gh cache delete --all`; the next runs create it again.
- Dependabot alerts and security updates are turned on in **Settings > Code security** by a repository admin.

## One-time setup (repository admin)

Secrets are entered only in GitHub (**Settings > Secrets and variables > Actions**) and never in the repository.

### Repository secrets and variables

| Kind | Name | Value |
|---|---|---|
| Variable | `DOCKERHUB_USERNAME` | Docker Hub user or organization that owns `live-auctions-web` and `live-auctions-api` |
| Secret | `DOCKERHUB_TOKEN` | Docker Hub access token with *Read & Write* permission (Docker Hub > Account settings > Personal access tokens) |
| Secret | `SONAR_TOKEN` | SonarCloud token (My Account > Security) |
| Variable | `SONAR_ORGANIZATION` | SonarCloud organization key |
| Variable | `SONAR_PROJECT_KEY` | SonarCloud project key |
| Secret | `ANDROID_KEYSTORE_BASE64` | Release keystore of the Android app, in base64 |
| Secret | `ANDROID_KEYSTORE_PASSWORD` | Its password |
| Secret | `ANDROID_KEY_ALIAS` | Alias of the release key |
| Secret | `ANDROID_KEY_PASSWORD` | Password of the release key |
| Variable | `VITE_SENTRY_DSN_QA` | DSN of the Sentry project `live-auctions-web`, for QA builds; see [Monitoring (Sentry)](#monitoring-sentry) |
| Variable | `VITE_SENTRY_DSN_PROD` | Same DSN, for PROD builds |
| Variable | `BEANSTALK_ENVIRONMENT_QA`, `APP_DOMAIN_QA`, `API_GATEWAY_URL_QA` and the same with `_PROD` | Optional. Where the API is deployed and which addresses are checked; see [the environment with two instances](../../infra/beanstalk/README.md#deploy-to-the-environment-with-two-instances-gpw-200) |

The API of each environment is set with four more repository variables, described in [API of each environment](#api-of-each-environment).

Create the four Android secrets with the commands in [apps/mobile/README.md](../../apps/mobile/README.md#create-the-key-and-the-secrets-once-repository-admin). Without them, the PROD APK is signed with a throwaway key and the run shows a warning.

In SonarCloud, turn off *Automatic Analysis* for the project (Administration > Analysis Method), because the analysis runs in GitHub Actions.

### Environments

Create two environments in **Settings > Environments**:

| Environment | Protection | Secrets and variables |
|---|---|---|
| `qa` | Deployment branches: `test` only | None for the pipeline |
| `production` | Required reviewers (for example the instructor or the Tech Lead); deployment branches: `main` only | None for the pipeline |

The deployments need no secrets in these environments. Each job gets temporary AWS credentials through OIDC, from an IAM role that trusts only its own GitHub environment: `live-auctions-web-qa-deploy` for `qa` and `live-auctions-prod-deploy` for `production`. The role, the Beanstalk environment and the bucket are inputs in `ci-cd.yml`; the database password and the JWT key are environment properties of Beanstalk.

**Lab only.** The pipeline no longer uses `EC2_HOST`, `EC2_USER`, `EC2_SSH_KEY`, `APP_PORT` and `PUBLIC_URL`. Only the **AWS environment** workflow, run by hand, still reads the three `EC2_*` secrets, with `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` and `AWS_SESSION_TOKEN` (from **AWS Details**, they expire with each lab session) and the optional `AWS_REGION` and `AWS_INSTANCE_ID`. See [infra/aws](../../infra/aws/README.md#create-and-delete-with-github-actions). When the lab is closed for good, a repository admin can delete all of them.

Required reviewers on a private repository need a paid GitHub plan; on a public repository they are free.

### API of each environment

GPW-100, decision 3 of [the spec](../specs/GPW-100-catalog-api.md#decisions). Every build that ships (the web image, the Android APKs and the Windows app) chooses its data source and API address at build time. The values are public configuration, so they are Actions **variables**, not secrets, and there are no `.env.qa` or `.env.production` files in the repository.

| Variable (repository) | Value | Used by |
|---|---|---|
| `VITE_API_MODE_QA` | `http` for the real API. Unset, empty or `mock`: sample data | QA web image, QA APK, QA Windows app |
| `VITE_API_BASE_URL_QA` | HTTPS address of the QA API, no trailing `/`: `https://grupo2qa.programacionwebuce.net` (GPW-202). The CloudFront address of GPW-170, `https://d3c4b42o70et93.cloudfront.net`, reaches the same API and also works. Not the fixed IP: it is plain HTTP, which the Android app blocks | QA APK and QA Windows app |
| `VITE_WEB_API_BASE_URL_QA` | API Gateway of QA (GPW-205), for example `https://abc123.execute-api.us-east-1.amazonaws.com/qa`. Unset: the page calls `/api` on its own origin, as before the gateway | QA web image. Not the S3 build: CloudFront sends `/api` to the gateway |
| `VITE_WS_BASE_URL_QA` | The domain, `https://grupo2qa.programacionwebuce.net`, when `VITE_API_BASE_URL_QA` is the API Gateway, which does not carry WebSockets (GPW-205). Unset: `/ws` goes to `VITE_API_BASE_URL_QA` | QA APK and QA Windows app |
| `VITE_API_MODE_PROD` | Same as QA | PROD web image, PROD APK, PROD Windows app |
| `VITE_API_BASE_URL_PROD` | HTTPS address of the PROD API, no trailing `/`: `https://grupo2prod.programacionwebuce.net` (GPW-202). While it is unset, the PROD apps keep the sample data | PROD APK and PROD Windows app |
| `VITE_WEB_API_BASE_URL_PROD`, `VITE_WS_BASE_URL_PROD` | Same as QA, with the PROD gateway and `https://grupo2prod.programacionwebuce.net` | PROD web image; PROD APK and PROD Windows app |

- **QA (GPW-170):** `VITE_API_MODE_QA` is `http`. A repository admin creates `VITE_API_BASE_URL_QA` and `VITE_SENTRY_DSN_QA` (DSN of `live-auctions-web`); the next push to `test` builds the APK and the Windows app against the QA API, and the QA web image with Sentry on. Their origins (`https://localhost`, `app://web`) are already allowed by QA (GPW-196).
- **Nothing set: every build stays in mock mode**, as in Sprint 1. Each build job writes the mode it used to its summary.
- The browser calls `/ws` on its own origin, always. It calls `/api` there too, until `VITE_WEB_API_BASE_URL_<env>` has the API Gateway of the environment (GPW-205). The header of Nginx, the same in every environment, allows any API Gateway of `us-east-1`; the `<meta>` tag of the build allows only the one it was built with, and the browser applies both. The rest of `connect-src` is `'self'`, plus `https://*.sentry.io` for the error reports (GPW-142) and `https://api.stripe.com` for the card form (GPW-66).
- **Only the builds that deploy use `http`**: a push to `test` (QA) or `main` (PROD). Pull requests and `dev` always build with sample data, so the E2E tests, which run the web image without an API, keep their data. On a deployment build in `http` mode the E2E job skips the tests tagged `@mock-data` (list, search, detail and bid) and still runs the health, header, CSP and `/api` and `/ws` checks against the image that is pushed.
- The apps need the address. In `http` mode without `VITE_API_BASE_URL_<env>`, an app build keeps the sample data and the job shows a warning, so the web app can use the real API before the apps have an HTTPS address for that environment. A build fails if the address is not an `http(s)://` URL, and warns if it is not HTTPS (the Android app blocks mixed content). The CSP `<meta>` tag of ADR-0004 (GPW-126) reads the same variables, so the apps' `connect-src` allows those addresses.
- Which values a run uses: the PROD ones for the web image on a push to `main`, for the PROD APK on every run, and for the Windows app on `main` and on pull requests into `main`; the QA ones everywhere else, including pull requests into `dev`.
- They are **repository** variables, not variables of the `qa` and `production` environments, because GitHub gives environment variables only to jobs that deploy to that environment. `production` accepts only `main` and waits for a reviewer, and the PROD APK is built on every pull request, so the build jobs cannot use it.
- Before turning `VITE_API_MODE_<env>` to `http`, the Beanstalk environment must be running the API, or the deployed web app gets `502` on `/api`. Running the E2E tests against the real API, so that the `@mock-data` tests also run on deployment builds, is a next step.
- The logic is in [`scripts/api-build-config.sh`](../../scripts/api-build-config.sh). To build locally with the real API, see [`apps/web/.env.example`](../../apps/web/.env.example).

## Monitoring (Sentry)

Errors of the web app (browser, Android and desktop) and of the API go to Sentry, which e-mails the team when a new kind of error appears (GPW-142, [spec](../specs/GPW-142-sentry.md)). Course requirement 16; OWASP A09.

**Set-up, once (free plan).**
1. Create a Sentry organisation and two projects: `live-auctions-web` (platform *React*) and `live-auctions-api` (platform *Spring Boot*).
2. In each project: *Settings > Client Keys (DSN)* gives the DSN. A DSN only lets someone send events to the project, but it is still kept in variables, never in the repository.
3. Web: set the repository variables `VITE_SENTRY_DSN_QA` and `VITE_SENTRY_DSN_PROD` to the DSN of `live-auctions-web`. The next push to `test` or `main` builds it in.
4. API: set the environment property `SENTRY_DSN` of the Beanstalk environment to the DSN of `live-auctions-api` (QA: GPW-171, by the account owner; see [infra/beanstalk](../../infra/beanstalk/README.md#payments-monitoring-and-api-docs-in-qa-gpw-170)). `SENTRY_ENVIRONMENT` defaults to `qa` in the Beanstalk bundle; any other environment that sets `SENTRY_DSN` sets it too. The lab Compose files (`qa.env`, `prod.env`) already set it to `qa` or `prod`.
5. Alerts: in each project, *Alerts > Create Alert > Issues*, "A new issue is created", action "Send a notification to the team" by e-mail.

**What is sent.**
- Web (`apps/web/src/monitoring.ts`): unhandled errors, rejected promises and React render errors, with the environment (`qa` or `production`) and the commit. No user, cookies, headers, request bodies, query strings or local variables; a `beforeSend` hook also replaces e-mail addresses and tokens. No tracing and no session replay.
- API (`application.properties`): every `ERROR` log, which includes each unexpected exception (`ApiExceptionHandler`). No personal data and no request bodies. No tracing.
- Only deployment builds (a push to `test` or `main`) get the web DSN, so pull requests, `dev` and their E2E runs send nothing. Without a DSN, both apps run with Sentry off.
- The Content-Security-Policy allows `https://*.sentry.io` in `connect-src` (Nginx header and `<meta>` tag), so the DSN must be a `sentry.io` one; the build fails otherwise.

**Check an environment.**
1. Web: open the deployed app, open the browser console and run `setTimeout(() => { throw new Error('GPW-142 web check') })`.
2. API: set the environment property `APP_MONITORING_STARTUP_CHECK=true` (Beanstalk restarts the API), then set it back to `false`. The API logs "Sentry check from live-auctions-api" at `ERROR`.
3. Both events appear in Sentry within a minute with environment `qa` (or `production` / `prod`), and the alert e-mail arrives.

## Run the same checks locally

From the repository root (Windows PowerShell: use `npm.cmd`):

```bash
npm ci
npm run typecheck -w live-auctions-web
npm run test:coverage -w live-auctions-web
docker build -f apps/web/Dockerfile -t live-auctions-web:ci .
docker run -d --name web -p 8080:8080 live-auctions-web:ci
npx --workspace live-auctions-web playwright install chromium
E2E_BASE_URL=http://127.0.0.1:8080 npm run test:e2e -w live-auctions-web
k6 run apps/web/load/k6-smoke.js
```

Pull requests that change the API or the web app also run [`api-integration.yml`](../../.github/workflows/api-integration.yml) against the real API and database: the Postman collections, the load tests of the auctions ([`k6-auctions.js`](../../apps/web/load/k6-auctions.js), [`k6-live-room.js`](../../apps/web/load/k6-live-room.js) and [`k6-bids-at-once.js`](../../apps/web/load/k6-bids-at-once.js)) and the full flow in the browser (GPW-236).

## Rollback

If a new version does not start, Beanstalk goes back to the previous one by itself. The job then sees that the running version is not the new one and fails, so the run shows red and no GitHub release is created. If the version runs but `/health` or `/api/auctions` does not answer, the job also fails, but the new version stays: roll it back by hand.

If the app answers but the health of the environment is not green after two minutes, the job passes with a warning, and its summary has the causes that AWS gives. Read them before the next deployment.

By hand, to any earlier version: see **Roll back** in [infra/beanstalk](../../infra/beanstalk/README.md#deploy).

## Next steps

- When `apps/api` is merged: add its source folder to `sonar-project.properties`.
- Delete the AWS environment automatically after some hours (for example a timer inside AWS), because a scheduled GitHub run cannot use expired lab credentials.
