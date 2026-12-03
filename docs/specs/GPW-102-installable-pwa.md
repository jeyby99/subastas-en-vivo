# GPW-102 — Make the auction web app installable and responsive

Status — Approved

Owner — Julián Guevara

Reviewer — Joel

Approved by (Product Owner) and date — Joel, 2026-12-02

Related story — GPW-70

Requirements — NFR-001, NFR-035, NFR-036, OBJ-06

## Context

Make the auction web app installable and preserve the main flows across the
mobile, tablet and desktop layouts. The web client continues to use the
existing API contract; this task does not add backend behavior.

## Scope

* Reuse the web manifest and register a service worker that caches
  same-origin static assets only.
* Load page code by route.
* Keep API responses, live prices, bids and session data out of the service
  worker cache.
* Preserve the mobile-first layouts in GPW-36, GPW-37 and GPW-38.
* Associate bid validation errors with the amount field for keyboard and
  screen-reader users.

## Domain model

* **Bounded context:** Bidding.
* **Aggregate:** Auction; this work changes its presentation only, not
  auction rules, API contracts or domain events.
* **Cache boundary:** API responses, live prices, bids and session data stay
  network-only.

## Acceptance criteria

1. Given Chrome on Android, when I install the app from an HTTPS site and
   launch it from the home screen, it opens in its own window.
2. Given Safari on iOS, the main flows work without installation.
3. Compare the auction room with Figma at 390, 834 and 1440 px; record
   screenshots and any differences.
4. Verify that the bid form works with a keyboard and screen reader,
   including field labels, focus and validation errors.
5. Verify route-level code splitting in the production build.
6. Check the main flows in the two latest stable desktop versions of Chrome,
   Edge, Firefox and Safari. Record any untested versions.

## Decisions

* Use 390, 834 and 1440 px as the required visual checkpoints. The supplied
  captures cover the mobile, tablet and desktop layouts. They show no visible
  clipping or horizontal overflow in the auction room. A pixel-by-pixel
  comparison with a Figma reference is not recorded.
* The card form is currently a provider placeholder. Track its visual and
  functional verification until provider-hosted payment fields are present;
  it is not a blocker for this PWA change.
* Keep Android APK packaging and distribution in GPW-116, HTTP/STOMP
  integration in GPW-101, and offline bidding out of scope.
* The differences from Figma recorded under criterion 3 are accepted as
  design deviations. They are not fixed in this task.
* Desktop Safari and the previous stable version of each desktop browser are
  not tested in this task. They are recorded as untested under criterion 6.
* Safari on iOS zooms in when the bid amount field is focused, because inputs
  use a 15 px font size. This is recorded under criterion 2 as an observation
  and left for another task.

## Plan

* Update the manifest with installable PNG icons and register the static
  asset service worker in production.
* Split page code by route and expose bid validation errors to assistive
  technology.
* Verify the build, unit tests, requested viewport captures and keyboard
  validation. Record platform checks that cannot be run in this environment.

## Tasks

- [x] Configure the PWA manifest, icons and production service worker.
- [x] Load page code by route in the production build.
- [x] Associate bid validation errors with the amount field.
- [x] Review the supplied captures at 390, 834 and 1440 px.
- [x] Verify bid validation with keyboard and Narrator.
- [x] Verify installation from HTTPS on Android.
- [x] Verify the main flows in Safari on iOS and the other listed browsers.
- [x] Compare the auction room with its Figma reference and record differences.

## Test plan

| Criterion | Verification and result | Type |
|---|---|---|
| 1 | Installed from localhost in desktop Chrome. The QA server at `http://32.199.131.132:8091` cannot be used: it is plain HTTP and serves an earlier build without this branch's icons or service worker. On 2026-12-02 the production build served by `vite preview` exposed the manifest (`display: standalone`, 192 and 512 px icons) and an active service worker in Chrome, Edge and Firefox. On 2026-12-03 this branch's build was served over HTTPS through a temporary Cloudflare quick tunnel (`https://colors-cargo-forum-age.trycloudflare.com`). On a Samsung Galaxy A20s with Android 11 and Chrome 158.0.8127.94, Chrome offered "Instalar y crear acceso directo". The installed "Subastas" icon appeared on the home screen without the Chrome badge, and the app opened from it in its own window, without an address bar. Inside the app, an amount below the minimum showed "La puja mínima es $245.", and the app kept loading after a reload. Passed. | Manual |
| 2 | On 2026-12-03, on an iPhone 13 with iOS 27.2.1, Safari opened the same HTTPS URL without installing the app. The auction list, sign-in validation with empty fields, the auction room and a bid below the minimum ("La puja mínima es $105.") worked. The numeric keypad opened for the amount, and the room kept loading after a reload. Passed, with one observation: tapping the amount field makes Safari zoom in, so the page is cropped on the right until the user zooms out. Cause: inputs inherit a 15 px font size, and Safari on iOS zooms into any focused field below 16 px. It is deferred to another task (see Decisions). | Manual |
| 3 | On 2026-12-03 the signed-in auction room in Chrome 158 was compared with the Figma frames "Buyer · Mobile/Tablet/Desktop · 2 Auction room" at 390, 834 and 1440 px, using frame screenshots and layer geometry. Screenshots: `GPW-102/figma-<width>.png` and `GPW-102/app-<width>.png`. Colors (Navy 900, Gold 500, Slate 50), font (Plus Jakarta Sans), section order, the bid panel's content and the stats row match. Differences, with Figma values first and app values second: (a) desktop and tablet nav bar is 72 px vs 64 px, and its search field is about 593 px vs 186 px wide on desktop and about 385 px vs 178 px on tablet; (b) the tablet header adds "Subastas" and "Cómo funciona" links that the Figma tablet frame does not have; (c) the tablet columns are 402 + 360 px vs 457 + 305 px, so the bid panel is 55 px narrower; (d) on desktop the photo is 800×420 vs 779×487 and the bid panel is 360 vs 389 px wide; (e) the title is about 28/36 px vs 26/31 px, and the back-link and seller icons are smaller in the app; (f) bid history rows are spaced about 38 px vs 29 px; (g) the amount field shows "$105" vs "105", and after an invalid amount the button reads "Pujar $1"; (h) at 390×844 the fixed bottom tab bar (64 vs 59 px) hides the lower part of the amount field and the bid button until the user scrolls; (i) expected content differences: the Sprint 1 prototype banner, "Controles de demostración", a product photo instead of the placeholder, Spanish copy and mock bid counts. | Manual |
| 4 | Owner confirmed Narrator announces the invalid bid error when the field receives focus. On 2026-12-02, in Chrome, Edge and Firefox at all three sizes, Tab reached the amount field, Enter validated it, and an amount below the minimum showed "La puja mínima es $105." with `aria-invalid="true"` and `aria-describedby="bid-amount-error"`. | Manual |
| 5 | `npm run build --workspace apps/web` passed and emitted route-level chunks. | Build |
| 6 | On 2026-12-02, on Windows 11 Pro (build 26300), checked against the local production build: Chrome 158.0.8127.89, Edge 158.0.4370.45 and Firefox 159.0 (Playwright build; the installed Firefox 156.0 could not be automated). Covered at 390, 834 and 1440 px: the auction list, search, auction detail with reload, sign-in validation, demo buyer sign-in and a bid below the minimum (no valid bid was sent). All passed with no horizontal overflow and no console errors. Untested, by decision (see Decisions): the previous stable version of each browser, the installed stable Firefox 156.0 and desktop Safari. | Manual |
