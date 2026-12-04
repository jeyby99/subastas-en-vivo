# GPW-117 — Desktop app with Electron

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven Morales |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | |
| Jira | GPW-117 |
| Requirements | Monorepo desktop workspace (`apps/desktop`) |

## Context

To give users a desktop distribution option alongside the web and mobile clients in the Live Auctions monorepo, `apps/desktop` wraps the web application inside an Electron shell (`main.cjs`) and packages environment-specific installers (`LiveAuctions-QA.exe` and `LiveAuctions-PROD.exe`) using `electron-builder`.

## Domain model (DDD)

- **Bounded context:** Accounts / Bidding / Catalog / Realtime (desktop client shell over the web application)
- **Aggregate and entities touched:** Client presentation layer only; does not mutate domain aggregates directly or bypass API / STOMP domain rules.
- **Invariants this task must protect:**
  - Server clock remains authoritative for auction start, bidding windows, and closing times (`closesAt`); the desktop shell does not override timing or bidding rules.
  - QA and PROD desktop builds target their respective environment configurations without cross-environment mix-ups.
- **Domain events published or consumed:** Consumes UI/web state and STOMP real-time updates rendered by the hosted web client (`Auction`, `Bid` views).

## Acceptance criteria

1. **Given** the `apps/desktop` workspace in the monorepo, **when** Electron starts via `main.cjs`, **then** it launches the desktop application window pointing to the configured web target.
2. **Given** `electron-builder` is configured for `apps/desktop`, **when** packaging for QA or PROD targets, **then** it produces the corresponding installer artifacts (`LiveAuctions-QA.exe` and `LiveAuctions-PROD.exe`).
3. **Given** a user interacts with auctions in the desktop app, **when** viewing prices, bids, or auction status, **then** rules and real-time updates match the backend domain contract.

## Contract

| Interface | Change |
|---|---|
| `apps/desktop/main.cjs` | Electron main process entry point managing window creation and lifecycle |
| `electron-builder` packaging targets | Produces `LiveAuctions-QA.exe` and `LiveAuctions-PROD.exe` installer outputs |
| Monorepo workspace (`apps/desktop`) | Integrated as a workspace package under npm workspaces / Turborepo |

## Plan

- Verify and document the Electron main entry (`apps/desktop/main.cjs`) and window lifecycle behavior.
- Configure and document `electron-builder` build targets for `LiveAuctions-QA.exe` and `LiveAuctions-PROD.exe`.
- Align workspace scripts so `apps/desktop` participates cleanly in monorepo builds and checks.

## Tasks

- [x] Scaffold `apps/desktop` workspace with `main.cjs` and `electron-builder` configuration.
- [x] Configure QA and PROD packaging outputs (`LiveAuctions-QA.exe` and `LiveAuctions-PROD.exe`).
- [ ] Verify packaging and runtime behavior in CI / local environment.
- [ ] Reviewer and Product Owner review and approval.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Run `apps/desktop` with `main.cjs` and verify the Electron window opens without startup errors | Manual / Smoke |
| 2 | Run `electron-builder` packaging for QA and PROD and confirm `LiveAuctions-QA.exe` and `LiveAuctions-PROD.exe` are generated | Build / CI |
| 3 | Open an auction room in the desktop wrapper and verify live price/bid updates and rule enforcement | Integration |

## Out of scope

- Native OS auto-update infrastructure or code-signing certificate provisioning unless handled in release/CI tasks.
- Re-implementing bidding or payment business logic inside the Electron main process.

## Open questions for the Product Owner

- Should `LiveAuctions-QA.exe` and `LiveAuctions-PROD.exe` be attached as release/build artifacts on every branch or only on release/environment workflows?