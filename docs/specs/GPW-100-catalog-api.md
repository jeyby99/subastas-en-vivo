# GPW-100 — Connect the auction list, detail and publish screens to the API

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Julián Guevara |
| Reviewer | Jhon |
| Approved by (Product Owner) and date | |
| Jira | GPW-100, story GPW-63 |
| Requirements | FR-008, FR-009, BR-021, UC-02; stories GPW-63 (US-05), GPW-64 (US-06), GPW-65 (US-07) |

## Context

The web app still reads every auction from its in-browser mock (`apps/web/src/api/mock`).
This task adds the HTTP adapter for the Catalog screens: the auction list with its filters,
the auction detail and publishing. The adapter implements the existing `AuctionApi` interface
and is selected with `VITE_API_MODE=http`, so no page changes how it gets data (ADR-0001).
The same build runs in the browser, in the Android app (GPW-116) and in the desktop app
(GPW-117), so the API address is set per environment at build time.

The API side is GPW-96. On `dev`, `GET /api/auctions` and `GET /api/auctions/{id}` are merged.
`POST /api/auctions` (GPW-96) and the JWT it needs (GPW-95) are still in progress.

## Domain model (DDD)

- **Bounded context:** Catalog. It reads the `Auction` aggregate of Bidding.
- **Aggregate and entities touched:** `Auction`, read-only except for publishing a new one. No
  rule is checked in the client. The server decides `minimumRaise`, `currentPrice`, `status`
  and `version`.
- **Invariants this task must protect:** the client shows what the server returns and never
  invents prices or statuses. Errors are chosen by `code`, never by `message`.
- **Domain events published or consumed:** none. The `created` event over STOMP belongs to
  GPW-101; until then, the list is refreshed after the user publishes.
- **New terms:** none.

## Acceptance criteria

1. **Given** `VITE_API_MODE=http`, **when** I open the listing, **then** I see the auctions
   returned by `GET /api/auctions`, with their current prices, and no mock data.
2. **Given** the listing, **when** I pick a category or search by text, **then** only the
   matching auctions are shown. Closed and cancelled auctions are not listed as open (US-05, criterion 4).
3. **Given** the listing, **then** the loading, empty ("no auctions available") and error
   states match the prototype, and the error state offers a retry.
4. **Given** I open an auction, **then** the detail shows the eight fields of US-06 from
   `GET /api/auctions/{id}`, and signing in is not required to view it.
5. **Given** an auction that does not exist (`404 NOT_FOUND`), **then** I am told so and can
   go back to the listing.
6. **Given** a signed-in seller, **when** I publish an item, **then** `POST /api/auctions`
   receives the `NewAuction` body with the session token, and the new auction appears in
   the listing without a page reload.
7. **Given** a `400 VALIDATION_ERROR` on publish, **then** the message is shown on the field
   named in `params.field`.
8. **Given** a build for local, QA or PROD, **then** the app calls that environment's API.
   The browser calls its own origin (`/api`). The Android and desktop apps call the
   environment's API Gateway URL.

## Contract

| Interface | Change |
|---|---|
| `GET /api/auctions`, `GET /api/auctions/{id}`, `POST /api/auctions` | Used as defined in `docs/api/openapi.yaml`. No contract change |
| `apps/web/src/api/http/` | New HTTP adapter for `listAuctions`, `getAuction` and `createAuction` |
| `VITE_API_MODE` | `http` selects the adapter. `mock` stays the default for the prototype and its tests |
| `VITE_API_BASE_URL` | New. API Gateway URL used by the Android and desktop apps. Set in `.env.qa` and `.env.production` |

## Plan

- `api/http/httpClient.ts`: `fetch` wrapper that adds the base URL, JSON headers and the
  `Authorization: Bearer` header, and turns error responses into `ApiError` by `code`.
- `api/http/httpApi.ts`: the three Catalog methods. Prices arrive as JSON numbers, as in `types.ts`.
- Base URL rule: inside the Android app (`https://localhost`) and the desktop app (`app://web`),
  which are the app origins already allowed by the API's CORS, use `VITE_API_BASE_URL`.
  Everywhere else, use the page's own origin.
- `api/index.ts`: choose the mock or the HTTP adapter from `VITE_API_MODE`.
- `lib/queries.ts` and `pages/Sell.tsx`: refresh the list after a successful publish.
- In `http` mode, hide the prototype-only "Controles de demostración" and stop the mock
  closing timer.
- `.env.qa` and `.env.production`: `VITE_API_MODE=http` and `VITE_API_BASE_URL`.
- Risk: the API Gateway URLs are still listed as pending in `infra/README.md`.

## Tasks

- [x] HTTP client with error mapping, and its unit tests.
- [x] Catalog methods of the HTTP adapter, and their unit tests with a mocked `fetch`.
- [x] Adapter selection and base URL rule per environment.
- [x] Refresh the list after publishing (already in `pages/Sell.tsx`), and hide the demo controls in `http` mode.
- [ ] Environment files for QA and PROD (waits for open question 3).
- [x] Manual check of the list, search, detail and a missing auction against a local API on 2026-12-03.
  The API ran from its jar on a local PostgreSQL, because Docker was not available.
- [ ] End-to-end publish check (waits for open question 1).

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 4 | Adapter tests with a mocked `fetch`; manual check against the local stack | Unit, manual |
| 2, 3 | Existing list tests, plus a manual check of the empty and error states against the local stack | Unit, manual |
| 5, 7 | Error mapping tests for `NOT_FOUND` and `VALIDATION_ERROR` | Unit |
| 6 | Adapter test for the request body and header; end-to-end once GPW-95 and the publish endpoint of GPW-96 are merged | Unit, manual |
| 8 | Base URL rule tests; the QA build of the Android app lists auctions (with GPW-116) | Unit, manual |

## Out of scope

- Sign-up, sign-in and the session token (GPW-99).
- Bids, bid history and realtime updates over STOMP (GPW-101).
- Photo upload, pagination of the list, and the API endpoints themselves (GPW-96).

## Open questions for the Product Owner

1. **Publishing depends on other tasks.** It needs `POST /api/auctions` (GPW-96) and a real
   session token (GPW-95 and GPW-99), which are still in progress. Proposal: build and
   unit-test the publish call against the contract now, and check it end to end once those
   tasks are merged. If they are not merged by the delivery, criterion 6 is verified with
   unit tests only.
2. **What the other screens do in `http` mode.** Sign-in (GPW-99) and bids (GPW-101) are not
   connected yet, and mixing them with the mock would mix two sets of data. Proposal: in
   `http` mode those calls fail with a clear "not available yet" message until their tasks
   are done.
3. **API Gateway URLs.** `infra/README.md` still lists the QA and PROD URLs as pending. Who
   provides them, and can they be committed in `.env.qa` and `.env.production`? They are
   public endpoints, not secrets.
