# GPW-218 — Show a QA banner in the web, Android and Windows apps

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Ávila |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 (#237) |
| Jira | GPW-218; related to GPW-197 (version on screen) |
| Requirements | None in the SRS: avoids mistakes when QA and PROD are tested or shown |

## Context

QA and PROD look the same. The only visible difference is the version in the footer (`1.2.0-qa.509` in QA, `1.1.0` in PROD), which is easy to miss. A tester, or the instructor, can take one environment for the other.

## Domain model (DDD)

Not a domain change. It touches the layout of the web app, which Android and Windows reuse.

## Acceptance criteria

1. **Given** a QA build, **when** someone opens any screen, signed in or not, **then** a strip at the top says `QA · Entorno de pruebas` and the tab title starts with `[QA]`. The strip is not fixed: it is visible when a screen opens and leaves with the scroll, and the title is always there. GPW-218 asked for a fixed strip; the Product Owner accepted this difference on 2026-12-24.
2. **Given** a PROD build, a local build, or a value that is not a version, **then** there is no strip and the title does not change.
3. **Given** light or dark mode at 360, 768 and 1280 px, **then** the contrast of the text is at least 4.5:1 and the strip covers neither the header nor a button.
4. **Given** the Android and Windows apps built for QA, **then** they show the same strip.

## Contract

| Interface | Change |
|---|---|
| Web, Android and Windows screens | New strip and title prefix, only in QA |
| Build variables, API | None: it reads `VITE_APP_VERSION`, which the pipeline already sets in the three builds |

## Plan

- `lib/version.ts`: `isQa(version)` answers true only when the version matches the current release pattern with the `-qa.` part.
- `components/Layout.tsx`: the strip goes above the header, in the normal flow of the page, like the notice of the demo mode. It is not fixed, so it cannot cover anything.
- `main.tsx`: adds `[QA] ` to `document.title` once. No page changes the title today.
- `styles/tokens.css`: one background and one text colour for the strip, added to the contrast test of the tokens.
- When a new route opens, the page starts at the top. Android has no tab title, so there the strip is the only signal.
- Screen readers announce the strip once, not in each change of route.
- When the strip exists, it reserves the top safe area and the header does not add it again. The strip covers the space of the header instead of removing it, because the header needs it once the strip has left with the scroll. Whoever arrives second, this task or GPW-232, checks both together.
- **Risk:** on Android the strip may sit under the status bar. It is checked on the phone, together with the safe areas of GPW-232.

## Tasks

- [x] `isQa` and its tests
- [x] Strip, title and colours
- [x] Playwright check in QA and PROD builds; screenshots in light and dark mode
- [ ] Check of the QA APK and the QA Windows app

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2 | `1.2.0-qa.509`, `1.1.0`, `1.2.0-dev.3`, no value and an invalid value | Unit |
| 3 | Contrast of the tokens; screenshots and axe at the three widths | Unit and E2E |
| 4 | Screenshots of the QA APK and the QA Windows app, and one of a PROD build without the strip | Manual |

## Out of scope

- A different theme or icon for QA: QA has to test the real design.

## Open questions for the Product Owner

- None.
