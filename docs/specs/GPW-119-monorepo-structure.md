# GPW-119 — Monorepo structure

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven Morales |
| Reviewer | Jhon Avila |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-10 |
| Jira | GPW-119 |
| Requirements | Step 1 of 2 before GPW-109 (Turborepo); one repository for web, desktop, mobile, API, landing and CMS |

## Context

Live Auctions has a web app, a Windows desktop app, an Android app and a Spring Boot API, plus an Astro landing page and its Strapi CMS. Keeping them in one repository with npm workspaces lets one `npm ci` install the apps that share the web build, keeps one lockfile for them, and gives every app the same commands from the root.

The four npm workspaces are `apps/web`, `apps/desktop`, `apps/mobile` and `apps/api`. `apps/landing` and `apps/cms` stay outside the workspaces and keep their own `package-lock.json`: Strapi 5 brings its own large dependency tree, and the landing build needs the CMS running, so installing them with the other apps would slow down every install and CI run without any shared code.

## Domain model (DDD)

Not applicable: this task defines the repository layout and the workspaces, not domain behaviour.

## Acceptance criteria

1. **Given** a clean clone, **when** `npm ci` runs at the root, **then** npm installs the four workspaces (`apps/web`, `apps/desktop`, `apps/mobile`, `apps/api`) from the single root `package-lock.json`, under Node `>=22.23.4` and `npm@10.9.9`.
2. **Given** `apps/api`, **when** `npm run build -w live-auctions-api` or `npm run test -w live-auctions-api` runs, **then** its `package.json` calls the Maven wrapper (`scripts/maven.cjs` runs `mvnw` or `mvnw.cmd`), so the API runs with the same commands as the other apps.
3. **Given** the root of the repository, **then** it has one `.gitignore`, one `.editorconfig` and one `.nvmrc` with Node 22, and every app keeps its own `README.md`.
4. **Given** the root `README.md`, **then** it shows the folder layout (`apps/`, `docs/`, `infra/`, `scripts/`) and how each app starts.

## Contract

| Interface | Change |
|---|---|
| Root `package.json` | `"workspaces": ["apps/web", "apps/desktop", "apps/mobile", "apps/api"]`, `"engines": { "node": ">=22.23.4" }`, `"packageManager": "npm@10.9.9"` |
| Root `package-lock.json` | One lockfile for the four workspaces |
| `apps/api/package.json` and `apps/api/scripts/maven.cjs` | Scripts `build` and `test` that wrap the Maven wrapper on Windows, macOS and Linux (pull request #82) |
| Root `.gitignore` | Build output (`node_modules/`, `dist/`, `target/`, `.turbo/`, `apps/desktop/release/`), environment files and signing keys |
| Root `.editorconfig` | UTF-8, LF, 2 spaces; 4 spaces for the API Java and XML; CRLF for Windows scripts |
| Root `.nvmrc` | `22` |
| Top-level folders | `apps/` (`web`, `desktop`, `mobile`, `api`, `landing`, `cms`), `docs/`, `infra/`, `scripts/`, `.github/` |
| Documentation | Root `README.md` (layout and commands), `CONTRIBUTING.md`, one `README.md` per app |

## Plan

- Put every app under `apps/` and declare the four apps that share the web build or the root commands as npm workspaces.
- Wrap the Maven wrapper in `apps/api/package.json` so Turborepo (GPW-109) can call the API.
- Add the shared root files (`.gitignore`, `.editorconfig`, `.nvmrc`) and document the layout in the root `README.md`.

## Tasks

- [x] Organize the top-level folders (`apps/`, `docs/`, `infra/`, `scripts/`, `.github/`).
- [x] Configure the npm workspaces and the single root lockfile.
- [x] Add `apps/api/package.json` with the Maven wrapper scripts (#82).
- [x] Add the root `.gitignore`, `.editorconfig` and `.nvmrc`.
- [x] Document the layout and the commands in the root `README.md`.
- [ ] Review by Jhon and approval by the Product Owner.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | `npm ci` on a clean clone; `node_modules/live-auctions-web`, `-desktop`, `-mobile` and `-api` link to their folders; there is no `package-lock.json` in those four apps | CLI |
| 2 | `npm run build -w live-auctions-api` with a JDK 17 creates `apps/api/target/*.jar` | CLI |
| 3 | List the root files and the `README.md` of each app | Review |
| 4 | Follow the root `README.md` on a clean clone | Manual |

## Out of scope

- `apps/landing` and `apps/cms` as npm workspaces: they keep their own lockfile for the reasons in *Context*.
- `packages/config` (shared TypeScript and lint settings) and `packages/api-client` (shared API types): not needed yet. Desktop and mobile package the web build and do not import its code, so only `apps/web` uses the API types today. They are proposed for Sprint 3 or later, if a second app starts calling the API directly.
- Turborepo tasks and caching (GPW-109) and the CI/CD workflows (GPW-114).

## Open questions for the Product Owner

None.
