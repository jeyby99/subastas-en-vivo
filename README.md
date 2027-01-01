# Live Auctions (Subastas en vivo)

University Web Programming project, Group 2: a real-time auction platform for the browser, Android, Windows and macOS. Sellers publish an item, buyers bid live, and the winner is charged when the auction closes.

> Status: **Sprint 5, beta.** The web app, the API and the database run in QA and PROD on AWS. QA has the newest version; PROD runs the last stable [release](https://github.com/jeyby99/subastas-en-vivo/releases). Payments run in QA with Stripe in test mode: no real money moves.

| Environment | Address | Branch |
|---|---|---|
| QA | https://grupo2qa.programacionwebuce.net | `test` |
| PROD | https://grupo2prod.programacionwebuce.net | `main` |
| Landing page | https://live-auctions.pages.dev | `dev` |

The Android and Windows apps are files of each [release](https://github.com/jeyby99/subastas-en-vivo/releases); macOS is in the ones from 1.2.0. PROD 1.1.0 shows the auctions but does not accept sign-ins from its domain: try the full flow in QA.

| To see | Go to |
|---|---|
| What runs today, from the servers to the tables | [As-built architecture](docs/architecture/as-built.md) |
| The whole project working on one computer | [Demo guide](docs/devops/demo-guide.md) |
| The endpoints | [OpenAPI](docs/api/openapi.yaml), [Postman](docs/api/postman/README.md) |
| How a change reaches QA and PROD | [CI/CD](docs/ci-cd/README.md) |
| Security | [OWASP Top 10](docs/security/owasp.md), [Cloudflare](docs/security/cloudflare.md) |

## Repository layout (monorepo)

| Path | Purpose | Status |
|---|---|---|
| `apps/landing` | Informational [landing page](https://live-auctions.pages.dev) (Astro, Jamstack) | Static site that reads the auctions API at build time (GPW-212, GPW-224) |
| `apps/cms` | Headless CMS (Strapi 5) | Local only. The landing page can read its informational pages from it (GPW-69) |
| `apps/notifications` | Notification service (Node.js, gRPC) | Local demo (GPW-157); it writes the notices of each closed auction in its log |
| `apps/web` | Auction web app (React + Vite, [ADR-0001](docs/architecture/adr/0001-web-app-react-vite.md)) | QA uses the real API. On your computer it starts with sample data |
| `apps/mobile` | Android app (Capacitor) that packages the `apps/web` build | QA and signed PROD APKs built in CI (GPW-116) |
| `apps/desktop` | Windows and macOS app (Electron) that packages the `apps/web` build | Installers for QA and PROD built in CI (GPW-117, GPW-221) |
| `apps/api` | Backend API (Java 17, Spring Boot, hexagonal, [ADR-0003](docs/architecture/adr/0003-hexagonal-api.md)) | Accounts, auctions, live bids with STOMP, and payments with Stripe. Optional pieces: [as-built, 5.1](docs/architecture/as-built.md#51-api-features-and-hexagonal-layers) |
| `docs` | Requirements, architecture, diagrams, specs, reports (English) | Updated with each task |
| `infra` | Containers and deployment (the CD pipeline deploys `beanstalk/`) | In use by QA and PROD |
| `.github` | PR template and workflows: PR checks and CI/CD ([docs/ci-cd](docs/ci-cd/README.md)) | Ready |

## Working in the monorepo

The auction app is an npm workspace. Install it once from the repository root (Node 22, see `.nvmrc`):

```powershell
npm.cmd ci
npm.cmd run dev
```

Tasks run through [Turborepo](https://turborepo.com) (`turbo.json`), which caches builds and runs them in dependency order.

| Command (from the root) | What it does |
|---|---|
| `npm run dev` | Starts the auction web app (`apps/web`) |
| `npm run build` | Builds every workspace (cached) |
| `npm run test` | Runs the tests of every workspace (the API tests need Docker running) |
| `npm run typecheck` | Type-checks every workspace |
| `npx turbo run build --filter=live-auctions-web` | Builds a single app |

Workspaces: `apps/web`, `apps/desktop` (Windows), `apps/mobile` (Android) and `apps/api` (Spring Boot; its `build` and `test` scripts run the Maven wrapper and need a JDK 17). `apps/landing`, `apps/cms` and `apps/notifications` keep their own install, so they stay out of the root `npm ci`.

## Run the full stack locally

Every team member can run PostgreSQL, the API and the web app on their own machine (GPW-115). The database and the API run in Docker; the web app runs on your machine with Vite, so changes reload at once.

You need Docker Desktop (running) and Node.js 22.23.4 or newer (`.nvmrc`). A JDK is not needed: Docker builds the API. From the repository root:

```powershell
docker compose -f infra/compose.local.yml up --build -d --wait
npm.cmd ci
npx turbo run dev
```

The first `up` takes a few minutes while Maven downloads the API dependencies. Then open http://127.0.0.1:5173.

| What | Where | Notes |
|---|---|---|
| Web app (Vite) | http://127.0.0.1:5173 | The Vite dev server sends `/api` and `/ws` to the API, like Nginx does in the web image |
| API | http://localhost:8081/api/auctions, http://localhost:8081/actuator/health | Built from `apps/api`; Flyway creates the schema when it starts |
| PostgreSQL | `localhost:5432`, database, user and password `live_auctions` | For IDE database tools; only reachable from your machine |

The web app uses its in-browser mock API by default. To use this API instead, create `apps/web/.env.local` with `VITE_API_MODE=http` (see `apps/web/.env.example`) and restart the dev server. QA and PROD builds take the mode from Actions variables ([API of each environment](docs/ci-cd/README.md#api-of-each-environment)).

Stop the stack with `docker compose -f infra/compose.local.yml down`; add `-v` to delete the database. `infra/compose.local.yml` reuses the `db` and `api` services of the root `compose.yaml`; run `docker compose up --build` instead to get the whole stack in containers, web included, on http://localhost:8080.

**Desktop app against the local stack.** With `npx turbo run dev` running, start `npm.cmd run start:local -w live-auctions-desktop`. The Electron window loads the Vite dev server instead of `apps/web/dist`, so it calls the local API through the same proxy. Packaged `.exe` files ignore this option.

**Android app against the local stack (emulator).** With `npx turbo run dev` running:

```powershell
npm.cmd run sync:local -w live-auctions-mobile
cd apps/mobile/android
.\gradlew.bat assembleDebug -PliveAuctionsEnv=local
```

Install `app/build/outputs/apk/debug/app-debug.apk` on the emulator. The app is called "Subastas Local" (`com.liveauctions.mobile.local`) and loads the Vite dev server at `http://10.0.2.2:5173`, the address of your computer as seen from the Android emulator. To use another address, set `$env:LIVE_AUCTIONS_DEV_URL` before `sync:local`. Only this local variant allows plain `http`; the QA and PROD apps keep cleartext traffic and mixed content off. Run `sync:qa` or `sync:prod` again before building those.

### Common problems

| Problem | Fix |
|---|---|
| `ports are not available` or `address already in use` for 5432 or 8081 | Another program uses the port, often a PostgreSQL installed on Windows. Find it with `netstat -ano \| findstr :5432` and stop it, or move the container: `$env:DB_PORT=5433` (or `$env:API_PORT=8082`) before `docker compose ... up`. If you move the API, also set `$env:DEV_API_PROXY_TARGET="http://127.0.0.1:8082"` before `npx turbo run dev`. |
| Vite prints `Port 5173 is in use, trying another one` | Another dev server is running. Use the URL Vite prints, or stop the other server: the desktop and Android local builds expect port 5173. |
| `401 Unauthorized` or `authentication required` when Docker pulls an image | Docker Desktop keeps an old Docker Hub login. Run `docker logout` (public images need no login) or `docker login` again, then retry. |
| `error during connect` or `cannot find the file specified ... dockerDesktopLinuxEngine` | Docker Desktop is not running. Start it and wait until it says it is running. |
| `/bin/sh^M: bad interpreter` or `./mvnw: not found` when running `mvnw` outside Docker | The Maven wrapper got Windows (CRLF) line endings. `.gitattributes` keeps it LF: run `git checkout -- apps/api/mvnw` after pulling, or use `apps\api\mvnw.cmd` on Windows. The Docker build already removes CR characters. |
| `npm ci` fails with `EBADENGINE`, or the API does not compile | Check the versions: Node.js 22.23.4 or newer for the workspace (`node -v`), Node.js 24 for the Capacitor CLI (`sync:*`), JDK 17 to build the API outside Docker (`java -version`), JDK 21 and the Android SDK for the Android app. |
| API tests (`mvnw.cmd test`) fail with `Could not find a valid Docker environment` | The tests start PostgreSQL with Testcontainers, which needs Docker. Start Docker Desktop before running them. |
| The `api` container stays `unhealthy` or restarts | Read `docker compose -f infra/compose.local.yml logs api`. A database left by an older branch can fail the Flyway check: `down -v` deletes it, then run `up` again. |

## Try the prototype

After `npm run dev`, open http://127.0.0.1:5173 and follow the demo script in [`apps/web/README.md`](apps/web/README.md).

## Architecture

- [As-built architecture](docs/architecture/as-built.md): what runs today.
- [Architecture overview](docs/architecture/README.md): containers, contracts and decision records (ADRs).
- [Design principles and architectures](docs/architecture/design-principles.md): SOLID, DRY, KISS, YAGNI and the architectures in use, each with an example from the code.

## Planning

- Sprint reviews: [1](docs/sprints/sprint-1-review.md), [2](docs/sprints/sprint-2-review.md), [3](docs/sprints/sprint-3-review.md) and [4](docs/sprints/sprint-4-review.md). Sprint 5 runs from 2026-12-21 to 2027-01-04.
- [Specs](docs/specs/README.md): each task is written and approved before its code.
- [Release records](docs/release/): what was checked in each version of QA and PROD.

## Team and workflow

- Planning and tracking: Jira project **GPW** (every task has a key like `GPW-12`).
- Roles rotate every sprint.
- Branches: `dev` (integration) -> `test` (QA) -> `main` (production).
- Every change goes through a Pull Request reviewed by someone other than the author.
- Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening your first branch.

## Language policy

All documentation, commits, PRs and issues are written in **English**. Oral presentations are in Spanish.
