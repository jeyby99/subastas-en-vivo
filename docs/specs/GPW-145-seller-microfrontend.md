# GPW-145 — The seller area as a microfrontend

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila (UX/UI + Frontend) |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-30 |
| Jira | GPW-145 (US-36) |
| Requirements | Course requirement 4 (microfrontends) |

## Context

The course asks for microfrontends. Today `apps/web` is one application. This task takes the seller area out to its own build, which the web app loads while it runs, so that it can be delivered without building the rest again. The web app is also what the Android and desktop apps carry inside, so the change must work there too.

## What we tried first

On 2026-12-30, two small apps with our versions of Vite (8.4.4) and React (19.3.1) and `@module-federation/vite` 1.26.3, built and opened under a policy with `script-src 'self'`:

| Check | Result |
|---|---|
| The shell loads a component of the other app and it answers to a click | Works. Both use one copy of React |
| `eval` or `new Function` in the built files | None, so the policy does not change |
| The other app does not answer | The shell stays on screen and shows its message |

Not tried yet: the Android and desktop apps, and the shared session.

## Domain model (DDD)

- **Bounded context:** Catalog, on the side of the seller.
- **Invariants:** no rule changes. The API still decides who can publish.
- **New terms:** *shell*, the app that the person opens. *Remote*, the part that the shell loads while it runs.

## Acceptance criteria

1. **Given** a seller in the web app, **when** they open `/vender`, **then** the shell loads the seller area from its own files, and publishing works as today.
2. **Given** a person who is signed in, **when** they open the seller area, **then** they are still signed in, and the new auction appears in the catalogue without a reload.
3. **Given** that the seller area cannot be loaded, **then** the rest of the app works, and `/vender` shows a message and a button to try again.
4. **Given** a change only in the seller area, **when** it is merged, **then** its own job builds and delivers it, and the files of the shell do not change.
5. **Given** the Android and desktop apps, **then** the seller area works with the version that the app carries inside.
6. **Given** a new version of the seller area, **when** a person who already used the app opens it, **then** they get the new version.

## Contract

| Interface | Change |
|---|---|
| `/remotes/seller/remoteEntry.js` | New file, on the same origin as the web app |
| Remote `seller` | Exposes `./SellerRoutes`: publish (`/vender`), published (`/vender/publicada/:id`) and "My auctions" |
| Shared, one copy | `react`, `react-dom`, `react-router`, `@tanstack/react-query`, `zustand`, and the session of the shell |

The API does not change.

## Plan

- **`apps/seller`:** the pages of `Sell.tsx`, the photo code with its WebAssembly files, and the list "My auctions", which today is in the account page.
- **What both need** (API client, session, design tokens, shared components) moves to `packages/web-core`. Without this step the remote would import the files of the shell, and the two builds would not be independent.
- **Delivery to QA and PROD:** the course domains serve the web from the Nginx container on Beanstalk, so a job cannot copy files there. Nginx sends `/remotes/` to a bucket of the environment, on the same origin, so the policy does not change. A job that runs when `apps/seller` changes copies its files to that bucket. PROD needs its own bucket. At the CloudFront address of QA, which reads S3, the job of the web must not delete that folder.
- **A missing file answers `404`:** Nginx answers an unknown path with `index.html` and a `200`. In `/remotes/` it must answer `404`, as `/assets/` does with `try_files $uri =404`. It applies to both versions.
- **Android and desktop:** the build of each app copies the remote inside its web files. The address is the same, so the code does not change.
- **ADR-0008** records the decision and its cost.

**Risks**

| Risk | What reduces it |
|---|---|
| Our service worker keeps every script for ever, and `remoteEntry.js` always has the same name, so the seller area would stay in its first version | The service worker does not keep `remoteEntry.js`, and the server sends it with `no-cache`. Criterion 6 checks it |
| A missing file of the remote is stored as HTML for ever, because the service worker keeps every script that answers `200` | `/remotes/` answers `404` for a file that does not exist |
| Two versions that do not agree | The shell and the remote are tested together before each delivery to QA |
| Moving shared files touches many pages while other pull requests are open (#334, #336) | Start after they are merged |
| The first load is slower | The remote is loaded only in the seller area. Measure with PageSpeed before and after |

### If the course needs it in the beta

A first version with criteria 1 to 3 only. The image of the web includes the remote: `apps/seller` has its own build, and the shell still loads it while it runs. It needs no bucket, and in Nginx only the `404` of `/remotes/`, but the two are delivered together, so criterion 4 waits for the full version.

## Tasks

- [ ] ADR-0008
- [ ] `packages/web-core`, without changes on screen
- [ ] `apps/seller` and its routes in the shell, with the message of criterion 3
- [ ] Service worker and cache headers
- [ ] A bucket for each environment, `/remotes/` in Nginx, and the build and delivery jobs
- [ ] Android and desktop
- [ ] Tests and measurements

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2 | The browser tests of publishing that exist, against the two builds | E2E |
| 3 | Block `/remotes/**` and open `/vender` and `/subastas` | E2E |
| 3 | Ask Nginx for a file that does not exist in `/remotes/`: it answers `404` | Integration |
| 4 | Change a text of the seller area, and compare the files of the shell | CI, manual |
| 5 | Open `/vender` in the APK and in the Windows app | Manual |
| 6 | Open the app, change the remote, and open it again | E2E |

## Out of scope

- Other remotes, or another repository.
- A different framework in the remote.

## Decisions of the Product Owner

Julián Guevara, 2026-12-30, in the review of [#346](https://github.com/jeyby99/subastas-en-vivo/pull/346):

1. **It is built after the release of 1.2.0.** If the course asks for it in the beta, we build only the first version, with criteria 1 to 3.
2. **"My auctions" goes to the seller area,** and the account has a link.

Joel Paredes approved the delivery part on the same day.
