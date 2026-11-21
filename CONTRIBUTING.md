# Contributing

## Branches

| Branch | Purpose |
|---|---|
| `main` | Production. Reviewed and approved work only. Never push directly. |
| `test` | QA / staging. Receives promotions from `dev`. Never push directly. |
| `dev` | Integration branch. Feature branches are merged here via Pull Request. |
| `feature/GPW-<n>-<short-name>` | New work, for example `feature/GPW-7-astro-landing` |
| `docs/GPW-<n>-<short-name>` | Documentation, for example `docs/GPW-9-jamstack-report` |
| `fix/GPW-<n>-<short-name>` | Bug fixes |
| `chore/GPW-<n>-<short-name>` | Tooling and maintenance |

Rules: lowercase letters, digits and hyphens only; always start from the Jira task key.

## Commits (Conventional Commits)

Format: `<type>(GPW-<n>): <imperative summary in English>`

Types: `feat`, `fix`, `docs`, `chore`, `refactor`, `test`, `ci`, `build`, `style`, `perf`.

Examples:

- `docs(GPW-9): add Jamstack report draft`
- `feat(GPW-7): add hero section to the Astro landing page`

## Pull Requests

1. Branch from `dev`.
2. Open the PR against `dev`. The title follows the commit format, for example `docs(GPW-9): add Jamstack report`.
3. Fill in the PR template and request the reviewer named in the Jira task.
4. The author never reviews their own PR. At least one approval is required.
5. Promotion path: `dev` -> `test` (QA) -> `main` (production). Each step is a PR. The `test` -> `main` PR is reviewed and approved by the instructor.

The `PR checks` workflow blocks a PR whose title or branch name does not follow these rules.

## Language

Everything in this repository is written in English. Interface text for Ecuadorian users may be in Spanish.
