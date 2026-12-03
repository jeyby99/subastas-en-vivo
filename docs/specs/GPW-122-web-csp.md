# GPW-122 — Add a Content-Security-Policy to the web app Nginx

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Julián Guevara |
| Reviewer | Jhon |
| Approved by (Product Owner) and date | |
| Jira | GPW-122, source GPW-112 |
| Requirements | OWASP Top 10 2025 A02 (Security Misconfiguration) and A05 (Injection), `docs/security/owasp.md` |

## Context

`docs/security/owasp.md` lists the Content-Security-Policy (CSP) as the missing control of A02
and as the second barrier against XSS in A05. It is also one of the mitigations for keeping the
session token in `localStorage` (A07, GPW-126). The web image already sends `nosniff`,
`X-Frame-Options` and `Referrer-Policy` from `apps/web/nginx.conf`. This task adds the CSP there.

## Domain model (DDD)

Not applicable: this task changes an HTTP header of the web server, not the auction domain.

## Acceptance criteria

1. **Given** any response of the web image, including `index.html`, static files and `/health`,
   **then** it carries a `Content-Security-Policy` header.
2. **Given** the policy, **then** scripts load only from the app's own origin, with no
   `'unsafe-inline'` or `'unsafe-eval'`. Plugins (`object-src`) are blocked, `<base>` and form
   targets are limited to the own origin, and no other site can frame the app.
3. **Given** the main flows (listing, search, auction room with an invalid bid, sign-in, account,
   and publishing with a photo), **then** the browser reports no CSP violation.
4. **Given** the E2E suite of CI, which runs against the web image, **then** it passes with the
   policy on and fails if a page reports a CSP violation.
5. `docs/security/owasp.md` shows the CSP as done under A02 and A05.

## Contract

| Interface | Change |
|---|---|
| Header `Content-Security-Policy` from `apps/web/nginx.conf` | New, on every response |

Policy:

| Directive | Value | Why |
|---|---|---|
| `default-src` | `'self'` | Anything not listed comes only from the app's origin |
| `script-src` | `'self'` | Vite emits external module scripts only |
| `style-src` | `'self' https://fonts.googleapis.com` | App CSS and the Google Fonts stylesheet. React sets `style` props through the DOM, which the CSP does not block |
| `font-src` | `'self' https://fonts.gstatic.com` | Plus Jakarta Sans files |
| `img-src` | `'self' data:` | Item photos in `/images`, and the downscaled `data:` photo when publishing |
| `connect-src` | `'self'` | In the browser, `/api` and `/ws` are on the app's own origin (Nginx or the load balancer forwards them). In CSP Level 3, `'self'` also covers `ws:`/`wss:` to the same host, as in every browser the project supports (GPW-70) |
| `manifest-src`, `worker-src` | `'self'` | Web manifest and the service worker of GPW-102 |
| `object-src` | `'none'` | No plugins |
| `base-uri`, `form-action` | `'self'` | Stops `<base>` and form hijacking |
| `frame-ancestors` | `'none'` | Same as `X-Frame-Options: DENY`, for browsers that only read the CSP |

The Android and desktop apps load the build from their own files, not through Nginx, so this
header does not apply to them.

## Plan

- `apps/web/nginx.conf`: one `add_header Content-Security-Policy "…" always;` next to the other headers.
- `apps/web/e2e`: record `securitypolicyviolation` events on every page and fail the test when one
  appears. Check that the header is present when the suite runs against the web image (`E2E_BASE_URL`).
- `docs/security/owasp.md`: move the CSP from "to add" to done.
- Risk: a resource that the policy forgets breaks silently in production. The E2E check covers the
  main flows; a violation found later is fixed by adding only that origin.

## Tasks

- [x] Add the policy to `nginx.conf`.
- [x] E2E check for CSP violations and for the header.
- [x] Manual check of the main flows with the header on, with no violations in the console.
- [x] Update `docs/security/owasp.md`.

Local check on 2026-12-03, without Docker: `apps/web/dist` served with the `add_header` lines of
`nginx.conf`. The E2E suite passed (12 tests, desktop and mobile). Sign-up validation, sign-in,
publishing with a photo and the account page showed no violations in Chromium and Firefox, and
the fonts loaded. With the Google Fonts origin removed from the policy, the E2E check failed as
expected. CI repeats the suite against the real web image.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2 | E2E reads the header from the web image in CI | E2E |
| 3 | Manual run of the main flows with the same header; the browser reports no violations | Manual |
| 4 | E2E suite in CI against the web image | E2E |
| 5 | Review of `docs/security/owasp.md` | Review |

## Out of scope

- `Strict-Transport-Security`, which waits for HTTPS on QA and PROD (GPW-121).
- Where the session token is kept (GPW-126).
- A report endpoint (`report-to`) for violations in production.

## Open questions for the Product Owner

- None.
