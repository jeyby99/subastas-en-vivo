# GPW-120 — Implement and test the Sprint 2 security controls in apps/api (OWASP A01, A04, A05, A07, A09)

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | Steven Morales (PO), 2026-12-09 |
| Jira | GPW-120, source GPW-112 |
| Requirements | OWASP Top 10 2025 A01, A04, A05, A07 and A09; `docs/security/owasp.md`, "Sprint 2 code check" |

## Context

The Sprint 2 code check of GPW-112 (`docs/security/owasp.md`) found that most API controls are
already in the code of GPW-95 to GPW-98, but some are only checked by reading the code, and two are
partial: the sign-in limit counts per email only, and no test proves that secrets stay out of the
logs. This task closes those gaps: every control gets an automated test, and the check table shows
the result. It changes no endpoint of the contract.

## Domain model (DDD)

Not applicable: this task tests and hardens security controls around the Accounts and Bidding
contexts; it does not change an aggregate or its invariants.

## Acceptance criteria

1. **A01.** **Given** no token, **when** a client publishes or bids, **then** the API answers `401`;
   **given** a token without the needed role, **then** `403`; **given** the seller, **when** they bid
   on their own auction, **then** `403 SELLER_CANNOT_BID`; the acting user always comes from the JWT
   `sub`, never from the request.
2. **A04.** **Given** a new account, **then** the database holds a BCrypt hash of the password;
   **given** the API starts without `APP_JWT_SECRET`, or with a key shorter than 32 bytes, **then** it
   does not start. QA and PROD use different keys.
3. **A05.** **Given** an invalid field in any request body, **then** the API answers
   `400 VALIDATION_ERROR` with the field name; **given** search text with SQL or `LIKE` characters,
   **then** it is treated as plain text, because queries use only JPA or named parameters.
4. **A05.** **Given** a browser origin that is not in `APP_CORS_ALLOWED_ORIGINS` of the environment,
   **then** CORS refuses it on `/api` and the WebSocket handshake on `/ws` is refused.
5. **A07.** **Given** five failed sign-ins within the window, **then** the next sign-in answers
   `429 TOO_MANY_ATTEMPTS`, counted per email and per client IP.
6. **A09.** **Given** a sign-up, a sign-in and a request with `Authorization: Bearer …`, including one
   that fails with `500`, **then** the captured logs contain no password, no JWT and no
   `Authorization` header.
7. **Given** the tests of criteria 1 to 6, **then** they run in CI, and the "Sprint 2 code check"
   table of `docs/security/owasp.md` shows each control as *Pass* with the name of its test.

## Contract

| Interface | Change |
|---|---|
| `POST /api/auth/login` | Same `429 TOO_MANY_ATTEMPTS`; the limit also counts per client IP |
| Configuration | No new variable. The key is `APP_JWT_SECRET` (`app.jwt.secret`), not `JWT_SECRET` as the Jira text says |
| `docs/security/owasp.md` | "Sprint 2 code check" table updated |

## Plan

What already exists (GPW-95 to GPW-98) and what this task adds:

| Control | Already in the code | To add |
|---|---|---|
| A01 access control | `SecurityConfiguration`, `AuctionControllerTest`, `BidControllerTest` | Nothing, only the link in the table |
| A04 BCrypt and JWT key | `BCryptPasswordHasher`, `SecurityConfiguration.jwtKey` (32 bytes, no default), `AuthControllerTest.storesABcryptHashAndNeverThePassword` | A test that the context fails without a valid key |
| A05 validation and queries | Domain records (`Registration`, `Credentials`, `NewAuction`, `NewBid`); `AuctionPersistenceAdapterTest.treatsLikeWildcardsTypedByTheUserAsPlainText` | A test with SQL characters in `q` |
| A05 CORS | `CorsConfiguration`, `AuctionControllerTest.allowsTheDesktopAppOriginAndRejectsOthers` | A test that `/ws` refuses an unknown origin |
| A07 sign-in limit | `InMemoryLoginAttempts` (5 per email in 15 minutes) | Count per client IP too, and its test |
| A09 secrets in logs | `toString` without the password in `Registration`, `Credentials` and the request records | A log-capture test (`OutputCaptureExtension`) over the flows of criterion 6 |

Files: `user/adapter/out/security/InMemoryLoginAttempts`, `user/application/UserService` (the IP
comes from the web adapter through the use case), new tests under `apps/api/src/test`, and
`docs/security/owasp.md`.

Risk: behind the load balancer the client IP arrives in `X-Forwarded-For`. The API must trust that
header only from the load balancer, or anyone could fake their IP and skip the limit.

## Tasks

- [ ] A test for each control that today is checked only by reading the code (criteria 2 to 4).
- [ ] Sign-in limit per client IP, reading `X-Forwarded-For` only behind the load balancer.
- [ ] Log-capture test for passwords, JWTs and the `Authorization` header.
- [ ] Update the "Sprint 2 code check" table in `docs/security/owasp.md`.
- [ ] Pull request to `dev`, reviewed by Joel.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | `AuctionControllerTest`, `BidControllerTest` (already in CI) | Integration |
| 2 | `AuthControllerTest.storesABcryptHashAndNeverThePassword`; new test that the context does not start with a short key | Integration |
| 3 | `NewAuctionTest`, `RegistrationTest`, `NewBidTest`, `AuctionPersistenceAdapterTest`; new test with SQL characters in `q` | Unit, integration |
| 4 | `AuctionControllerTest.allowsTheDesktopAppOriginAndRejectsOthers`; new handshake test on `/ws` | Integration |
| 5 | `AuthControllerTest.answersTooManyAttemptsAfterFiveWrongPasswords`, `InMemoryLoginAttemptsTest`; new tests per IP | Integration, unit |
| 6 | New log-capture test | Integration |
| 7 | CI run of the pull request; review of `docs/security/owasp.md` | CI, review |

## Out of scope

- A shared counter between API replicas (Redis), planned for Sprint 3.
- Alerts on failed sign-ins (GPW-127, Steven).
- A limit of 10 bids per minute per user (A06) and the `500` on unknown routes (A10), found in the same check.
- HTTPS and HSTS (GPW-121).

## Open questions for the Product Owner

- Validation lives in the domain records, which every adapter must go through, instead of Bean
  Validation annotations on the request DTOs. The GPW-112 check marked it *Pass*. Do we keep it, or
  does the task require Bean Validation as well?
- The Jira text suggests "5 tries per minute per IP and email". The API uses 5 per email in
  15 minutes. Is that window kept, adding the IP to it?
- This task was created on 2026-12-02 outside the Sprint 2 board. Is it part of Sprint 2 or of
  Sprint 3?

**Answers (Steven, 2026-12-09):** keep the validation in the domain records, with no Bean
Validation (one place for each rule); keep 5 failed sign-ins in 15 minutes, counted per email and
per client IP; the task belongs to Sprint 3.
