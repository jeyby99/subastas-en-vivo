# GPW-110 — Build and push Docker images to Docker Hub per environment (qa, prod)

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Jhon |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-03 |
| Jira | GPW-110 |
| Requirements | Thursday 2026-12-03 delivery. OWASP A02 and A08 (`docs/security/owasp.md`) |

## Context

QA and PROD must run exactly the code that passed CI, and a bad release must be easy to undo. So the
pipeline builds one image of the API and one of the web app, tests and scans them, and pushes the
same images to Docker Hub. Each server pulls them with Docker Compose. The API sits behind the load
balancer of GPW-113.

## Domain model (DDD)

Not applicable: this task packages and ships the apps and does not change the auction domain.

## Acceptance criteria

1. **Given** `apps/api/Dockerfile` and `apps/web/Dockerfile`, **then** both are multi-stage builds
   and the final image runs as a non-root user (`app` for the API, UID 101 for Nginx).
2. **Given** a push to `test`, **when** the tests, the Trivy gate, E2E and the load test pass,
   **then** `live-auctions-api` and `live-auctions-web` are pushed to Docker Hub with the tags `qa`,
   `sha-<7 characters>` and the release version.
3. **Given** a push to `main`, **then** the same happens with the tag `prod` instead of `qa`.
4. **Given** a pull request or a push to `dev`, **then** the images are built and tested but never
   pushed.
5. **Given** `infra/compose.qa.yml` and `infra/compose.prod.yml`, **then** they pull both images from
   Docker Hub with `IMAGE_TAG` (default `qa` or `prod`), and run PostgreSQL, one API replica and the
   web app.
6. **Given** each environment, **then** it reads its settings from its own env file on the server
   (`qa.env`, `prod.env`, from the `.example` files), with its own database password and JWT secret.
   No secret is shared between QA and PROD or stored in the repository.
7. **Given** the API, **then** it runs **one replica** with its own host port (QA 8181, PROD 8281),
   which is the target of the load balancer of GPW-113. Each replica keeps its STOMP broker in memory,
   so with two a bid accepted by one replica would not reach the screens connected to the other
   (GPW-98). A second replica waits for the shared broker of Sprint 3.
8. **Given** a release whose new image does not become healthy, **then** the previous `IMAGE_TAG`
   comes back (see GPW-114).

## Contract

| Interface | Value |
|---|---|
| Images | `<DOCKERHUB_USERNAME>/live-auctions-api`, `<DOCKERHUB_USERNAME>/live-auctions-web` |
| Tags | `qa` or `prod` (moving), `sha-<commit>` (fixed, used to deploy and roll back), `<version>` |
| Server env file | `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `APP_JWT_SECRET`, `APP_CORS_ALLOWED_ORIGINS`, `DOCKERHUB_USERNAME`, `IMAGE_TAG` |
| Host ports | QA web 8091, API 8181; PROD web 8092, API 8281 |

## Plan

- Dockerfiles in `apps/api` and `apps/web`.
- Jobs `docker-image`, `api-image` and `publish-image` in `.github/workflows/ci-cd.yml`.
- `infra/compose.qa.yml`, `infra/compose.prod.yml` and their `.env.example` files.
- Risk: the server has little memory. Each service has a `mem_limit` (database 256 MB, API 384 MB,
  web 128 MB).

## Tasks

- [x] Multi-stage Dockerfiles with a non-root user.
- [x] Build, scan with Trivy and push on `test` and `main` only.
- [x] Compose files and env file examples for QA and PROD.
- [ ] First push with the `prod` tag, when pull request #80 reaches `main`.
- [ ] QA and PROD servers running both images through the load balancer (GPW-113).
- [ ] Jhon reviews.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Review of the Dockerfiles; `docker inspect` shows the user | Review |
| 2, 3, 4 | The `CI/CD` runs on a pull request, on `test` and on `main`, and the tags in Docker Hub | CI |
| 5, 6, 7 | `docker compose ... config` with the example env files; `docker compose ps` on the server shows one API replica | Manual |
| 8 | `deploy-web.sh` tests with an unhealthy release (16 checks) | Script test |

## Out of scope

- Creating the servers and the load balancer (GPW-113).
- An image registry other than Docker Hub.

## Open questions for the Product Owner

None. Change after approval: the Jira task asks for two API replicas, but the Product Owner decided on 2026-12-03 (review of the GPW-98 spec) that QA and PROD run one API replica until the STOMP broker is shared in Sprint 3 (criterion 7).
