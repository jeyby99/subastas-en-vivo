# GPW-127 — Failed login lockout and alerts

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | |
| Jira | GPW-127 |
| Requirements | OWASP A09 (`docs/security/owasp.md`) — Alert on spikes of failed logins |

## Context

Unrestricted sign-in attempts expose user accounts to credential stuffing and password-guessing attacks, while lack of visibility into failed login spikes delays incident detection. To protect accounts and surface repeated authentication failures, the API tracks failed sign-ins per email address (`InMemoryLoginAttempts`), blocks further attempts after five failures within a 15-minute window, and returns a structured `TOO_MANY_ATTEMPTS` error response.

## Domain model (DDD)

- **Bounded context:** Accounts
- **Aggregate and entities touched:** User account authentication flow (`UserService`, `LoginAttempts` outbound port)
- **Invariants this task must protect:**
  - Five failed sign-in attempts for the same email within a 15-minute window block subsequent sign-in attempts until the window expires.
  - A successful sign-in resets the failure counter for that email.
- **Domain events published or consumed:** Throws `TooManyLoginAttemptsException` mapped to `TOO_MANY_ATTEMPTS` HTTP error response.

## Acceptance criteria

1. **Given** an email address with fewer than 5 failed sign-in attempts within 15 minutes, **when** a sign-in fails, **then** `LoginAttempts.recordFailure(email)` increments the failure count for that email.
2. **Given** an email address reaches 5 failed sign-in attempts within 15 minutes, **when** another sign-in is attempted before the 15-minute window ends, **then** `UserService` detects `attempts.isBlocked(email)` and throws `TooManyLoginAttemptsException`.
3. **Given** `TooManyLoginAttemptsException` is thrown, **when** `ApiExceptionHandler` handles it, **then** the API responds with error code `TOO_MANY_ATTEMPTS` and a descriptive message.
4. **Given** a blocked email address, **when** the 15-minute window elapses or a valid sign-in succeeds once unblocked, **then** `attempts.reset(email)` clears the counter and normal sign-in resumes.

## Contract

| Interface | Change |
|---|---|
| `LoginAttempts` port | `apps/api/src/main/java/com/liveauctions/api/user/application/port/out/LoginAttempts.java` (`isBlocked`, `recordFailure`, `reset`) |
| `InMemoryLoginAttempts` | `apps/api/src/main/java/com/liveauctions/api/user/adapter/out/security/InMemoryLoginAttempts.java` (5 failures / 15-minute window using `Clock`) |
| `UserService` | `apps/api/src/main/java/com/liveauctions/api/user/application/UserService.java` enforces block check before credential verification and resets on success |
| `TooManyLoginAttemptsException` & `ApiExceptionHandler` | Maps lockout to `ApiError.of("TOO_MANY_ATTEMPTS", ...)` |

## Plan

- Define the `LoginAttempts` outbound port in the `user` application layer.
- Implement `InMemoryLoginAttempts` with a `Clock`-backed 15-minute window and 5-attempt threshold.
- Wire lockout checks and counter resets into `UserService` and map `TooManyLoginAttemptsException` in `ApiExceptionHandler`.

## Tasks

- [x] Define `LoginAttempts` outbound port and `TooManyLoginAttemptsException`.
- [x] Implement `InMemoryLoginAttempts` (5 failed attempts within 15 minutes) and wire via `UserConfiguration`.
- [x] Enforce lockout check and counter reset in `UserService` and handle `TOO_MANY_ATTEMPTS` in `ApiExceptionHandler`.
- [ ] Joel reviews and approves.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2 | Submit 5 invalid login requests for one email in `AuthControllerTest` and verify the 6th is rejected with `TOO_MANY_ATTEMPTS` | Integration |
| 3 | Verify HTTP response payload contains `"code": "TOO_MANY_ATTEMPTS"` | Integration |
| 4 | Advance `Clock` past 15 minutes (or verify counter reset after valid login) in unit/integration tests | Unit |

## Out of scope

- Shared rate-limiting storage across multiple API replicas or per-IP / registration rate limits (tracked separately in `docs/security/owasp.md` under OWASP A07).
- Out-of-band email or Telegram notifications to end users on lockout.

## Open questions for the Product Owner

- Should `InMemoryLoginAttempts` remain in-memory for Sprint 2 or move to a shared store when running multiple API replicas in PROD?