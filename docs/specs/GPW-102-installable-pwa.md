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
- [ ] Verify installation from HTTPS on Android.
- [ ] Verify the main flows in Safari on iOS and the other listed browsers.
- [ ] Compare the auction room with its Figma reference and record differences.

## Test plan

| Criterion | Verification and result | Type |
|---|---|---|
| 1 | Installed from localhost in desktop Chrome; HTTPS installation on Android remains pending. | Manual |
| 2 | Not tested. | Manual |
| 3 | Owner supplied captures at 390×844, 834×1194 and 1440×1024; no visible overflow in the auction room. Pixel comparison with Figma is pending. | Manual |
| 4 | Owner confirmed Narrator announces the invalid bid error when the field receives focus. | Manual |
| 5 | `npm run build --workspace apps/web` passed and emitted route-level chunks. | Build |
| 6 | Edge, Firefox and Safari checks remain pending. | Manual |
