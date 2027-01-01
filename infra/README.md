# infra

Containers and deployment definitions (Docker, AWS).

| Path | Purpose |
|---|---|
| `deploy/deploy-web.sh` | Runs on the EC2 server over SSH: deploys a web image, checks `/health` and rolls back on failure. For the lab servers only: since GPW-196 the pipeline deploys to [Elastic Beanstalk](beanstalk/README.md) |
| [`../compose.yaml`](../compose.yaml) | Full stack built from the repository, for any team member's machine: PostgreSQL with a read replica, Valkey, MongoDB, the API, the notification service (GPW-157) and the web app |
| `compose.local.yml` | PostgreSQL, its read replica, Valkey, MongoDB, the API and the notification service of `../compose.yaml`, without the web app, for developers who run the web app with Vite (`npx turbo run dev`). PostgreSQL is published on `127.0.0.1:5432`. See [Run the full stack locally](../README.md#run-the-full-stack-locally) (GPW-115) |
| `postgres/` | Files of the local databases: who can connect, and how the read replica starts (GPW-227) |
| `compose.qa.yml`, `compose.prod.yml` | Stack of each server: pulls the Docker Hub images of that environment and runs one API replica |
| `qa.env.example`, `prod.env.example` | Values each server needs. Copy to `qa.env` or `prod.env` on the server; those files are ignored by Git |
| [Cloudflare](../docs/security/cloudflare.md) | What Cloudflare does in front of the QA and PROD domains, how to check it and what is still open (GPW-147) |
| [`aws/`](aws/README.md) | AWS QA and PROD environments (GPW-113): CloudFormation template (EC2, load balancer, API Gateway) and the server bootstrap script |

Images (GPW-110):

| Image | Dockerfile | Runs as | Docker Hub tags |
|---|---|---|---|
| `live-auctions-web` | [`apps/web/Dockerfile`](../apps/web/Dockerfile): Node build stage, then Nginx | non-root (`ghcr.io/nginx/nginx-unprivileged`), port 8080, `/health` | `:qa` from `test`, `:prod` from `main`, and `:sha-<commit>` |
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

To call the contract without the API or the database, or to load sample auctions in the local database, see [`mock/README.md`](mock/README.md). For the sign-in of the staff with Keycloak, see [`keycloak/README.md`](keycloak/README.md).

For the e-mails of a closed auction with n8n, see [`n8n/README.md`](n8n/README.md).

Change the ports with `WEB_PORT` and `API_PORT` if 8080 or 8081 are taken, for example `WEB_PORT=8090 docker compose up --build`. Stop with `docker compose down`; add `-v` to delete the database. Flyway creates the schema when the API starts.

**Commands and queries (GPW-227).** The stack has two databases: `db` receives every write, and `db-replica` is a copy that PostgreSQL keeps up to date. The API reads the catalogue, an auction and its bids from the copy, with a cache in front (`cache`, Valkey, GPW-148) that keeps each answer for 30 seconds at most. A new auction, a bid, a close or a payment clears the cache, and for the next 5 seconds the primary answers what is not in it. A search with text never comes from the cache. The header `X-Read-Source` says who answered:

```bash
curl -sI -X GET http://localhost:8081/api/auctions | grep -i x-read-source    # replica, and cache the second time
docker compose stop cache                                                     # bids and publishing still work
curl -sI -X GET http://localhost:8081/api/auctions | grep -i x-read-source    # primary
docker compose start cache                                                    # used again after 30 seconds
```

A stopped Valkey refuses the connection, so nobody waits. A frozen one (`docker compose pause cache`) does not answer: one query waits a second and the next ones go to the primary, but **each bid waits up to one second** after its commit and before its event reaches the screens. The API must try to clear the cache each time, because the other instance may still be using it.

To show that nothing depends on the copy, start the API without the cache and stop the copy:

```bash
APP_VALKEY_URL= docker compose up -d api                                      # PowerShell: $env:APP_VALKEY_URL='' first
curl -sI -X GET http://localhost:8081/api/auctions | grep -i x-read-source    # replica
docker compose stop db-replica                                                # bids and publishing still work
curl -sI -X GET http://localhost:8081/api/auctions | grep -i x-read-source    # primary
docker compose start db-replica                                               # used again after 30 seconds
```

To measure the reads, run [`k6-api-reads.js`](../apps/web/load/k6-api-reads.js) in each of these states: `k6 run apps/web/load/k6-api-reads.js`. The workflow [`api-integration.yml`](../.github/workflows/api-integration.yml) compares the three. Measured on one computer on 2026-12-28, 20 people reading without a pause, average of two rounds of 15 seconds with the API already warm:

| Who answers | Requests per second | 95 % of the answers in |
|---|---|---|
| Cache | 10,590 | 3.0 ms |
| Replica | 6,860 | 5.2 ms |
| Primary | 5,300 | 6.7 ms |

The database had seven auctions and nothing else to do, so these numbers compare the three sources. They do not say how many people QA can serve.

**Audit trail (GPW-149).** The API also writes the story of each auction in MongoDB (`mongo`): its publication, bids (also the rejected ones), close, payments and end of the sale. It is a copy for reading; PostgreSQL has the record that counts. The staff reads it with `GET /api/admin/auctions/<id>/audit`, with Keycloak on ([how to get a token](keycloak/README.md)). Without Keycloak, read it inside the container:

```bash
docker compose exec mongo mongosh --quiet live_auctions --eval 'db.audit_events.find({auctionId: "<id>"}).sort({at: 1, version: 1, _id: 1})'
docker compose stop mongo                                                     # bids, closes and payments still work
docker compose logs api | grep -i "audit trail"                               # the log says that events are lost
```

Those events do not come back when MongoDB does. Start the API without the trail with `APP_MONGODB_URI= docker compose up -d api`. MongoDB is only in the local stack: QA and PROD do not have it.

**Search by meaning and assistant (GPW-153).** They need a key of Google Gemini and a second PostgreSQL with pgvector (`vectors`), so they are off until you ask for them. Create a free key at [aistudio.google.com](https://aistudio.google.com), without a billing account, and write it in a `.env` file next to `compose.yaml` (Git ignores it) as `APP_AI_API_KEY=...`. Then:

```bash
docker compose --profile assistant up --build -d
docker compose logs api | grep -i assistant          # nothing here means that nothing failed
docker compose stop vectors                          # both operations answer 503; bids and closes still work
```

Call the two operations of the tag *Assistant* in Swagger with the token of a user. Without the key they answer `503 ASSISTANT_UNAVAILABLE`. The texts go to Google, and in the free tier it can use them to improve its products: never write personal data. How it works: [embeddings.md](../docs/architecture/embeddings.md).

**Suggestion of the title and the description (GPW-152).** It uses the same key, and not the vector database: with the key in `.env`, a normal `docker compose up --build` has it. The photo goes to Google, with the same rule: never a photo of people. Without the key, `POST /api/auctions/suggestion` answers `503 SUGGESTION_UNAVAILABLE` and publishing works the same.

The database password in `compose.yaml` is for local use only. The web app of this stack uses the API, so the catalog starts empty: register a seller and publish an auction. After an update of the code, run `docker compose up --build` again, because the data source is chosen when the image is built.

If an image pull fails with `401 Unauthorized`, Docker has an old Docker Hub login stored. Run `docker logout` (public images do not need a login) or `docker login` again, then retry.

### On the QA and PROD servers

The CloudFormation stack of each environment ([aws/](aws/README.md)) creates the server and runs [`aws/bootstrap-al2023.sh`](aws/bootstrap-al2023.sh) at first boot: it installs Docker with the Compose plugin, writes the files below to `/opt/live-auctions` with a database password generated on the server, and starts the stack. To do the same by hand on another server, copy the compose file and its `.env` example to it, fill in the values (each environment has its own database password), then start the stack:

```bash
cp qa.env.example qa.env          # then edit qa.env
docker compose -f compose.qa.yml --env-file qa.env pull
docker compose -f compose.qa.yml --env-file qa.env up -d
```

| Service | QA port | PROD port | Load balancer target |
|---|---|---|---|
| `web` | 8091 | 8092 | web rule, health check `/health` |
| `api` (1 replica, see below) | 8181 | 8281 | API target group, health check `/actuator/health` |
| `db` (PostgreSQL 16) | not published | not published | — |

To run or roll back to a given release, set `IMAGE_TAG=sha-<commit>` in the `.env` file and run `up -d` again.

The API runs one replica until the STOMP broker is shared (Sprint 3). Each replica keeps its own in-memory broker, so with two replicas a bid accepted by one of them would not reach the screens connected to the other (GPW-98). The row lock of ADR-0002 keeps the bidding rules with one replica.

On the lab servers, `deploy/deploy-web.sh` deploys on port 8091 (QA) and 8092 (PROD). On a server that runs this Compose stack, it sets `IMAGE_TAG` to the new `sha-<commit>` tag and runs `up -d`, so the web app and the API move together; on a server without it, it runs the web image alone. Before starting the Compose stack on a server, stop that single container (`docker rm -f live-auctions-web-qa`), because both use the same port; the bootstrap script does it for you.

## AWS environments

Each environment is one CloudFormation stack, created from the console with [`aws/live-auctions-environment.yaml`](aws/live-auctions-environment.yaml), or around the current server with the **AWS environment** workflow (Actions tab). Step-by-step guide, security groups and costs: [aws/README.md](aws/README.md).

```mermaid
flowchart LR
    M[Android and desktop apps] -->|HTTPS| G[API Gateway HTTP API<br/>stage qa / prod, throttling]
    B[Browser] -->|HTTP| L
    G -->|/api/*| L[Application Load Balancer]
    L -->|web rule| W[web]
    L -->|/api/*, /ws| A[api x2]
    A --> D[(PostgreSQL)]
```

| Path through the load balancer | Target group | Health check |
|---|---|---|
| `/api/*`, `/ws`, `/ws/*`, `/actuator/health` | `live-auctions-<env>-api`: the API | `/actuator/health` |
| everything else | `live-auctions-<env>-web`: the web app | `/health` |

API Gateway sends `ANY /api/{proxy+}` and `GET /actuator/health` of its stage to the load balancer of the same environment, with a stage throttling limit of 50 requests per second (burst 100).

### AWS URLs

Copied from the **Outputs** tab of each stack. They change only if the stack is deleted and created again.

| | QA (`live-auctions-qa`) | PROD (`live-auctions-prod`) |
|---|---|---|
| API Gateway (`ApiGatewayUrl`, HTTPS, for the apps) | _pending_ | _pending_ |
| API health through API Gateway | `<ApiGatewayUrl>/actuator/health` | `<ApiGatewayUrl>/actuator/health` |
| Load balancer and web app (`LoadBalancerUrl`) | _pending_ | _pending_ |
| API health through the load balancer | `<LoadBalancerUrl>/actuator/health` | `<LoadBalancerUrl>/actuator/health` |

The server IPs are not listed here: they are in the stack outputs and in the `EC2_HOST` secret of each GitHub environment.

### Teardown

To stop paying for an environment, delete its stack in **CloudFormation > Stacks > Delete** or with the **AWS environment** workflow (action `delete`): it removes API Gateway, the load balancer, the server with its database (only if the stack created it), the Elastic IP and the security groups. Back up the database first if the data matters. Stopping the server only pauses the EC2 cost; the load balancer and the public IP keep costing. Details: [aws/README.md](aws/README.md#cost-and-teardown).

## Roll back

This section is for the lab servers. For QA and PROD on Elastic Beanstalk, see [beanstalk/README.md](beanstalk/README.md#deploy).

**Automatic.** A failed deployment leaves the previous version running. `deploy-web.sh` remembers the image that was running, starts the new one and checks `/health` for 30 seconds. If the new container does not start or never becomes healthy, the script starts the previous image again and ends with an error, while users keep the last good version.

**By hand.** Every image pushed to Docker Hub keeps its commit tag (`sha-<7 characters>`), so any earlier release can come back:

- **On the server.** Find the tag of the last good release, either in Docker Hub or in the GitHub release `vX.Y.Z-qa.<run>` or `vX.Y.Z` (older releases: `qa-<commit>` or `prod-<commit>`). Each image also has its version tag, for example `:1.2.0`. Then connect to the server and run the script with that tag:

  ```bash
  # QA (port 8091)
  bash deploy-web.sh <dockerhub-user>/live-auctions-web:sha-1a2b3c4 live-auctions-web-qa 8091
  # PROD (port 8092)
  bash deploy-web.sh <dockerhub-user>/live-auctions-web:sha-1a2b3c4 live-auctions-web-prod 8092
  ```

After a rollback, fix the problem in a `hotfix/GPW-<n>-<short-name>` branch, following [CONTRIBUTING.md](../CONTRIBUTING.md#hotfixes), and run the [release checklist](../docs/release/checklist.md) again.

The Android and Windows apps of each release stay attached to their GitHub release, so testers can also go back to the matching APK or `.exe`.
