# GPW-95 — Implement register, sign-in (BCrypt + JWT) and request validation in apps/api

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Jhon Avila |
| Reviewer | Steven |
| Approved by (Product Owner) and date | |
| Jira | GPW-95, stories GPW-60 (US-02), GPW-61 (US-03), GPW-62 (US-04) |
| Requirements | FR-001, FR-002, FR-003, FR-004, FR-005, BR-015, NFR-010, NFR-012, NFR-015, NFR-025, UC-01 |

## Context

Buying and selling need an account. The API must create accounts, sign users in and check a token
on every protected request, so that only signed-in users publish or bid. This task builds the
Accounts context of `apps/api` with the hexagonal layout of ADR-0003 and the `/api/auth` part of
the OpenAPI contract (GPW-94). The spec is written after the code, from pull request #62, merged
into `dev` on 2026-12-03.

## Domain model (DDD)

- **Bounded context:** Accounts.
- **Aggregate and entities touched:** `UserAccount` (id, email, display name, city, roles,
  `cardVerified`), built from the value objects `Registration` and `Credentials`.
- **Invariants this task must protect:**
  - One account per email. The email is stored trimmed and in lower case.
  - The password is stored only as a BCrypt hash, and no `toString` or log line prints it.
  - A new account is both buyer and seller (`BUYER`, `SELLER`); there is no administrator in the MVP.
  - A failed sign-in never says whether the email or the password was wrong.
- **Domain events published or consumed:** none.
- **New terms:** none.

## Acceptance criteria

1. **Given** a display name and a city of 2 to 60 characters, a valid email that is not registered
   and a password of 8 characters to 72 bytes, **when** I call `POST /api/auth/register`, **then**
   the API answers `201` with a JWT and my user, with the roles `BUYER` and `SELLER`.
2. **Given** an email that is already registered, in any letter case, **when** I register, **then**
   the API answers `409 EMAIL_TAKEN` and creates no account.
3. **Given** a missing or invalid field, **when** I register, **then** the API answers
   `400 VALIDATION_ERROR` with the field name in `params.field`.
4. **Given** the right email and password, **when** I call `POST /api/auth/login`, **then** the API
   answers `200` with a JWT signed with HS256 and a key taken from the environment.
5. **Given** a wrong password or an unknown email, **when** I sign in, **then** the API answers the
   same `401 INVALID_CREDENTIALS` in both cases.
6. **Given** five failed sign-ins for one email within 15 minutes, **when** I sign in again, even
   with the right password, **then** the API answers `429 TOO_MANY_ATTEMPTS` until the window ends.
7. **Given** a valid token, **when** I call `GET /api/auth/me`, **then** the API answers my user,
   read with the user id of the token.
8. **Given** no token, or an expired or invalid one, **when** a request reaches a protected endpoint,
   **then** the API answers `401 UNAUTHORIZED` as JSON, without a stack trace, and does nothing.
9. **Given** the database, **then** it holds a BCrypt hash and never the password.

## Contract

| Interface | Change |
|---|---|
| `POST /api/auth/register` | New. Body `displayName`, `email`, `password`, `city`. `201` with `Session`; `400`, `409` |
| `POST /api/auth/login` | New. Body `email`, `password`. `200` with `Session`; `401`, `429` |
| `GET /api/auth/me` | New. Needs `Authorization: Bearer`. `200` with `User`; `401` |
| Error codes | `VALIDATION_ERROR`, `EMAIL_TAKEN`, `INVALID_CREDENTIALS`, `TOO_MANY_ATTEMPTS`, `UNAUTHORIZED`, `FORBIDDEN` |
| Configuration | `APP_JWT_SECRET` (Base64, at least 32 bytes, no default) and `APP_CORS_ALLOWED_ORIGINS` per environment |

The JWT carries the user id as `sub`, the roles in the `roles` claim and lasts 2 hours.

## Plan

Built in the layers of ADR-0003, under `apps/api/src/main/java/com/liveauctions/api/`:

| Layer | Files |
|---|---|
| Domain | `user/domain`: `Registration`, `Credentials`, `UserAccount`, `Role`, `Emails` and the exceptions |
| Use cases (ports in) | `user/application/port/in`: `RegisterUseCase`, `LoginUseCase`, `CurrentUserUseCase` |
| Needs (ports out) | `user/application/port/out`: `UserAccounts`, `PasswordHasher`, `TokenIssuer`, `LoginAttempts` |
| Service | `user/application/UserService` (plain Java) |
| Adapters | `AuthController` (web), `UserAccountsAdapter` (JPA), `BCryptPasswordHasher`, `JwtTokenIssuer`, `InMemoryLoginAttempts` |
| Shared | `shared/security/SecurityConfiguration` (stateless, JSON `401`/`403`), `shared/web/ApiExceptionHandler`, `shared/web/CorsConfiguration` |

Risk: the login limit lives in the memory of each API replica. With two replicas an attacker gets up
to ten tries per window. A shared store (Redis) replaces it in Sprint 3.

## Tasks

- [x] User domain and the register, sign-in and current-user use cases (`403074c`).
- [x] Endpoints with BCrypt and signed JWTs (`bf47ef0`).
- [x] Stateless JWT security, public auction reads and JSON `401`/`403` (`a379590`).
- [x] Block an email for 15 minutes after five failed sign-ins (`76a30d4`).
- [x] Pull request #62, merged into `dev` on 2026-12-03.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 7 | `AuthControllerTest.registersAndUsesTheTokenToReadTheCurrentUser` | Integration (MockMvc) |
| 2 | `UserServiceTest.rejectsAnEmailThatIsAlreadyTakenWhateverItsCase`, `AuthControllerTest.rejectsAnEmailThatIsAlreadyRegistered` | Unit, integration |
| 3 | `AuthControllerTest.namesTheInvalidFieldOfARegistration`, `RegistrationTest` | Integration, unit |
| 4, 5 | `AuthControllerTest.signsInWithTheRightPasswordOnly`, `UserServiceTest.answersTheSameErrorForAWrongPasswordAndForAnUnknownEmail` | Integration, unit |
| 6 | `AuthControllerTest.answersTooManyAttemptsAfterFiveWrongPasswords`, `InMemoryLoginAttemptsTest` | Integration, unit |
| 8 | `AuctionControllerTest.publishingWithoutATokenAnswersUnauthorized`, `BidControllerTest.needsATokenAndTheBuyerRole` | Integration |
| 9 | `AuthControllerTest.storesABcryptHashAndNeverThePassword`, `RegistrationTest.neverPrintsThePassword` | Integration, unit |

All of them run in CI (`API - build and tests (Maven)`).

## Out of scope

- Refresh tokens and automatic renewal of the session (US-03 criteria 3 and 4).
- Verifying a payment card (`cardVerified` stays `false`); it belongs to Payments in Sprint 3.
- Sign-out, password reset and email confirmation.
- A login limit per IP and a shared counter between replicas (GPW-120).

## Open questions for the Product Owner

- US-03 proposes access tokens of 15 minutes or less with a 7-day refresh token. Without refresh
  tokens, a 15-minute token would sign users out in the middle of an auction, so the token lasts
  2 hours for now. Do we keep 2 hours until refresh tokens arrive?
