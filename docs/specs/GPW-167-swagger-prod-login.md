# GPW-167 — Turn on Swagger UI in PROD behind its own login

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Joel Paredes |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | |
| Jira | GPW-167, follows GPW-132 |
| Requirements | Requirement 18 of the course (documentation such as Swagger); instructor's request in the Sprint 3 review; OWASP Top 10 2025 A02 Security Misconfiguration (`docs/security/owasp.md`) |

## Context

GPW-132 put Swagger UI at `/api/docs` behind its own HTTP Basic login (Spring Security) in local and QA, and turned it off in PROD, where every docs path answers `404`. In the Sprint 3 review the instructor asked for the API documentation in PROD too, reachable only after signing in. The API code of GPW-132 already supports it; only the PROD configuration changes.

## Domain model (DDD)

Not a domain change. Swagger is a developer tool around the Accounts, Catalog and Bidding contexts. No aggregate, invariant or domain event is touched.

## Acceptance criteria

1. **Given** PROD, **when** someone opens `/api/docs` or `/api/docs/openapi.json` without credentials, **then** the API answers `401` with `WWW-Authenticate: Basic` and shows no part of the documentation.
2. **Given** the PROD docs login, **when** someone signs in, **then** Swagger UI lists every endpoint of `docs/api/openapi.yaml`, and "Authorize" with a JWT from `POST /api/auth/login` calls a protected endpoint.
3. **Given** a JWT, **when** it is sent to the docs URL instead of the Basic login, **then** it does not open the documentation. The two logins stay separate.
4. **Given** the PROD and QA servers, **when** their docs passwords are compared, **then** they differ. Each is generated on its own server, and neither is in the repository, the workflow logs or Jira.
5. **Given** a server where someone set `APP_DOCS_ENABLED=false` by hand, **when** the bootstrap script runs again, **then** the docs stay off (`404`, the GPW-132 behaviour).

## Contract

| Interface | Change |
|---|---|
| `GET /api/docs`, `GET /api/docs/openapi.json` in PROD | `404` becomes `401` without credentials and `200` with the PROD docs login. Same paths and behaviour as QA |
| `infra/compose.prod.yml` | Passes `APP_DOCS_ENABLED` (default `false`), `APP_DOCS_USER` and `APP_DOCS_PASSWORD` to the API |
| `infra/prod.env.example` | Lists the three variables: `APP_DOCS_ENABLED=true`, `APP_DOCS_USER=docs`, the password empty (secret) |
| `infra/aws/bootstrap-al2023.sh` | Creates the docs user and a random password for `--env prod` too, once, like `APP_JWT_SECRET` |

No API code, endpoint or OpenAPI document changes.

## Plan

- **Configuration only.** `DocsSecurityConfiguration` (GPW-132) already serves the docs behind HTTP Basic when `APP_DOCS_ENABLED=true`, and refuses to start when that is on without a user and password. PROD gets the same three variables as QA.
- **Secrets.** The bootstrap script generates the PROD password on the PROD server (`/opt/live-auctions/prod.env`, mode 600) and keeps it on later runs. Nothing goes into GitHub secrets, the repository or Jira. To read it: `sudo grep APP_DOCS_ /opt/live-auctions/prod.env` on the server.
- **Fail closed.** `compose.prod.yml` defaults `APP_DOCS_ENABLED` to `false`, so a `prod.env` without the line keeps the docs off.
- **Roll-out**, after this pull request reaches `dev` and the Sprint 3 release (#127, which carries the GPW-132 code) is deployed to PROD:
  1. On the PROD server, run the bootstrap script again with `--env prod` (it downloads `compose.prod.yml` and `prod.env.example` from `dev`). It adds the three variables to `prod.env` and restarts the stack.
  2. Check criteria 1 and 2 against the PROD URL, and attach the evidence to GPW-167.
- **Documentation.** `apps/api/README.md` gets the PROD row (URL and where the password is). The GPW-132 spec points here for the PROD part.
- **Risk.** Exposing the docs in PROD shows the API surface to anyone who has the login. The login is separate from the users' JWT, strong and random (24 random bytes), and readable only with `sudo` on the server. The endpoints keep their own JWT and role checks, so the docs reveal the contract, not the data.

## Tasks

- [x] `compose.prod.yml`, `prod.env.example`, bootstrap script (`--env prod` creates the docs login)
- [x] Comments in `compose.qa.yml` and `qa.env.example` that said "PROD has no docs"
- [x] `apps/api/README.md`: PROD row
- [ ] Roll-out on the PROD server after #127 (steps above) and evidence in GPW-167
- [ ] Spec status *Done* (set by the reviewer)

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3 | `DocsEnabledTest` (GPW-132) already covers `401` without credentials and a JWT that does not open the docs; PROD runs the same code with the same variables. After the roll-out: `curl -i <prod>/api/docs` answers `401` | Integration, then manual on PROD |
| 2 | Sign in at `<prod>/api/docs`, authorize with a JWT and place a bid from Swagger UI | Manual on PROD |
| 4 | The bootstrap block run on sample `qa.env` and `prod.env` files: each gets its own 32-character password, kept on a second run. The repository search for `APP_DOCS_PASSWORD=` finds only empty values and the local `compose.yaml` one | Script check, done in the pull request |
| 5 | The same check with `APP_DOCS_ENABLED=false`: the script keeps it. `DocsDisabledTest` (GPW-132) covers the `404` | Script check, integration |
| — | `docker compose -f infra/compose.prod.yml --env-file <sample> config` shows the three variables on the API | Configuration check, done in the pull request |

## Out of scope

- HTTPS for PROD (GPW-121). Until then the Basic login travels over HTTP, as in QA.
- Sharing the PROD docs password with the instructor: it is given to him in person or through a private channel, never in Jira, GitHub or e-mail threads with others.
