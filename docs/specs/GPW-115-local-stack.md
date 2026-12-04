# GPW-115 — Run the full stack locally on every team member's machine

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Steven |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-03 |
| Jira | GPW-115 |
| Requirements | Thursday 2026-12-03 delivery: every member can develop and demo against the real API |

## Context

The front end (GPW-99 to GPW-101) and the back end (GPW-95 to GPW-98) are built at the same time. To
connect them before QA exists, each member needs PostgreSQL and the API on their own Windows machine,
with the web app reloading on every change, and a way to point the Android and desktop apps at the
same local API.

## Domain model (DDD)

Not applicable: this task sets up the development environment and does not change the auction domain.

## Acceptance criteria

1. **Given** Docker Desktop and Node.js 22.23.4 or newer, **when** a member runs
   `docker compose -f infra/compose.local.yml up --build -d --wait`, **then** PostgreSQL and the API
   start, Flyway creates the schema, and `http://localhost:8081/actuator/health` answers `UP`. No JDK
   is needed.
2. **Given** the local stack and `VITE_API_MODE=http` in `apps/web/.env.local`, **when** the member
   runs `npm.cmd ci` and `npx turbo run dev`, **then** the web app opens on `http://127.0.0.1:5173`
   and the Vite dev server sends `/api` and `/ws` to the local API. Without that line the web app uses
   its in-browser mock API.
3. **Given** `npm.cmd run start:local -w live-auctions-desktop`, **then** the Electron window loads the
   Vite dev server and uses the local API through the same proxy.
4. **Given** the `local` Android build (`sync:local`, `assembleDebug -PliveAuctionsEnv=local`), **then**
   the app "Subastas Local" loads `http://10.0.2.2:5173` on the emulator. Only this build allows plain
   `http`; the QA and PROD builds keep cleartext traffic off.
5. **Given** `infra/compose.local.yml`, **then** it reuses the `db` and `api` services of the root
   `compose.yaml` through `extends`, so both files stay in step, and publishes PostgreSQL only on
   `127.0.0.1`.
6. The root `README.md` lists the common problems and their fixes (busy ports, Docker Desktop not
   running, old Docker Hub login, CRLF in `mvnw`, versions, Testcontainers, unhealthy API).
7. **Given** each team member (Steven, Jhon, Julián, Joel), **then** they run the local stack on their
   machine, sign in and see the auction list from the real API.

## Contract

| Interface | Value |
|---|---|
| Web app (Vite) | `http://127.0.0.1:5173` |
| API | `http://localhost:8081` (`API_PORT`) |
| PostgreSQL | `127.0.0.1:5432` (`DB_PORT`), database, user and password `live_auctions` (local only, not a secret) |
| Proxy target | `DEV_API_PROXY_TARGET`, default `http://127.0.0.1:8081` |
| Android emulator | `LIVE_AUCTIONS_DEV_URL`, default `http://10.0.2.2:5173` |

## Plan

- `infra/compose.local.yml` on top of `compose.yaml`.
- `apps/web/vite.config.ts`: proxy for `/api` and `/ws` (`ws: true`).
- `start:local` in `apps/desktop` and the `local` variant in `apps/mobile/android`.
- Root `README.md`: section "Run the full stack locally" and "Common problems".
- Risk: Windows machines differ (ports in use, CRLF, Docker Desktop versions). Each problem found
  while a member runs the stack goes into the table of criterion 6.

## Tasks

- [x] `infra/compose.local.yml` and the Vite proxy.
- [x] Desktop and Android builds against the local API.
- [x] Common problems in the root `README.md`.
- [ ] Update the root `README.md` and `apps/web/.env.example`: they still say the real API is not
      connected, but GPW-99 to GPW-101 are merged. Explain `VITE_API_MODE=http` in `.env.local`.
- [ ] Steven runs the local stack.
- [ ] Jhon runs the local stack.
- [ ] Julián runs the local stack.
- [ ] Joel runs the local stack.
- [ ] Steven reviews.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 5 | Each member follows the root `README.md` from a fresh clone | Manual |
| 3, 4 | Desktop window and Android emulator against the local stack | Manual |
| 6 | Review of the root `README.md` | Review |
| 7 | Each member marks their item in GPW-115 after signing in and seeing the auction list | Manual |

## Out of scope

- Running the Android app on a physical phone against the local API.
- Seeding demo data beyond what the Flyway migrations create.

## Open questions for the Product Owner

- None.
