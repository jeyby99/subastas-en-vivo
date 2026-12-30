# ADR-0004: Keep the session token in localStorage, behind a Content-Security-Policy on every client

- **Jira:** GPW-126 (OWASP A07, found in the Sprint 2 code check GPW-112)
- **Status:** Proposed. Waiting for team review.
- **Date:** 2026-12-03

## Context

Sign-in returns a JWT (GPW-95) that the API reads from `Authorization: Bearer`. It lasts 2 hours and
there is no refresh token yet. The web app keeps it in `localStorage` (`apps/web/src/lib/session.tsx`), so
a reload keeps the user signed in (story GPW-61). If a script were injected into the page (XSS), it could
read the token and use it from anywhere until it expires.

The same build of `apps/web` runs in three clients, and they reach the API in different ways:

| Client | Page origin | API address | Transport today |
|---|---|---|---|
| Browser | QA/PROD load balancer | Same origin, `/api` through Nginx | `http://` until GPW-121 adds HTTPS |
| Android (Capacitor, GPW-116) | `https://localhost` | API Gateway, `*.execute-api.amazonaws.com` | HTTPS |
| Desktop (Electron, GPW-117) | `app://web` | API Gateway, `*.execute-api.amazonaws.com` | HTTPS |

## Options

| Criterion | A. `HttpOnly` cookie with CSRF protection | B. `localStorage` with a CSP on every client |
|---|---|---|
| A script injected into the page can read the token | No | Yes, if the CSP lets the script run |
| A script injected into the page can act as the user while it runs | Yes | Yes |
| Browser in QA today (`http://`) | A `Secure` cookie is not sent over `http://`; without `Secure` the cookie is exposed on the network | Works |
| Android and desktop apps | The API is another site, so the cookie is third-party: it needs `SameSite=None; Secure`, CORS with credentials, and the Android WebView blocks third-party cookies by default | Works, same code as the browser |
| CSRF | Must be added: the API has it off because it is stateless (`SecurityConfiguration`) | Not exposed: the browser never attaches the token by itself |
| Changes | API (cookie on login, sign-out endpoint, CSRF token, credentialed CORS) and every client | One `<meta>` tag in the build |

The main gain of option A is that a stolen token cannot be carried away. It does not stop an injected
script from bidding or publishing as the user while the page is open, so preventing XSS matters in both
options. With today's transport and clients, option A would break QA and the two apps, or need a second
sign-in mechanism for them.

## Decision

Option B. The token stays in `localStorage` on the three clients, and these controls limit the risk:

1. **The same Content-Security-Policy on every client.** Nginx sends it to the browser as a header
   (GPW-122). The build adds it as a `<meta>` tag (`apps/web/src/csp.ts`), because the Android and desktop
   apps load the files without Nginx and had no policy before this ADR. `script-src 'self'` with no
   `'unsafe-inline'` or `'unsafe-eval'` means an injected `<script>` or inline handler does not run.
   `connect-src` allows only the app's own origin and the API, so a script that did run could not send
   the token to another server with `fetch` or a WebSocket. GPW-142 adds `https://*.sentry.io` for the
   error reports (see the update below). A unit test keeps the tag equal to the Nginx
   header, and every E2E test fails on a CSP violation (`apps/web/e2e/fixtures.ts`).
2. **No raw HTML.** React escapes what it renders. The app does not use `dangerouslySetInnerHTML`, and
   a review should reject a change that adds it with user data.
3. **Short-lived token.** 2 hours (`JwtTokenIssuer.LIFETIME`). The app drops a stored token when the API
   rejects it.
4. **No third-party scripts.** The page loads only its own bundle, and its font too since GPW-233. Dependabot, `npm audit` and Trivy check the dependencies (GPW-123).
5. **Locked-down app shells.** Electron runs with `contextIsolation`, `sandbox` and no Node.js in the
   page, and blocks navigation to other origins. The Capacitor app allows no mixed content.

## When to change this decision

Move to an `HttpOnly` cookie for a refresh token, with a short-lived access token kept in memory, when
all of these are true:
- QA and PROD serve the web app over HTTPS (GPW-121);
- refresh tokens are added for "stay signed in" (story GPW-61);
- the apps reach the API on a domain the team controls, so the cookie is first-party for the web app.

A first sign of XSS, or a new need to render HTML from users, also reopens this ADR.

## Consequences

- Positive: one way to sign in for the browser, Android and desktop. The apps gain a CSP they did not
  have. No API change.
- Negative: a successful XSS could still read the token. The CSP is the main barrier, so relaxing it
  (`'unsafe-inline'`, a new script host, a wider `connect-src`) is a security change and needs review.
- `frame-ancestors` cannot be set in a `<meta>` tag. The browser gets it from the Nginx header; the apps
  are not framed by other sites.
- Photos from other hosts (Sprint 3) need a decision on `img-src` in both places
  (`docs/security/owasp.md`, Sprint 2 code check).

## Update 2026-12-09 (GPW-142)

`connect-src` now also allows `https://*.sentry.io`, in the Nginx header and in the `<meta>` tag, so the
web app can send its error reports to Sentry. It is a wider `connect-src`, reviewed in the GPW-142 pull
request. What it opens: a script that already runs in the page could post data to a Sentry project of
its own. It does not change the main barrier: `script-src 'self'` still stops injected scripts, and no
other host is allowed. Sending the reports through the API instead (Sentry's `tunnel` option) would
keep `connect-src` as it was; it was left for later because it needs a new endpoint.

## Update 2026-12-27 (GPW-155)

`script-src` is now `'self' 'wasm-unsafe-eval'`, in the Nginx header, in the `<meta>` tag and in the policy
of CloudFront, so the photo codecs can run. The browser needs this word to compile any WebAssembly module.
It does not turn text into code: `eval`, inline scripts and scripts of other sites stay blocked, so an
injected script still does not run. What it opens: a script that already runs in the page could also compile
a WebAssembly module. That gives it no new permission, because `connect-src` limits it in the same way. The
codecs are files of our own build, with exact versions in `package.json`. If CloudFront keeps the old policy,
the form still works: the canvas makes the photo smaller.

## Update 2026-12-27 (GPW-66)

The card form needs Stripe. The policy now lets `script-src` load Stripe.js from `https://js.stripe.com` and
`https://*.js.stripe.com`, `frame-src` show its frames and the ones of `https://hooks.stripe.com`, and
`connect-src` call `https://api.stripe.com`. Stripe.js runs in our page, so it could read the token: we trust
Stripe as we trust the npm packages of the build. The app loads it only on the card screen.
