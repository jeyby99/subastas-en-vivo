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

The type in the PR title sets the next release version (`MAJOR.MINOR.PATCH`, see [Versioning](docs/ci-cd/README.md#versioning)): `feat` raises MINOR, `fix` and the other types raise PATCH, and a `!` before the colon marks a breaking change that raises MAJOR, for example `feat(GPW-130)!: replace the bid API`. Choose the type that really describes the change.

Examples:

- `docs(GPW-9): add Jamstack report draft`
- `feat(GPW-7): add hero section to the Astro landing page`

## Pull Requests

1. Write the spec of the task in `docs/specs/` and get it approved by the Product Owner before coding (see [`docs/specs/README.md`](docs/specs/README.md)).
2. Branch from `dev`.
3. Open the PR against `dev`. The title follows the commit format, for example `docs(GPW-9): add Jamstack report`.
4. Fill in the PR template, link the spec, and request the reviewer named in the Jira task.
5. The author never reviews their own PR. At least one approval is required.
6. Promotion path: `dev` -> `test` (QA) -> `main` (production). Each step is a PR. The `test` -> `main` PR is reviewed and approved by the instructor.

The `PR checks` workflow blocks a PR whose title or branch name does not follow these rules.

`test` and `main` are protected branches (GPW-124):

- Changes arrive only through a pull request with at least one approval.
- These checks must pass: `validate-pr`, web unit tests, API tests, the web and API Docker images, the Android and Windows builds, Playwright and k6. The SonarCloud quality gate is reported but not required to merge; after the merge into `main` it must pass, or PROD is not deployed.
- Direct pushes, force pushes and deleting the branch are blocked.
- Repository admins can still merge without the approval in an emergency (for example a hotfix). Say why in the PR when you do.

## What happens after each merge

| Merge into | Pipeline (`.github/workflows/ci-cd.yml`) |
|---|---|
| `dev` | Checks only: build, unit tests, SonarCloud, E2E and load tests on the Docker image, Android APKs |
| `test` | The same checks, then the image is pushed to Docker Hub as `:qa` and `:sha-<commit>`, QA is deployed, and a pre-release `vX.Y.Z-qa.<run>` gets the QA APK and Windows app |
| `main` | The same for PROD with the `:prod` tag, if the SonarCloud quality gate passes and after a reviewer approves the `production` deployment; the release `vX.Y.Z` gets the PROD APK and Windows app |

After each deployment to QA or PROD, run the [release checklist](docs/release/checklist.md) and record the result in `docs/release/`.

## Hotfixes

When the release checklist fails in QA or PROD, fix it on the spot:

1. Branch from `dev`: `hotfix/GPW-<n>-<short-name>`, where `GPW-<n>` is the task that found the problem.
2. Fix it and add a test that fails without the fix.
3. Open the PR against `dev` with the title `fix(GPW-<n>): ...`, get the review, and merge.
4. Promote right away: PR `dev` -> `test` (and `test` -> `main` if the failure was in PROD).
5. Run the whole release checklist again and record it.

`dev` and `test` hold the same code between releases, so a hotfix that goes through `dev` reaches QA and PROD without branches drifting apart. To bring back the previous version while the fix is on its way, see [Roll back](infra/README.md#roll-back).

## Language

Everything in this repository is written in English. Interface text for Ecuadorian users may be in Spanish.
