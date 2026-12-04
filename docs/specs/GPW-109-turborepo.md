# GPW-109 — Turborepo task orchestration

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Steven Morales |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | |
| Jira | GPW-109 |
| Requirements | Monorepo build/task orchestration (`turbo@2.11.13`, Node `>=22.23.4`, `npm@10.9.9`) |

## Context

With multiple applications and workspaces inside the repository, running builds, linting, type-checking, and tests manually across packages is slow and inconsistent. Turborepo (`turbo@2.11.13`) orchestrates workspace tasks with dependency awareness and caching on top of npm workspaces (`npm@10.9.9`) and Node `>=22.23.4`.

## Domain model (DDD)

- **Bounded context:** Cross-cutting platform / build tooling (supports Accounts, Catalog, Bidding, Payments, and Realtime workspaces)
- **Aggregate and entities touched:** Build and task graph configuration only; no domain aggregates or runtime entities are modified.
- **Invariants this task must protect:**
  - Task execution respects workspace dependency ordering (`dependsOn`) so upstream dependencies build before dependent workspaces.
  - Cached task outputs accurately reflect inputs and environment/file changes without stale false positives.
- **Domain events published or consumed:** None (build-time task orchestration only).

## Acceptance criteria

1. **Given** the monorepo configured with Node `>=22.23.4`, `npm@10.9.9`, and `turbo@2.11.13`, **when** a Turborepo pipeline task (such as `build`, `lint`, `test`, or `check`) is invoked from the repository root, **then** Turborepo resolves workspace dependencies and executes the configured tasks.
2. **Given** a subsequent run of a cached Turborepo task with unchanged inputs, **when** the command runs again, **then** Turborepo reuses cached results (`CACHE HIT`) to speed up execution.
3. **Given** changes to a workspace's source files or dependencies, **when** the task runs again, **then** Turborepo invalidates cache for affected workspaces and re-runs required tasks.

## Contract

| Interface | Change |
|---|---|
| Root `turbo.json` | Defines Turborepo task pipeline (`tasks` / `pipeline`), dependency graph (`dependsOn`), outputs, and cache inputs |
| Root `package.json` | Exposes `turbo` (`2.11.13`) scripts and enforces `engines` (`node >=22.23.4`, `npm@10.9.9`) alongside workspaces |
| Workspace `package.json` files | Define task scripts (`build`, `lint`, `test`, etc.) consumed by Turborepo |

## Plan

- Configure root `turbo.json` with task dependencies, outputs, and cache behavior across monorepo workspaces.
- Align root and workspace npm scripts with `turbo@2.11.13` under Node `>=22.23.4` and `npm@10.9.9`.
- Verify cache hit/miss behavior and CI compatibility.

## Tasks

- [x] Install and configure `turbo@2.11.13` and `turbo.json` at the repository root.
- [x] Wire workspace scripts (`apps/web`, `apps/desktop`, `apps/mobile`, etc.) into Turborepo tasks.
- [ ] Verify cache behavior and execution across clean and incremental runs.
- [ ] Reviewer and Product Owner review and approval.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Run Turborepo task from root and confirm all targeted workspaces execute in dependency order | CLI / Integration |
| 2 | Re-run the same command without file changes and verify Turborepo cache hit | CLI / Cache |
| 3 | Modify a file in a workspace and re-run to verify cache miss and re-execution | CLI / Cache |

## Out of scope

- Application business logic inside `apps/api`, `apps/web`, `apps/mobile`, or `apps/desktop`.
- Remote caching billing/credentials setup unless configured in CI/CD tasks (`GPW-114`).

## Open questions for the Product Owner

- Which exact set of root npm scripts (`build`, `dev`, `lint`, `typecheck`, `test`) should be standardized as the required checks across all JS/TS workspaces?