# apps/api

Backend API built with **Java 17 and Spring Boot**: REST endpoints, WebSocket (STOMP) for real-time bids, security with JWT.

Architecture: hexagonal (ports and adapters), see [ADR-0003](../../docs/architecture/adr/0003-hexagonal-api.md). The REST and realtime contract is [`docs/api/openapi.yaml`](../../docs/api/openapi.yaml).

## API documentation (Swagger UI)

The API serves Swagger UI at `/api/docs` and the generated OpenAPI document at `/api/docs/openapi.json` (GPW-132). Both are behind their own HTTP Basic login, separate from the users' JWT. They are off unless the environment sets `APP_DOCS_ENABLED=true`, so PROD answers `404`.

| Environment | URL | Docs login |
|---|---|---|
| Local stack (`docker compose up`) | http://localhost:8081/api/docs | User `docs`, password `local-only-docs-password` (set in `compose.yaml`, local only) |
| QA | `http://<load-balancer-dns>/api/docs` | User `docs`; the password is generated on the QA server. Read it there with `sudo grep APP_DOCS_ /opt/live-auctions/qa.env` |
| PROD | n/a | The docs are off: `404` |

To call a protected endpoint from Swagger UI:

1. Open **Auth → POST /api/auth/login**, choose *Try it out*, send an e-mail and password, and copy `token` from the response.
2. Choose **Authorize** (top right), paste the token (without `Bearer`) and confirm.
3. Call the endpoint, for example **Bids → POST /api/auctions/{id}/bids** with an `Idempotency-Key` header. Swagger UI sends `Authorization: Bearer <token>`.

The generated document must match `docs/api/openapi.yaml`: `OpenApiContractTest` fails when a controller or the contract changes alone.

| Variable | Default | Meaning |
|---|---|---|
| `APP_DOCS_ENABLED` | `false` | Serves Swagger UI and the OpenAPI document |
| `APP_DOCS_USER` | empty | Docs login user. Required when the docs are on |
| `APP_DOCS_PASSWORD` | empty | Docs login password. Required when the docs are on; never in Git |

## Tests

`./mvnw verify` runs the unit tests and the integration tests against PostgreSQL 17 in Docker (Testcontainers), so Docker must be running.
