# GPW-119 — Monorepo structure

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | |
| Jira | GPW-119 |
| Requirements | Monorepo organization for web, API, mobile, desktop, and infrastructure |

## Context

The Live Auctions platform delivers a web frontend, a desktop client, an Android mobile client, and a Spring Boot API alongside shared deployment infrastructure and documentation. Organizing all components in a single npm workspaces monorepo keeps contracts, CI/CD pipelines, and versioned releases aligned across `dev`, `test`, and `main`.

## Domain model (DDD)

Not applicable: this task defines repository directory layout and workspace boundaries rather than domain logic.

## Acceptance criteria

1. **Given** the repository root, **when** a developer runs `npm install`, **then** npm resolves the configured workspaces (`apps/web`, `apps/desktop`, `apps/mobile`, `apps/api`) under Node `>=22.23.4` (`npm@10.9.9`) with a single root `package-lock.json`.
2. **Given** a contributor inspects the root layout, **then** application workspaces reside under `apps/`, deployment configs under `infra/`, automation helpers under `scripts/`, and technical/spec documentation under `docs/`.
3. **Given** a developer reads `README.md` and `CONTRIBUTING.md`, **then** the documented directory map, branch model, and setup commands match the repository structure.

## Contract

| Interface | Change |
|---|---|
| Root `package.json` | Defines `"workspaces": ["apps/web", "apps/desktop", "apps/mobile", "apps/api"]`, `"engines": { "node": ">=22.23.4" }`, and `"packageManager": "npm@10.9.9"` |
| Top-level directories | `apps/` (`api`, `desktop`, `mobile`, `web`), `docs/`, `infra/`, `scripts/`, `.github/` |
| Documentation | Root `README.md` and `CONTRIBUTING.md` |

## Plan

- Structure application workspaces under `apps/` (`live-auctions-web`, `live-auctions-desktop`, `live-auctions-mobile`, `live-auctions-api`).
- Configure root `package.json` with npm workspaces and Node/npm engine constraints.
- Document workspace layout and developer onboarding in `README.md`.

## Tasks

- [x] Organize top-level directories (`apps/`, `docs/`, `infra/`, `scripts/`, `.github/`).
- [x] Configure npm workspaces in root `package.json` (`apps/web`, `apps/desktop`, `apps/mobile`, `apps/api`).
- [x] Document repository structure in `README.md`.
- [ ] Joel reviews and approves.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Run `npm ci` at repository root and check workspace symlinks in `node_modules/` | Integration |
| 2 | Review directory tree against `README.md` | Review |
| 3 | Follow `README.md` setup instructions on a clean clone | Manual |

## Out of scope

- Turborepo task graph and build caching (covered in GPW-109).
- CI/CD workflows and environment deployments (covered in GPW-114).

## Open questions for the Product Owner

- None.