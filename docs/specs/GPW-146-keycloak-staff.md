# GPW-146 — Staff sign in with Keycloak (first version)

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel, after GPW-200 |
| Reviewer | Steven (Tech Lead + Backend) |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-27 ([#272](https://github.com/jeyby99/subastas-en-vivo/pull/272)) |
| Jira | GPW-146, epic GPW-144 |
| Requirements | Instructor's requirement 5 (Keycloak); the ADMIN role for requirement 3 |
| Decision record | [ADR-0005](../architecture/adr/0005-staff-sign-in-directory.md), changed in this pull request |

## Context

Buyers and sellers register with us and get our own JWT (GPW-95). Staff are different: the team decides who they are and must be able to remove them in one place. The `ADMIN` role already exists, but it is given by hand in the database and opens nothing.

On 2026-12-27 the Product Owner brought this story back into Sprint 5 as a first version: **a Keycloak realm in Docker Compose and one read-only route for ADMIN** (GPW-203 and GPW-208).

## Domain model (DDD)

- **Bounded context:** Accounts (who staff are) and Bidding (what they read).
- **Invariants this task must protect:** buyers and sellers sign in exactly as today; a staff member cannot bid, publish or pay; a buyer or a seller can never reach a staff route, even with the `ADMIN` role in our database.
- **Domain events:** none. The route only reads.
- **New term:** *staff*, a person of the team who signs in with Keycloak and has no row in `users`.

## Acceptance criteria

1. **Given** the two passwords of Keycloak in the local `.env` file, **when** I run `docker compose --profile staff up`, **then** Keycloak starts with the realm `live-auctions`, the role `ADMIN` and one test account, without any other step. **Given** that one of them is missing, **then** only Keycloak stops, and its log says which one and where to write it. Without the profile, the stack starts as today, also without a `.env` file.
2. **Given** a staff member with `ADMIN` who signed in with Keycloak, **when** they call `GET /api/admin/auctions`, **then** they get every auction, newest first, with the e-mail of the seller and of the winner and the state of the payment.
3. **Given** no token, an expired one, one of another realm or client, or the JWT of a buyer or seller, **then** the route answers `401`. **Given** a Keycloak account without `ADMIN`, **then** it answers `403`. Each of these requests leaves one `ACCESS_DENIED` line in the security log, without the token, the e-mail or the IP.
4. **Given** a Keycloak token, **when** it is used to bid or publish, **then** the API answers `401`.
5. **Given** an environment without Keycloak (QA and PROD in this version), **then** `/api/admin/**` answers `404` and everything else works as today.
6. **Given** the repository, **then** it has no password: the ones of Keycloak come from the local `.env` file, like the Stripe keys.

## Contract

| Interface | Change |
|---|---|
| `GET /api/admin/auctions` | New, in `docs/api/openapi.yaml` with its own security scheme. Answers `id`, `title`, `status`, `outcome`, `currentPrice`, `bidCount`, `closesAt`, `sellerName`, `sellerEmail`, `winnerName`, `winnerEmail` and `paymentStatus`; page of 50 with `?page=` |
| Errors | `401 UNAUTHORIZED`, `403 FORBIDDEN` and `404 NOT_FOUND`, with the body of today. New: `503 STAFF_SIGN_IN_UNAVAILABLE` |
| `APP_STAFF_ISSUER` | Address of the realm as the browser sees it. Empty (the default) turns the staff routes off |
| `APP_STAFF_JWKS_URL` | Where the API reads the public keys of Keycloak. Inside Docker it is not the address of the browser |
| `docker compose --profile staff up` | Keycloak on `http://localhost:8180`, only from the same computer |

Why the route shows e-mails: the public catalogue already lists every auction, so without them ADMIN would see nothing new. With them, staff can write to a winner whose charge failed.

## Plan

1. **Keycloak.** Service `keycloak` in `compose.yaml` with the profile `staff`, a fixed version of the official image (26.8.4 today) and a memory limit of 1 GB. It runs in development mode, which Keycloak forbids for production. It imports `infra/keycloak/live-auctions-realm.json` when it starts; the passwords in that file are `${…}` placeholders. Compose gets the two passwords with an empty default (`${NAME:-}`), and the start command of the container checks them. `${NAME:?}` is not an option: Compose then stops for everybody, also without the profile.
2. **Realm.** One public client, `live-auctions-staff`, with authorization code and PKCE, no secret and no password grant. It adds the audience `live-auctions-api` to the token.
3. **API: a separate door.** A new `SecurityFilterChain` only for `/api/admin/**`, before the one of buyers and sellers, as `DocsSecurityConfiguration` already does for Swagger. It has its own decoder (signature, issuer, audience and expiry) and reads the roles from `realm_access.roles`. The current chain does not change, so neither token works on the other side.
   - **Denied requests are logged.** The new chain also gets `SecurityEventLog` (GPW-127), which today is only in the chain of buyers and sellers. That is not enough: the log writes `ACCESS_DENIED` for a `403`, but a `401` only when it is a sign-in. For `/api/admin/**` it also writes `ACCESS_DENIED` for a `401`. The alarm of GPW-127 does not change: it counts only `SIGN_IN_FAILED`, so these lines are for reading the log.
4. **API: the query.** Input port `ListAuctionsForStaffUseCase`, its controller and one read query. No migration.
5. **Guide.** `infra/keycloak/README.md`: start it, sign in from Postman (OAuth 2.0 with PKCE) and call the route.

| Risk | How we reduce it |
|---|---|
| A mistake opens staff data to everybody | Separate chain, closed by default; criteria 3 to 5 are automatic tests |
| A person who was removed still has a token | The access token lasts 5 minutes; without the account it cannot be renewed |
| Keycloak is down | The API reads the keys on the first staff request, not at the start: only the staff routes fail, with `503 STAFF_SIGN_IN_UNAVAILABLE`. If it remembers the keys, a valid token still works for some minutes (agreed with the Tech Lead in #294) |
| The token names `localhost`, but the API runs in another container | Two settings: the issuer to compare, and the internal address of the keys |
| Keycloak does not fit in QA (`t3.small`, 2 GB for everything) | It recommends a limit of 2 GB for small production use. This version runs on our computers only |

## Tasks

- [x] Keycloak in Compose, realm and guide (3 h)
- [x] Security chain, with the tests of criteria 3, 4 and 5 first (3 h)
- [x] Query, contract and Postman request (3 h)
- [x] Full test with a real sign-in, in the pipeline (`api-integration.yml`)
- [ ] The same sign-in by hand from Postman, with evidence

Five pull requests, because each one has at most 400 lines: #276 (Keycloak), then #284, #289 and #290 (API), and #294 (test with a real sign-in).

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Start on a clean computer: without the profile and without `.env`, with the profile, and with one password missing | Manual, with evidence |
| 2 | Tokens signed with a test key; three auctions in PostgreSQL. Then with a real sign-in | Integration and manual |
| 3, 4 | One request per kind of token. For criterion 3, also its line in the security log | Integration |
| 5 | Same request without `APP_STAFF_ISSUER`; the current tests do not change | Integration |
| 6 | The secret scan of the pipeline, and reading the realm file | CI and review |

## Out of scope

- Keycloak in QA and PROD.
- A staff screen in the web app: it is GPW-161 (dashboard). Here the route is used from Postman.
- Changing data as staff: closing, hiding or refunding an auction.
- Moving buyers and sellers to Keycloak.
- LDAP or Active Directory, optional in the story: Keycloak can connect to a directory later without changing the API.

## Answers of the Product Owner (2026-12-27)

1. **Who does it?** Joel, after GPW-200, or with the hours of GPW-201 if that task leaves the sprint. GPW-149, GPW-154 and GPW-153 go first. If it is not started on 2027-01-04, the review shows it as pending.
2. **Is it enough to show it on our computer?** Yes for the beta. The instructor still has to confirm that it counts for requirement 5 (question 2 of GPW-208). QA and PROD would be a later decision, with their cost.
3. **May ADMIN see the e-mails of the seller and the winner?** Yes, only in this route, only to read, and never in the log. This is for the local version, with test accounts. It is decided again before the route is turned on in QA or PROD.
