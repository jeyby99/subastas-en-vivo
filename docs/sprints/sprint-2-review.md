# Sprint 2 review: story acceptance and Thursday demo

Sprint *Sprint 2 - Core API and live bidding*, 2026-11-27 to 2026-12-03. Prepared for GPW-108.

Sources, checked on 2026-12-02:
- the code on the `test` branch, the version deployed to QA;
- branch protection and environments in GitHub;
- the CI/CD run of 2026-12-02 on `test`;
- Jira GPW statuses.

## Summary

The sprint goal is: "A signed-in buyer bids on a real auction served by Spring Boot, and every open screen shows the new price live."
That backend does not exist yet:
- `apps/api` holds only a `README.md`;
- the backend tasks GPW-95 to GPW-101 are still *Por hacer*.

The web app in QA runs on the in-browser mock API, because `apps/web/src/api/index.ts` always selects `mock`. The mock keeps its data in `localStorage` and sends price events through a `BroadcastChannel`.

**Result: no Sprint 2 story can be accepted as done.** Several stories look complete in the prototype, but they do not meet every criterion without the backend.

## Story acceptance

Legend: **Met**; **Partial** (met only with the mock API, or only some criteria); **Not met**.

| Story | Result | Criteria met | Criteria not met |
|---|---|---|---|
| GPW-59 US-01 Delivery pipeline | Partial (2 of 5) | AC1: build, tests and SonarCloud report on the PR. AC5: the `production` environment needs a reviewer. | AC2: `dev`, `test` and `main` have no branch protection or ruleset, so a PR can merge without approval. AC3: QA is deployed from `test`, not `dev`, and there is no Docker Compose definition. AC4: the SonarCloud quality gate is only a warning and does not stop PROD. The Maven job passes with no code to build. |
| GPW-60 US-02 Create an account | Partial | AC1 to AC3 with the mock (`EMAIL_TAKEN`, field validation). | AC4: there is no BCrypt hash, because there is no backend. |
| GPW-61 US-03 Sign in and stay signed in | Not met | AC2: the message does not say whether the email or the password was wrong. | AC1, AC3 to AC5: there is no JWT, refresh token or expiry. |
| GPW-62 US-04 Protected requests | Partial | AC3: `/vender` sends visitors to sign in. The mock answers `UNAUTHORIZED`. | AC1, AC2, AC5: there is no API that validates tokens. |
| GPW-63 US-05 Browse open auctions | Partial | AC1, AC3, AC4 with the mock. | AC2 not verified. AC5 (3 s on 4G) not measured. |
| GPW-64 US-06 Auction details | Partial | AC3, and AC1 except for images. | AC1: only one image is shown. AC2: an unknown auction shows a link back, but does not return to the listing. |
| GPW-65 US-07 Publish an item | Partial | AC1, AC3, AC4 (validation, fixed categories) with the mock. | AC2: the form accepts one photo, not up to five with the sixth rejected. |
| GPW-70 US-12 Responsive app and PWA | Partial | Playwright runs on desktop and mobile viewports. `manifest.webmanifest` exists. | AC3: there is no service worker and QA is served over `http://`, so the app cannot be installed on Android. AC2: the browser matrix is not tested. |
| GPW-71 US-13 Live auction room | Not met | AC1 and AC4 with the mock. | AC3: the room shows a countdown and a bid history, which decision PO-06 excludes. AC2: there is no WebSocket connection. |
| GPW-72 US-14 Place a bid | Partial | AC1 to AC3 with the mock ($5 minimum increment, "sending" state). | AC4: there is no server transaction. AC5: the 1 s target is not measured. |
| GPW-73 US-15 Reject ineligible bids | Partial | AC1, AC2 with the mock (`AUCTION_CLOSED`, `SELLER_CANNOT_BID`). | AC3: a verified card is not required. AC4 needs the server. |
| GPW-74 US-16 Concurrent bids | Not met | None. | Needs the backend lock from ADR-0002 and the 1,000-bid test. |
| GPW-75 US-17 Live price on every screen | Not met | The price updates across tabs of the same browser. | AC1 to AC4: there is no WebSocket/STOMP or Redis, so updates do not reach other devices. |

## What is delivered in Sprint 2

| Jira | Work | Evidence |
|---|---|---|
| GPW-94 | OpenAPI contract for the eight endpoints | `docs/api/openapi.yaml`, PR #30 |
| GPW-107 | Next bidder after a voluntary withdrawal (SRS PO-15) | `docs/diagrams/gpw-32-bid-uml*.md`, PR #31, Confluence |
| GPW-103, GPW-110, GPW-114 (partial) | CI/CD: PR checks, Playwright, k6, SonarCloud, Docker Hub image, QA deployment with health check and rollback | `.github/workflows`, `docs/ci-cd/README.md` |
| GPW-113 (partial) | QA web server on EC2 | Deploy QA job, 2026-12-02 |
| GPW-117 | Desktop app that packages the web app | `apps/desktop` |

## Thursday demo script (about 13 minutes)

1. **Contract and design** (2 min): `docs/api/openapi.yaml`, the bid sequence diagram, and rule PO-15.
2. **Pipeline** (3 min):
   - a pull request with its checks;
   - the merge to `test`;
   - the image on Docker Hub;
   - the QA deployment with `/health`;
   - PR #28, where PROD waits for approval.
3. **Web app in QA** (5 min):
   1. Browse and search the listing without signing in.
   2. Create an account; repeat an email to show `EMAIL_TAKEN`.
   3. Sign in as a seller and publish an item, including a validation error.
   4. Open **two windows of the same browser**, sign in as a buyer and bid; the price changes in the other window.
   5. Show a bid below the minimum (`BID_TOO_LOW`) and a bid from the seller (`SELLER_CANNOT_BID`).
4. **Desktop app** (1 min): the same web app in its own window. It keeps its own mock data and does not sync with the browser.
5. **What is missing** (2 min): the rest of this review.

Two items of the GPW-108 definition of done cannot be shown on Thursday:
- bidding from two devices;
- the auction model through API Gateway on web, Android and desktop.

The release checklist of GPW-118 is signed only for the sections verified in QA.

## Moved to Sprint 3 (proposal for the Product Owner)

- The backend: GPW-95 to GPW-101, then JWT, STOMP, Redis and the concurrency lock.
- All 13 stories above, keeping their acceptance criteria.
- Android app (GPW-116), ALB and API Gateway (GPW-113), Docker Compose files (GPW-110, GPW-115).

## Findings to track

- The auction room shows a countdown and a bid history against PO-06. Remove them, or change PO-06.
- Protect `dev`, `test` and `main` with required approval and required checks (US-01 AC2).
- Decide whether the SonarCloud quality gate blocks PROD (US-01 AC4). New-code coverage on `dev` is 14%.
- Add a service worker and HTTPS in QA so the PWA can be installed.
