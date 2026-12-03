# GPW-114 — Automate CI/CD: checks on every PR, deploy test to QA and main to PROD

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Jhon |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-03 |
| Jira | GPW-114 |
| Requirements | Thursday 2026-12-03 delivery. OWASP A03 and A08 (`docs/security/owasp.md`). Release checklist of GPW-118 |

## Context

Four people merge into one monorepo with three apps: web, Android and desktop. Every change must be
built and tested before it is merged, and QA and PROD must get only reviewed code. The branch model
is dev → test (QA) → main (PROD) for all three apps. This task automates the path from a pull
request to a running environment, with a way back when a release fails.

## Domain model (DDD)

Not applicable: this task automates builds and deployments and does not change the auction domain.

## Acceptance criteria

1. **Given** a pull request to `dev`, `test` or `main`, **then** CI checks the title and branch name,
   type-checks and unit-tests the web app, builds and tests the API with Maven (with PostgreSQL in
   Testcontainers), builds and scans both images, runs the E2E and load tests and builds the QA and
   PROD Android apps and the Windows app.
2. **Given** `test` and `main`, **then** they accept changes only through a pull request with one
   approval and the required checks green (branch protection, GPW-124).
3. **Given** a merge into `test`, **then** the images are pushed with the `qa` tag (GPW-110), QA is
   deployed, and the QA APK and Windows app are attached to the GitHub release `vX.Y.Z-qa.<run>`.
4. **Given** a merge into `main`, **then** the same happens for PROD with the `prod` tag, after a
   reviewer approves the `production` GitHub environment, and the release is `vX.Y.Z` with the signed
   APK (GPW-125).
5. **Given** a release that does not become healthy, **when** the deploy script checks `/health` and
   `/api/auctions`, **then** the previous version keeps running (or comes back) and the pipeline run
   fails.
6. **Given** a server that runs the Compose stack, **then** the deployment moves the web app and both
   API replicas together to the new `sha-<commit>` tag; if the images cannot be pulled, nothing
   running is touched.
7. **Given** two deployments to the same environment, **then** they never run at the same time.
8. `infra/README.md` explains how to roll back, and `CONTRIBUTING.md` explains the flow and the
   `hotfix/GPW-<n>-<short-name>` branch.

## Contract

| Interface | Value |
|---|---|
| Workflows | `ci-cd.yml` (build, test, push, deploy, release), `deploy-web.yml` (deploy over SSH), `pr-checks.yml` (title and branch), `aws-environment.yml` (GPW-113) |
| GitHub environments | `qa` (branch `test`), `production` (branch `main`, required reviewer) |
| Environment secrets and variables | `EC2_HOST`, `EC2_USER`, `EC2_SSH_KEY`; `APP_PORT`, `PUBLIC_URL` |
| Repository secrets and variables | `DOCKERHUB_TOKEN`, `SONAR_TOKEN`, Android signing secrets; `DOCKERHUB_USERNAME` |
| Releases | `vX.Y.Z-qa.<run>` (pre-release) and `vX.Y.Z`, computed from the pull request titles |

## Plan

- `.github/workflows/ci-cd.yml`: jobs version, web unit tests, API tests, SonarCloud, images with the
  Trivy gate, Android, desktop, E2E, load test, push, deploy QA or PROD, and release.
- `infra/deploy/deploy-web.sh`: deploys one web container, or the whole Compose stack when the server
  has it (pull request #87), and rolls back on failure.
- `docs/ci-cd/README.md`, `infra/README.md` (roll back) and `CONTRIBUTING.md` (flow and hotfixes).
- Risk: an admin can merge without approval. That is allowed only for an emergency and must be
  explained in the pull request (`CONTRIBUTING.md`).

## Tasks

- [x] One branch model for web, Android and desktop, with protected `test` and `main`.
- [x] CI on every pull request through Turborepo.
- [x] Merge into `test`: push `qa`, deploy QA, QA release with the APK and the Windows app.
- [x] Rollback in `deploy-web.sh` and how to roll back by hand in `infra/README.md`.
- [x] Flow and hotfix branch in `CONTRIBUTING.md`.
- [ ] Merge into `main` (pull request #80): push `prod`, deploy PROD, release `v1.0.0`.
- [ ] Jhon reviews.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Checks of any open pull request | CI |
| 2 | Branch protection settings; a pull request without approval shows `REVIEW_REQUIRED` | Manual |
| 3 | Run of `CI/CD` on `test` and the QA release | CI |
| 4 | Run of `CI/CD` on `main` after pull request #80 | CI |
| 5, 6 | `deploy-web.sh` with `docker`, `sudo` and `curl` stubbed (16 checks) | Script test |
| 7 | Concurrency group `deploy-<environment>` in both workflows | Review |
| 8 | Review of `infra/README.md` and `CONTRIBUTING.md` | Review |

## Out of scope

- Creating the load balancer and API Gateway (GPW-113).
- Publishing the Android app to an app store.

## Open questions for the Product Owner

- None.
