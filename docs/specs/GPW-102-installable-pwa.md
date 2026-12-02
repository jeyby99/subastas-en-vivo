# GPW-102 — Make the auction web app installable and responsive



Status — Draft, pending Product Owner approval

Owner — Julián Guevara

Reviewer — Joel

Related story — GPW-70

Requirements — NFR-001, NFR-035, NFR-036, OBJ-06



## Scope



* Reuse the existing web manifest and configure a service worker

  with vite-plugin-pwa.

* Load page code by route.
* Cache static assets only. Keep API responses, live prices,

  bids and session data out of the service worker cache.

* Preserve the mobile-first layouts in GPW-36, GPW-37 and GPW-38.



## Acceptance criteria and verification



1. Given Chrome on Android, when I install the app from an HTTPS

   site and launch it from the home screen, it opens in its own window.

2. Given Safari on iOS, the main flows work without installation.
3. Compare every screen with Figma at 390, 834 and 1440 px.

   Record screenshots and any differences.

4. Verify that the bid form works with a keyboard and screen reader,

   including field labels, focus and validation errors.

5. Verify route-level code splitting in the production build.
6. Check the main flows in the two latest stable desktop versions

   of Chrome, Edge, Firefox and Safari. Record any untested versions.



## Open questions for the Product Owner



* Confirm the proposed 360–1920 px range for checking the listing,

  auction room and payment card form for clipping or horizontal scrolling.

* If the payment card form is unavailable, agree on how to track

  its pending verification.



## Out of scope



* Android APK packaging and distribution (GPW-116).
* HTTP and STOMP integration (GPW-101).
* Offline bidding.
