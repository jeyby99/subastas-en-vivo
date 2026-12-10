# GPW-109 — Turborepo task orchestration

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven Morales |
| Reviewer | Jhon Avila |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-10 |
| Jira | GPW-109 |
| Requirements | Step 2 of 2 after GPW-119 (monorepo structure); CI/CD pipeline of GPW-114 |

## Context

The monorepo has four npm workspaces (`apps/web`, `apps/desktop`, `apps/mobile`, `apps/api`). Running the same task in each one by hand is slow and easy to get wrong. Turborepo (`turbo@2.11.13`, Node `>=22.23.4`, `npm@10.9.9`) runs a task in every workspace that defines it, in dependency order, and caches the outputs so an unchanged workspace is not built twice.

What `turbo.json` on `dev` defines today:

| Task | Depends on | Cached outputs |
|---|---|---|
| `build` | `^build` | `dist/**` (web), `target/**` (API) |
| `test` | `^build` | none (results only) |
| `test:coverage` | `^build` | `coverage/**` |
| `typecheck` | none | none |
| `dev` | none | not cached (`cache: false`, `persistent: true`) |

Which workspace takes part in each task depends on its scripts: `apps/web` has `build`, `test`, `test:coverage`, `typecheck` and `dev`; `apps/api` has `build` and `test`, which wrap the Maven wrapper (GPW-119); `apps/desktop` and `apps/mobile` have no `build` or `test` script, because they package the web build (`package:qa`, `sync:qa` and their PROD versions).

## Domain model (DDD)

Not applicable: this task changes build tooling only. No aggregate, entity or domain event is touched.

## Acceptance criteria

1. **Given** a clean clone with `npm ci` run at the root, **when** `npm run build` (`turbo run build`) runs, **then** Turborepo builds `apps/web` into `dist/` and `apps/api` into `target/` (the API build needs a JDK 17).
2. **Given** a build that already ran, **when** the same command runs again with no change, **then** Turborepo restores the outputs from its cache and reports `FULL TURBO` (every task a cache hit).
3. **Given** a change to a source file of a workspace, **when** the build runs again, **then** that workspace reports `cache miss` and is built again.
4. **Given** the root, **when** `npx turbo run build --filter=live-auctions-web` runs, **then** only the web app is built.
5. **Given** the pull request checks of GPW-114, **when** the job `Web - typecheck and unit tests` runs, **then** it calls `npx turbo run typecheck` and `npx turbo run test:coverage` instead of per-app scripts.
6. **Given** the root `README.md`, **then** it lists the Turborepo commands (`npm run dev`, `build`, `test`, `typecheck` and `npx turbo run build --filter=…`) and what each one does.

## Contract

| Interface | Change |
|---|---|
| Root `turbo.json` | Tasks `build`, `test`, `test:coverage`, `typecheck` and `dev`, with `dependsOn` and the cached outputs listed in *Context* |
| Root `package.json` | `turbo` `2.11.13` as a dev dependency; scripts `dev`, `build`, `test` and `typecheck` call `turbo run` |
| Workspace `package.json` files | Expose the scripts that Turborepo runs (`build`, `test`, `test:coverage`, `typecheck`, `dev`) |
| `.github/workflows/ci-cd.yml` | The web checks run `npx turbo run typecheck` and `npx turbo run test:coverage` |
| Root `README.md` | Table of Turborepo commands |

## Plan

- Keep one root `turbo.json` with the five tasks above; a workspace takes part in a task by defining the script.
- Use the root scripts and `npx turbo run … --filter=<package>` for one app.
- Leave the Maven job, the Android build and the Windows build in CI as they are: they package artifacts that Turborepo does not cache today (see *Out of scope*).

## Tasks

- [x] Install `turbo@2.11.13` and add `turbo.json` at the repository root.
- [x] Wire the workspace scripts into the Turborepo tasks.
- [x] Call Turborepo from the web checks in CI (GPW-114).
- [x] Document the commands in the root `README.md`.
- [x] Verify cache behavior: on `dev` (2026-12-09), a second `npx turbo run build --filter=live-auctions-web` reported `Cached: 1 cached, 1 total` and `FULL TURBO`; after editing `apps/web/src/main.tsx` the next run reported `cache miss`.
- [ ] Review by Jhon and approval by the Product Owner.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | `npm ci` then `npm run build`; `apps/web/dist` and `apps/api/target` exist | CLI |
| 2 | Run the same build again; the summary shows `FULL TURBO` | CLI |
| 3 | Edit a web source file and run again; the log shows `cache miss` for `live-auctions-web` | CLI |
| 4 | `npx turbo run build --filter=live-auctions-web`; the summary shows one task | CLI |
| 5 | Read the job `Web - typecheck and unit tests` in `.github/workflows/ci-cd.yml` and its log on a pull request | Review, CI |
| 6 | Read the root `README.md` | Review |

## Out of scope

- A `lint` task: no workspace has a linter yet; it is not required in Sprint 2 (answer of the Product Owner).
- `build` and `test` tasks for `apps/desktop` and `apps/mobile`, and caching their Windows and Android outputs: both apps package the web build with their own scripts, so `--filter` for them and moving their CI jobs to Turborepo are left for a later sprint.
- Running the Maven job of CI through Turborepo: it keeps calling the Maven wrapper directly.
- Remote caching (Vercel or a self-hosted cache).

## Open questions for the Product Owner

None. Answered on 2026-12-04: every JS/TS workspace exposes `build`, `typecheck`, `test` and `dev` where it applies, as `turbo.json` has today; `lint` is not required in Sprint 2.
