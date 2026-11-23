# Live Auctions (Subastas en vivo)

University Web Programming project: a real-time auction platform accessible from mobile, tablet and desktop browsers.

> Status: **Sprint 1 - planning and design foundations.** No application code yet. Technology choices below are proposals until confirmed by the team and the instructor.

## Repository layout (monorepo)

| Path | Purpose | Status |
|---|---|---|
| `apps/landing` | Informational landing page (Astro, Jamstack) | Jamstack demo (GPW-7) |
| `apps/web` | Auction web app (React; Vite vs Next.js pending ADR) | Placeholder |
| `apps/api` | Backend API (Java 17, Spring Boot) | Placeholder |
| `docs` | Requirements, architecture, diagrams, reports (English) | In progress |
| `infra` | Containers and deployment (no deployment in Sprint 1) | Placeholder |
| `.github` | PR template and workflows | Ready |

## Team and workflow

- Planning and tracking: Jira project **GPW** (every task has a key like `GPW-12`).
- Roles rotate every sprint (weekly, Friday to Thursday).
- Branches: `dev` (integration) -> `test` (QA) -> `main` (production).
- Every change goes through a Pull Request reviewed by someone other than the author.
- Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening your first branch.

## Language policy

All documentation, commits, PRs and issues are written in **English**. Oral presentations are in Spanish.
