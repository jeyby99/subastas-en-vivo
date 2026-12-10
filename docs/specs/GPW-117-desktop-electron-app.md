# GPW-117 — Desktop app with Electron

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven Morales |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-10 |
| Jira | GPW-117 |
| Requirements | Delivery of 2026-12-03: the same app on web, mobile and desktop, with QA and PROD builds; branch model `dev` → `test` (QA) → `main` (PROD) |

## Context

`apps/desktop` is a Windows app built with Electron. It does not have screens of its own: it shows the build of `apps/web` (`apps/web/dist`) in an Electron window, served from the custom `app://web` scheme so the React Router paths keep working. `electron-builder` packages it as a **portable executable** (`"target": "portable"`), not an installer: `LiveAuctions-QA.exe` and `LiveAuctions-PROD.exe` run without being installed.

The QA and PROD builds take their data source at build time, like the Android app (GPW-100, #90 and #106). CI runs `scripts/api-build-config.sh` with the Actions variables `VITE_API_MODE_<QA|PROD>` and `VITE_API_BASE_URL_<QA|PROD>`. While `VITE_API_MODE_<env>` is not `http`, or there is no API Gateway address for that environment, the build keeps the sample data of the web app.

## Domain model (DDD)

- **Bounded context:** none of its own. The desktop app is a client of Accounts, Catalog and Bidding through the same web build.
- **Aggregate and entities touched:** none; the app never changes an `Auction` or a `Bid` except through the API.
- **Invariants this task must protect:**
  - The server clock and the API rules decide closing times and bids; the desktop shell does not change them.
  - A QA build never calls the PROD API, and the other way round.
- **Domain events published or consumed:** the price, bid and status events of STOMP, consumed by the web build as on the web.

## Acceptance criteria

1. **Given** `apps/web` is built, **when** the desktop app starts (`npm run start -w live-auctions-desktop`), **then** an Electron window shows the web app from `app://web`, and a deep link such as `/subastas/<id>` opens the right screen.
2. **Given** a pull request or a push, **when** the job `Desktop - build the Windows app` runs, **then** it builds the web app and packages one portable executable: `LiveAuctions-PROD.exe` for `main` and pull requests to `main`, `LiveAuctions-QA.exe` for every other branch.
3. **Given** the desktop window, **then** it runs with `contextIsolation: true`, `nodeIntegration: false` and `sandbox: true`; an `https://` link to another site opens in the system browser (`setWindowOpenHandler` with `shell.openExternal`), and the window never navigates away from the app origin.
4. **Given** the Actions variables `VITE_API_MODE_<QA|PROD>` and `VITE_API_BASE_URL_<QA|PROD>`, **when** a push to `test` or `main` builds the QA or the PROD executable, **then** that build calls the API of its own environment, or keeps the sample data while the mode is not `http` or there is no base URL. Builds of pull requests and of `dev` always use the sample data.
5. **Given** the desktop app open in an auction room and connected to an API, **when** another client places a valid bid on that auction, **then** the price and the bid list in the desktop window update without a reload.

## Contract

| Interface | Change |
|---|---|
| `apps/desktop/main.cjs` | Electron main process: `app://web` scheme over the web build, secure `webPreferences`, external links in the system browser, `--dev-server` for the local stack |
| `apps/desktop/package.json` | Scripts `start`, `start:local`, `package:qa` and `package:prod`; `electron-builder` with `"win": { "target": "portable" }` and the web build in `extraResources` |
| `.github/workflows/ci-cd.yml` | Job `Desktop - build the Windows app` (every run): `scripts/api-build-config.sh` with `VITE_API_MODE_<env>` and `VITE_API_BASE_URL_<env>`, then `package:qa` or `package:prod` |
| Outputs | `LiveAuctions-QA.exe` and `LiveAuctions-PROD.exe` (portable), kept as run artifacts; a push to `test` or `main` attaches them to the QA or PROD GitHub release |

## Plan

- Load the web build in Electron instead of duplicating screens.
- Lock down the renderer with the secure defaults above and keep external links out of the app.
- Package one portable executable per environment in CI, with the API chosen at build time.

## Tasks

- [x] `apps/desktop` with `main.cjs` and the `electron-builder` configuration.
- [x] Portable QA and PROD executables built in CI.
- [x] Secure defaults and external links in the system browser.
- [x] Build-time API per environment (`VITE_API_MODE_<env>`, `VITE_API_BASE_URL_<env>`).
- [ ] Review by Julián and approval by the Product Owner.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | `npm run build -w live-auctions-web`, then `npm run start -w live-auctions-desktop`; open an auction from the list and reload on its URL | Manual |
| 2 | The job `Desktop - build the Windows app` is green and keeps the run artifact `desktop-exe-qa` (or `desktop-exe-prod` for `main`) | CI |
| 3 | Read `webPreferences` and `setWindowOpenHandler` in `apps/desktop/main.cjs`; click an external `https://` link and check it opens in the browser | Review, manual |
| 4 | On a push to `test`, read the step "Choose the data source and the API" of the job: `scripts/api-build-config.sh` sets `VITE_API_MODE` and `VITE_API_BASE_URL` for the build, or warns when the base URL is missing | CI |
| 5 | Open the same auction in the desktop app and in a browser signed in as another buyer; bid from the browser and watch the desktop window | Manual |

## Out of scope

- Listing the auctions through **API Gateway** from the desktop app (Jira): it depends on QA and PROD having their gateway address (GPW-113). Until then the QA and PROD builds keep the sample data or use the API of their environment as configured.
- An installer, auto-update and code signing of the `.exe`.
- macOS and Linux builds.

## Open questions for the Product Owner

None. Answered on 2026-12-04: the `.exe` files stay as run artifacts on every run, and only a push to `test` or `main` attaches them to the QA or PROD GitHub release.
