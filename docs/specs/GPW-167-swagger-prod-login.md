# GPW-167 — Turn on Swagger UI in PROD behind its own login

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | Jhon Ávila, 2026-12-16 (GPW-176), on the condition that Swagger UI stays off in PROD until PROD is served over HTTPS (GPW-121) |
| Jira | GPW-167, follows GPW-132; blocked by GPW-121 |
| Requirements | Requirement 18 of the course (documentation such as Swagger); instructor's request in the Sprint 3 review; OWASP Top 10 2025 A02 Security Misconfiguration (`docs/security/owasp.md`) |

## Context

GPW-132 put Swagger UI at `/api/docs` behind its own HTTP Basic login (Spring Security) in local and QA, and turned it off in PROD, where every docs path answers `404`. In the Sprint 3 review the instructor asked for the API documentation in PROD too, reachable only after signing in. The API code of GPW-132 already supports it; only the PROD configuration changes.

**Blocked by GPW-121 (Tech Lead decision, 2026-12-14).** The docs login is HTTP Basic, which sends the user and password with every request, only Base64-encoded. Over plain HTTP anyone on the network path can read them (OWASP A04 Cryptographic Failures). PROD therefore keeps the docs off until it is served over HTTPS: `prod.env.example` and the bootstrap script set `APP_DOCS_ENABLED=false` for PROD, and the docs login is created but not used.

## Domain model (DDD)

Not a domain change. Swagger is a developer tool around the Accounts, Catalog and Bidding contexts. No aggregate, invariant or domain event is touched.

## Acceptance criteria

1. **Given** PROD, **when** someone opens `/api/docs` or `/api/docs/openapi.json` without credentials, **then** the API answers `401` with `WWW-Authenticate: Basic` and shows no part of the documentation.
2. **Given** the PROD docs login, **when** someone signs in, **then** Swagger UI lists every endpoint of `docs/api/openapi.yaml`, and "Authorize" with a JWT from `POST /api/auth/login` calls a protected endpoint.
3. **Given** a JWT, **when** it is sent to the docs URL instead of the Basic login, **then** it does not open the documentation. The two logins stay separate.
4. **Given** the PROD and QA servers, **when** their docs passwords are compared, **then** they differ. Each is generated on its own server, and neither is in the repository, the workflow logs or Jira.
5. **Given** a server where someone set `APP_DOCS_ENABLED=false` by hand, **when** the bootstrap script runs again, **then** the docs stay off (`404`, the GPW-132 behaviour).
6. **Given** PROD before GPW-121 (no HTTPS), **when** the bootstrap script runs with `--env prod`, on a new server or on a `prod.env` without the line, **then** `APP_DOCS_ENABLED=false` and the docs answer `404`. Criteria 1 to 3 are checked only after GPW-121.

## Contract

| Interface | Change |
|---|---|
| `GET /api/docs`, `GET /api/docs/openapi.json` in PROD | `404` becomes `401` without credentials and `200` with the PROD docs login. Same paths and behaviour as QA |
| `infra/compose.prod.yml` | Passes `APP_DOCS_ENABLED` (default `false`), `APP_DOCS_USER` and `APP_DOCS_PASSWORD` to the API |
| `infra/prod.env.example` | Lists the three variables: `APP_DOCS_ENABLED=false` until GPW-121, `APP_DOCS_USER=docs`, the password empty (secret) |
| `infra/aws/bootstrap-al2023.sh` | Creates the docs user and a random password for `--env prod` too, once, like `APP_JWT_SECRET`. Adds `APP_DOCS_ENABLED=false` for PROD (`true` for QA) when the line is missing, and never changes an existing value |

No API code, endpoint or OpenAPI document changes.

## Plan

- **Configuration only.** `DocsSecurityConfiguration` (GPW-132) already serves the docs behind HTTP Basic when `APP_DOCS_ENABLED=true`, and refuses to start when that is on without a user and password. PROD gets the same three variables as QA.
- **Secrets.** The bootstrap script generates the PROD password on the PROD server (`/opt/live-auctions/prod.env`, mode 600) and keeps it on later runs. Nothing goes into GitHub secrets, the repository or Jira. To read it: `sudo grep APP_DOCS_ /opt/live-auctions/prod.env` on the server.
- **Fail closed.** `compose.prod.yml` defaults `APP_DOCS_ENABLED` to `false`, so a `prod.env` without the line keeps the docs off.
- **Roll-out**, after the Sprint 3 release (which carries the GPW-132 code) is deployed to PROD **and** PROD is served over HTTPS (GPW-121):
  1. On the PROD server, set `APP_DOCS_ENABLED=true` in `/opt/live-auctions/prod.env`, then run the bootstrap script again with `--env prod` (it downloads `compose.prod.yml` and `prod.env.example` from `dev`). It keeps that value, adds the docs user and password if missing, and restarts the stack.
  2. Check criteria 1 and 2 against the PROD HTTPS URL, and attach the evidence to GPW-167.
  3. Set `APP_DOCS_ENABLED=true` in `infra/prod.env.example` and the PROD default of the bootstrap script, in the same pull request that closes this spec.
- **Documentation.** `apps/api/README.md` gets the PROD row (URL and where the password is). The GPW-132 spec points here for the PROD part.
- **Risk.** Exposing the docs in PROD shows the API surface to anyone who has the login. The login is separate from the users' JWT, strong and random (24 random bytes), and readable only with `sudo` on the server. The endpoints keep their own JWT and role checks, so the docs reveal the contract, not the data.

## Tasks

- [x] `compose.prod.yml`, `prod.env.example`, bootstrap script (`--env prod` creates the docs login)
- [x] Comments in `compose.qa.yml` and `qa.env.example` that said "PROD has no docs"
- [x] `apps/api/README.md`: PROD row
- [x] PROD keeps the docs off until HTTPS (`prod.env.example`, bootstrap default), criterion 6
- [ ] GPW-121: PROD served over HTTPS
- [ ] Roll-out on the PROD server after the Sprint 3 release and GPW-121 (steps above) and evidence in GPW-167
- [ ] Spec status *Done* (set by the reviewer)

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3 | `DocsEnabledTest` (GPW-132) already covers `401` without credentials and a JWT that does not open the docs; PROD runs the same code with the same variables. After the roll-out: `curl -i <prod>/api/docs` answers `401` | Integration, then manual on PROD |
| 2 | Sign in at `<prod>/api/docs`, authorize with a JWT and place a bid from Swagger UI | Manual on PROD |
| 4 | The bootstrap block run on sample `qa.env` and `prod.env` files: each gets its own 32-character password, kept on a second run. The repository search for `APP_DOCS_PASSWORD=` finds only empty values and the local `compose.yaml` one | Script check, done in the pull request |
| 5 | The same check with `APP_DOCS_ENABLED=false`: the script keeps it. `DocsDisabledTest` (GPW-132) covers the `404` | Script check, integration |
| 6 | The bootstrap block run on a sample `prod.env` without the line and on a copy of `prod.env.example`: both end with `APP_DOCS_ENABLED=false`; a `qa.env` without the line ends with `true` | Script check, done in the pull request |
| — | `docker compose -f infra/compose.prod.yml --env-file <sample> config` shows the three variables on the API | Configuration check, done in the pull request |

## Out of scope

- HTTPS for PROD itself: that is GPW-121, which blocks the roll-out of this spec.
- Sharing the PROD docs password with the instructor: it is given to him in person or through a private channel, never in Jira, GitHub or e-mail threads with others.
