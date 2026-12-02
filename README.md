# Live Auctions (Subastas en vivo)

University Web Programming project: a real-time auction platform accessible from mobile, tablet and desktop browsers.

> Status: **end of Sprint 1.** The auction app runs as a functional prototype with a simulated backend. Architecture decisions are proposed in [`docs/architecture`](docs/architecture/README.md) and await team approval.

## Repository layout (monorepo)

| Path | Purpose | Status |
|---|---|---|
| `apps/landing` | Informational landing page (Astro, Jamstack) | Jamstack demo (GPW-7) |
| `apps/cms` | Headless CMS for the landing page (Strapi 5) | Local demo (GPW-8) |
| `apps/web` | Auction web app (React + Vite, [ADR-0001](docs/architecture/adr/0001-web-app-react-vite.md)) | [Functional prototype](apps/web/README.md) (GPW-34) |
| `apps/api` | Backend API (Java 17, Spring Boot) | Placeholder |
| `docs` | Requirements, architecture, diagrams, reports (English) | In progress |
| `infra` | Containers and deployment (`deploy/deploy-web.sh` is used by the CD pipeline) | In progress |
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
| `npm run test` | Runs the tests of every workspace |
| `npm run typecheck` | Type-checks every workspace |
| `npx turbo run build --filter=live-auctions-web` | Builds a single app |

Workspaces: `apps/web`, `apps/desktop` (Windows) and `apps/mobile` (Android). `apps/landing` and `apps/cms` keep their own install, because the landing build needs the CMS running. `apps/api` (Maven) builds on its own.

## Try the prototype

After `npm run dev`, open http://127.0.0.1:5173 and follow the demo script in [`apps/web/README.md`](apps/web/README.md).

## Planning

- [Sprint 1 review](docs/sprints/sprint-1-review.md): delivered, open PRs and pending items.
- [Sprint 2 plan](docs/sprints/sprint-2-plan.md): goal, tasks by epic and acceptance criteria.

## Team and workflow

- Planning and tracking: Jira project **GPW** (every task has a key like `GPW-12`).
- Roles rotate every sprint (weekly, Friday to Thursday).
- Branches: `dev` (integration) -> `test` (QA) -> `main` (production).
- Every change goes through a Pull Request reviewed by someone other than the author.
- Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening your first branch.

## Language policy

All documentation, commits, PRs and issues are written in **English**. Oral presentations are in Spanish.
