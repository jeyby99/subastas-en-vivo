# infra

Containers and deployment definitions (Docker, AWS).

| Path | Purpose |
|---|---|
| `deploy/deploy-web.sh` | Runs on the EC2 server over SSH: deploys a web image, checks `/health` and rolls back on failure. Called by the CI/CD pipeline ([docs/ci-cd](../docs/ci-cd/README.md)). |
| [`../compose.yaml`](../compose.yaml) | Full stack built from the repository, for any team member's machine: PostgreSQL, the API and the web app |
| `compose.local.yml` | PostgreSQL and the API of `../compose.yaml` only, for developers who run the web app with Vite (`npx turbo run dev`). PostgreSQL is published on `127.0.0.1:5432`. See [Run the full stack locally](../README.md#run-the-full-stack-locally) (GPW-115) |
| `compose.qa.yml`, `compose.prod.yml` | Stack of each server: pulls the Docker Hub images of that environment and runs two API replicas |
| `qa.env.example`, `prod.env.example` | Values each server needs. Copy to `qa.env` or `prod.env` on the server; those files are ignored by Git |

Images (GPW-110):

| Image | Dockerfile | Runs as | Docker Hub tags |
|---|---|---|---|
| `live-auctions-web` | [`apps/web/Dockerfile`](../apps/web/Dockerfile): Node build stage, then Nginx | non-root (`nginx-unprivileged`), port 8080, `/health` | `:qa` from `test`, `:prod` from `main`, and `:sha-<commit>` |
| `live-auctions-api` | [`apps/api/Dockerfile`](../apps/api/Dockerfile): Maven build stage, then a Java 17 JRE | non-root user `app`, port 8080, `/actuator/health` | the same tags, pushed by the same pipeline run once `apps/api` exists |

Nginx in the web image serves the app and sends `/api/` and `/ws` (STOMP over WebSocket) to the `api` service of the Compose stack, so the browser talks to one origin.

## Docker Compose

### On your machine

Needs Docker Desktop (or Docker Engine with the Compose plugin). From the repository root:

```bash
docker compose up --build         # first run takes a few minutes: Maven and npm download their dependencies
```

| URL | What |
|---|---|
| http://localhost:8080 | Web app, with `/api` and `/ws` sent to the API |
| http://localhost:8081/api/auctions | API directly (only from this machine) |
| http://localhost:8081/actuator/health | API health |

Change the ports with `WEB_PORT` and `API_PORT` if 8080 or 8081 are taken, for example `WEB_PORT=8090 docker compose up --build`. Stop with `docker compose down`; add `-v` to delete the database. Flyway creates the schema when the API starts.

The database password in `compose.yaml` is for local use only. The web app still uses the in-browser mock until GPW-99 to GPW-101 connect it to the API.

If an image pull fails with `401 Unauthorized`, Docker has an old Docker Hub login stored. Run `docker logout` (public images do not need a login) or `docker login` again, then retry.

### On the QA and PROD servers

Each EC2 server (GPW-113) needs Docker with the Compose plugin. Copy the compose file and its `.env` example to the server, fill in the values (each environment has its own database password), then start the stack:

```bash
cp qa.env.example qa.env          # then edit qa.env
docker compose -f compose.qa.yml --env-file qa.env pull
docker compose -f compose.qa.yml --env-file qa.env up -d
```

| Service | QA port | PROD port | Load balancer target |
|---|---|---|---|
| `web` | 8091 | 8092 | web rule, health check `/health` |
| `api` (2 replicas) | 8181, 8182 | 8281, 8282 | API target group, health check `/actuator/health` |
| `db` (PostgreSQL 16) | not published | not published | — |

To run or roll back to a given release, set `IMAGE_TAG=sha-<commit>` in the `.env` file and run `up -d` again.

Today the pipeline still deploys the web image alone with `deploy/deploy-web.sh` on port 8091 (QA) and 8092 (PROD). Before starting the Compose stack on a server, stop that container (`docker rm -f live-auctions-web-qa`), because both use the same port. The pipeline moves to the Compose files once the API is merged (see [docs/ci-cd](../docs/ci-cd/README.md#next-steps)).

## Roll back

**Automatic.** A failed deployment leaves the previous version running. `deploy-web.sh` remembers the image that was running, starts the new one and checks `/health` for 30 seconds. If the new container does not start or never becomes healthy, the script starts the previous image again and the pipeline run fails, so the team sees it in red while users keep the last good version.

**By hand.** Every image pushed to Docker Hub keeps its commit tag (`sha-<7 characters>`), so any earlier release can come back. Choose one of these:

- **From GitHub (preferred).** Open the last good run of the `CI/CD` workflow on `test` (QA) or `main` (PROD) in the Actions tab and choose *Re-run all jobs*. The pipeline builds and deploys that commit again.
- **On the server.** Find the tag of the last good release, either in Docker Hub or in the GitHub release `qa-<commit>` or `prod-<commit>`. Then connect to the server and run the script with that tag:

  ```bash
  # QA (port 8091)
  bash deploy-web.sh <dockerhub-user>/live-auctions-web:sha-1a2b3c4 live-auctions-web-qa 8091
  # PROD (port 8092)
  bash deploy-web.sh <dockerhub-user>/live-auctions-web:sha-1a2b3c4 live-auctions-web-prod 8092
  ```

After a rollback, fix the problem in a `hotfix/GPW-<n>-<short-name>` branch, following [CONTRIBUTING.md](../CONTRIBUTING.md#hotfixes), and run the [release checklist](../docs/release/checklist.md) again.

The Android and Windows apps of each release stay attached to their GitHub release, so testers can also go back to the matching APK or `.exe`.
