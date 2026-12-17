# GPW-197 — Show the app version on screen in the web, Android and Windows apps

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Ávila |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | Steven Morales (pull request #166), 2026-12-16. Reviewed by Joel Paredes, 2026-12-16 (Jhon is the Product Owner of Sprint 4 and the owner of this task, so he does not approve his own spec) |
| Jira | GPW-197; blocks GPW-140 (release v1.1.0); comes from GPW-173, criterion 2 |
| Requirements | Course requirement on versioned releases (GPW-114, GPW-140) |

## Context

The record of release 1.0.0 (GPW-173) could not show which version runs in PROD: the web app has no version on screen, so the proof was the digest of the image. On 2026-12-16 the Product Owner decided that the version has to be on screen in the next release, v1.1.0.

The pipeline already works out the version of each run (`version` job, GPW-114) and uses it in the names of the APK, the Windows app, the images and the GitHub release. It does not reach the screens.

## Domain model (DDD)

Not a domain change. It touches the layout of the web app and its build. No aggregate, invariant or domain event is involved.

## Acceptance criteria

1. **Given** QA or PROD, **when** someone opens any page of the web app without signing in, **then** the footer shows `Versión` and the version of that release (for example `1.1.0` in PROD and `1.1.0-qa.300` in QA).
2. **Given** the Android app and the Windows app of a release, **when** they open, **then** they show the same version as their GitHub release.
3. **Given** a build without a version (local development and the tests), **then** the footer says `Versión de desarrollo` and shows no number.
4. **Given** a value that is not a version, **when** the app is built with it, **then** the footer says `Versión de desarrollo`, not that value.
5. **Given** a phone, a tablet and a desktop, in light and dark mode, **then** the footer can be read, meets the WCAG 2.2 AA contrast and is not covered by the bottom navigation bar.

## Contract

| Interface | Change |
|---|---|
| Web app, every page | New footer under the content with the version |
| `VITE_APP_VERSION` (build variable of `apps/web`) | New. Empty by default. Public: it is the number of the GitHub release |
| `apps/web/Dockerfile` | New build argument `VITE_APP_VERSION` |
| `ci-cd.yml` | Passes `needs.version.outputs.full` to the four builds of the web app: the Docker image, the S3 version, Android and Windows |
| `deploy-web-s3.yml` | New input `app-version` |
| API, `openapi.yaml`, database | No change |

## Plan

1. `apps/web/src/lib/version.ts`: one function that returns the text for a value. It accepts `X.Y.Z` with an optional `-qa.N` or `-dev.N`; anything else is a development build.
2. `apps/web/src/components/Layout.tsx`: a `<footer>` after `<main>`, with the existing colour tokens, so dark mode works without new colours.
3. Pipeline: the `docker-image` and `deploy-qa-s3` jobs also depend on `version`, which takes a few seconds and already runs in every event.
4. `.env.example` and `docs/ci-cd/README.md`: the new variable.

**Risk.** The argument changes in every run, so the last build step of the web image is not taken from the cache. `VITE_RELEASE`, the commit, already has the same effect, so the time of the pipeline should not change.

**Rollback.** Revert the pull request. Without the variable, the app shows `Versión de desarrollo` and works as before.

## Tasks

- [x] Spec approved by Steven, reviewed by Joel
- [x] `version.ts`, footer and unit tests
- [x] Dockerfile and workflows
- [x] `.env.example` and `docs/ci-cd/README.md`
- [ ] Check in QA on web, Android and Windows

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Footer with a version in a page without a session; in QA, compare it with the pre-release of the run | Unit, manual in QA |
| 2 | Install the APK and open the `.exe` of the QA pre-release; compare the version with its name | Manual in QA |
| 3 | Footer without the variable | Unit |
| 4 | Text, HTML and an incomplete number as the value | Unit |
| 5 | `e2e/a11y.spec.ts` in light and dark mode; 390, 834 and 1440 px | E2E, manual |

## Out of scope

- The version of the API and of the CMS.
- A notice when a new version is available.
- The text of the "Prototipo Sprint 1" banner.
