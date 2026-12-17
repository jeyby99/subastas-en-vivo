# GPW-136 — Test the front-end and back-end integration with a Postman collection

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven Morales |
| Reviewer | Jhon Avila |
| Approved by (Product Owner) and date | Steven Morales (PO), 2026-12-08, to be confirmed by Jhon in the review |
| Jira | GPW-136 (epic GPW-58) |
| Requirements | Instructor request: integration tests with Postman; contract `docs/api/openapi.yaml` (GPW-94); SOAP example for the study of GPW-137 |

## Context

The web app and the API were connected for the first time in Sprint 2, and the connection was checked by hand on the last day. The instructor asked for Postman to test the integration. This task turns every call the web app makes (`apps/web/src/api/http/httpApi.ts`) into a request with tests, in a collection that anyone can import, and runs it with Newman in CI against the API started by Docker Compose, so a broken contract fails the pull request instead of the demo.

## Domain model (DDD)

Not a domain change. The collection exercises the Accounts, Catalog and Bidding contexts through their public contract only. The invariants it checks are those of ADR-0002: no bid on a closed auction, no bid from the seller, the minimum raise, and idempotent retries.

## Acceptance criteria

1. **Given** the local stack (`docker compose -f infra/compose.local.yml up`), **when** the collection runs in order with the `local` environment, **then** every test passes, in Postman and with `newman run`.
2. **Given** a clean database, **when** the collection runs twice in a row, **then** both runs pass: every run registers its own users with unique e-mails.
3. **Given** the login request, **when** it succeeds, **then** a test script saves the JWT in a collection variable, and the protected requests that follow send it as `Authorization: Bearer` without any manual step.
4. **Given** each request, **when** it runs, **then** its tests check the status code, the required fields of the response and, for errors, the `code` of the contract: `EMAIL_TAKEN`, `VALIDATION_ERROR`, `INVALID_CREDENTIALS`, `UNAUTHORIZED`, `NOT_FOUND`, `SELLER_CANNOT_BID`, `BID_TOO_LOW` and `AUCTION_CLOSED`.
5. **Given** the repository, **when** it is searched, **then** the collection and the environments hold no password, token or secret. The test password comes from a Postman variable, and when it is empty a pre-request script generates a random one for the run.
6. **Given** a pull request that changes `apps/api` or the collection, **when** CI runs, **then** a job starts the API with Docker Compose and runs the collection with Newman, and the pull request fails if any test fails.
7. **Given** the folder *SOAP example*, **when** it runs, **then** it sends one SOAP 1.1 envelope to a public SOAP service and checks the XML answer. CI does not run it, because it depends on an external service.

## Contract

| Interface | Change |
|---|---|
| `docs/api/postman/live-auctions.postman_collection.json` | New. Postman collection v2.1, one folder per context |
| `docs/api/postman/local.postman_environment.json`, `qa.postman_environment.json` | New. Only `baseUrl` and an empty `testPassword` |
| `.github/workflows/api-integration.yml` | New workflow: Docker Compose, then Newman |
| API, database, web app | No change |

## Plan

- **Collection folders**, in run order:
  1. *Accounts*: register seller and buyer, duplicate e-mail, invalid password, login (saves the JWT), wrong password, `me` with and without token.
  2. *Catalog*: publish (seller), invalid closing time, list with and without filters, detail, unknown id.
  3. *Bidding*: seller bids (403), first bid at the starting price (201), retry with the same key (200, same bid), bid below the minimum (409 with `params.minimum`), missing `Idempotency-Key` (400), bid history.
  4. *Closed auction*: publish an auction that closes in 61 seconds, wait for it, then bid (409 `AUCTION_CLOSED`). It is slow on purpose and runs last.
  5. *SOAP example*: `NumberToWords` of the public DataFlex `NumberConversion` service.
- **Variables**: `baseUrl` comes from the environment; the run values (`runId`, e-mails, tokens, ids, keys) are collection variables set by scripts, so nothing personal is saved in the files.
- **CI**: a separate workflow, so the main pipeline stays as it is. It runs `docker compose -f infra/compose.local.yml up --build --wait`, then `npx newman run` on the first four folders with `baseUrl=http://localhost:8081`, and keeps the Newman report.
- **Risks**:
  - *The API image build takes minutes*: the workflow runs only when `apps/api`, the collection or the Compose files change.
  - *The 61-second wait*: acceptable for one folder; it proves `AUCTION_CLOSED` without a test-only endpoint.
  - *QA has no API yet* (see `docs/release/2026-12-03-qa.md`): the `qa` environment is ready, and its run is recorded once Joel's QA stack is up.

## Tasks

- [ ] Collection with the five folders and their tests
- [ ] `local` and `qa` environments without secrets
- [ ] `docs/api/postman/README.md`: import, run in Postman, run with Newman
- [ ] Workflow with Docker Compose and Newman
- [ ] Run against QA when its API is up; spec status *Done*

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3, 4 | Newman run against the local stack: all tests green, and the report lists one test per checked code | CI job and manual run |
| 2 | Two Newman runs in a row against the same database | Manual |
| 5 | Search the files for `password`, `token` and `Bearer`: only variable names and the empty `testPassword` | Review |
| 6 | The workflow runs on this pull request and passes; a broken test makes it fail | CI |
| 7 | Run the folder *SOAP example* in Postman | Manual |

## Out of scope

- The Stripe webhook request: it is added when GPW-133 exists.
- STOMP events: Postman cannot subscribe to STOMP over WebSocket; they stay covered by `RealtimeEventsTest` and the Playwright tests.
- Load testing (k6 already covers the web image).

## Open questions for the Product Owner

None. Jhon (DevOps this sprint) confirms in the review the two choices of the plan: a separate workflow and the 61-second wait.
