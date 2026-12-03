# GPW-99 — Connect the sign-up and sign-in screens to the API

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Julián Guevara |
| Reviewer | Jhon |
| Approved by (Product Owner) and date | |
| Jira | GPW-99, story GPW-61 |
| Requirements | Stories GPW-60 (US-02 Create an account), GPW-61 (US-03 Sign in and stay signed in), GPW-62 (US-04 Protected requests) |

## Context

In `http` mode the sign-up and sign-in screens still fail with "not connected yet" (spec GPW-100,
decision 2). The API side is GPW-95, merged into `dev` in pull request #62:
`POST /api/auth/register`, `POST /api/auth/login` (with the `429 TOO_MANY_ATTEMPTS` limit) and
`GET /api/auth/me`, all with a JWT. This task adds those three calls to the HTTP adapter of
GPW-100, so the screens use the real API without changing how they get data (ADR-0001).

This branch builds on the HTTP client of GPW-100 (pull request #63), which is not in `dev` yet.

## Domain model (DDD)

- **Bounded context:** Accounts.
- **Aggregate and entities touched:** `User`, read through the `Session` the API returns. The
  client checks only the limits of the contract before sending; the API decides.
- **Invariants this task must protect:** a wrong sign-in never says whether the email or the
  password was wrong. The password is sent only to the two auth endpoints and never stored.
  Errors are chosen by `code`, never by `message`.
- **Domain events published or consumed:** none.
- **New terms:** none.

## Acceptance criteria

1. **Given** `VITE_API_MODE=http`, **when** I create an account, **then** `POST /api/auth/register`
   receives the `Registration` of the contract (name, email, password, city), and I am signed in
   with the `Session` it returns.
2. **Given** `http` mode, **when** I sign in, **then** `POST /api/auth/login` receives only the
   email and the password, and I am signed in.
3. **Given** a session, **then** its token is kept for the session and sent as
   `Authorization: Bearer` on protected requests (publishing, and bids with GPW-101). On reload,
   `GET /api/auth/me` restores the user.
4. **Given** the API rejects the stored token, **then** it is removed and I am signed out. If the
   API cannot be reached, the token is kept, so a reload signs me back in.
5. **Given** `409 EMAIL_TAKEN`, **then** the message is shown on the email field. **Given**
   `400 VALIDATION_ERROR`, **then** a message is shown on the field named in `params.field`.
6. **Given** `401 INVALID_CREDENTIALS` or `429 TOO_MANY_ATTEMPTS`, **then** a message is shown
   above the form, without saying which field was wrong.
7. **Given** the sign-up form, **then** it checks the limits of the contract before calling the
   API: name and city of 2 to 60 characters, password of 8 characters to 72 bytes.
8. The screens still match the Figma design (GPW-50). The demo accounts are shown only in `mock` mode.

## Contract

| Interface | Change |
|---|---|
| `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/auth/me` | Used as defined in `docs/api/openapi.yaml`. No contract change |
| `apps/web/src/api/http/httpApi.ts` | New `createHttpAccountsApi` with `register`, `login` and `me` |
| Screens `/ingresar` and `/crear-cuenta` | API errors on the field they name; demo accounts hidden in `http` mode |

## Plan

- `api/http/httpApi.ts`: the three Accounts calls over the HTTP client of GPW-100.
- `pages/Auth.tsx`: show `EMAIL_TAKEN` and `VALIDATION_ERROR` on their field, other errors above
  the form; add the contract limits to the sign-up form; show the demo accounts only in `mock` mode.
- `lib/session.tsx`: drop the stored token only when the API rejects it, not on a network failure.
- Where the token is stored (today `localStorage`) is decided in GPW-126, not here.
- Risk: the JWT lasts 2 hours and there is no refresh token. When it expires, the next protected
  call answers `401 UNAUTHORIZED` and the user signs in again.

## Tasks

- [x] Accounts calls of the HTTP adapter, and their unit tests with a mocked client.
- [x] Field errors and contract limits on the sign-in and sign-up forms, and their unit tests.
- [x] Keep the token after a network failure, and its unit tests.
- [x] Manual check against the local stack on 2026-12-03 (API jar of this branch on a local
  PostgreSQL, Vite in `http` mode, Chromium). Sign-up answered `201` and signed the user in;
  a reload kept the session (`GET /api/auth/me` `200`); publishing sent the token and answered
  `201`, and the new auction showed in the list without a reload. A repeated email showed
  "Ya existe una cuenta con ese correo." on the email field (`409`). Five wrong passwords showed
  the generic message (`401`) and the sixth showed the 15-minute limit (`429`). Signing in with
  the email in capitals worked. The demo accounts were hidden.
- [x] Reviewed by Jhon: pull request #70 approved on 2026-12-03, with every CI check passing.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | Adapter tests with a mocked client; manual check against the local stack | Unit, manual |
| 4 | Session tests: an `ApiError` drops the token, a network error keeps it | Unit |
| 5, 6, 7 | Form tests in `pages/Auth.test.tsx` | Unit |
| 8 | E2E sign-in flow in `mock` mode; manual comparison with Figma | E2E, manual |

## Out of scope

- Where the web app keeps the token: HttpOnly cookie or `localStorage` (GPW-126).
- Card verification with Stripe at sign-up (Sprint 3).
- Refresh tokens and signing out on the server.

## Open questions for the Product Owner

- None. The behaviour in `http` mode follows decision 2 of the GPW-100 spec.
