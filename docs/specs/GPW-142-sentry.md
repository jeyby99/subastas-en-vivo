# GPW-142 — Add Sentry error monitoring to the web app and the API with an e-mail alert

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Joel Paredes |
| Reviewer | Jhon Avila |
| Approved by (Product Owner) and date | |
| Jira | GPW-142 (epic GPW-56, M6 Auditing and Monitoring) |
| Requirements | Course requirement 16 (monitoring and alerting); OWASP A09 Security Logging and Alerting Failures |

## Context

Today nobody is told when the app fails in QA or PROD: errors stay in the browser console or in the API container logs. Sentry (free plan) collects the errors of the web app and the API, groups them, and e-mails the team when a new one appears. The web app runs with a strict Content-Security-Policy (GPW-122, ADR-0004) whose `connect-src` allows only `'self'`, so the browser would block every report to Sentry unless the policy allows it.

## Domain model (DDD)

Not applicable: this is cross-cutting infrastructure. It touches no aggregate and adds no domain event.

## Acceptance criteria

1. **Given** a build of the web app with `VITE_SENTRY_DSN` set, **when** an unhandled error or rejected promise happens in the browser, **then** it appears in the Sentry project `live-auctions-web` within one minute, tagged with the environment (`qa` or `production`) and the release (the commit).
2. **Given** the API running with `SENTRY_DSN` set, **when** a request ends in an unhandled exception (HTTP 500) or the code logs at `ERROR`, **then** it appears in the Sentry project `live-auctions-api` within one minute, with the environment `qa` or `prod`.
3. **Given** no DSN (local development, CI, the tests, or an environment not set up yet), **when** the apps run, **then** Sentry is off: nothing is sent and nothing fails.
4. **Given** any event sent to Sentry, **when** it is inspected, **then** it carries no password, token, `Authorization` header, cookie, e-mail address, IP address or request body (`sendDefaultPii` off on both sides, plus a scrubbing hook on the web).
5. **Given** the web app in QA or PROD, **when** it sends a report to Sentry, **then** the browser does not block it: the policy allows `https://*.sentry.io` in `connect-src`, in the Nginx header and in the `<meta>` tag used by the Android and desktop apps. Every other directive stays as it is, and the Playwright check for policy violations keeps passing.
6. **Given** a new kind of error in either project, **when** Sentry receives it, **then** an alert rule e-mails the team.
7. **Given** the repository, **when** it is searched, **then** no DSN, auth token or other Sentry credential is committed: the DSNs come from GitHub Actions variables (web) and from `qa.env` / `prod.env` on the servers (API).
8. **Given** QA, **when** the check of the "How to check it" section is run, **then** one test error from the web and one from the API appear in Sentry with the right environment, and the alert e-mail arrives.

## Contract

| Interface | Change |
|---|---|
| Web build variables | New `VITE_SENTRY_DSN`. CI sets it from the GitHub Actions variables `VITE_SENTRY_DSN_QA` and `VITE_SENTRY_DSN_PROD` (Docker build argument, and the Android and desktop builds) |
| API environment | New `SENTRY_DSN` (empty = off) and `SENTRY_ENVIRONMENT` (`qa` in `infra/compose.qa.yml`, `prod` in `infra/compose.prod.yml`, `local` by default). `SENTRY_DSN` goes in `qa.env.example` and `prod.env.example` |
| API, temporary check | `APP_MONITORING_STARTUP_CHECK=true` makes the API send one `ERROR` event "Sentry check from live-auctions-api" when it starts. Default `false`; used once per environment to prove the set-up, with no new endpoint |
| Content-Security-Policy | `connect-src` gains `https://*.sentry.io` in `apps/web/nginx.conf` and in `appContentSecurityPolicy` (`apps/web/src/csp.ts`) |
| Sentry (outside the repo) | Organisation with the projects `live-auctions-web` (React) and `live-auctions-api` (Java, Spring Boot), and an alert rule "a new issue is created → e-mail the team". Created by Joel; the DSNs are loaded by Joel into GitHub and the servers |

## Plan

- **Web (`apps/web`):** add `@sentry/react`. A new `src/monitoring.ts` exports `initMonitoring()`, called first in `main.tsx`. It does nothing without `VITE_SENTRY_DSN`. Otherwise it calls `Sentry.init` with `dsn`, `environment` (the Vite mode: `qa` or `production`), `release` (the commit, from a build variable already used for the image tag, or `unknown`), `sendDefaultPii: false`, `tracesSampleRate: 0` and no session replay (free quota, and replay could record what the user types). A `beforeSend` hook drops `request.headers`, `request.cookies`, `request.data` and `user`, and replaces anything that looks like an e-mail address or a JWT in the message, the exception values and the breadcrumbs. React errors reach Sentry through the React 19 root options (`onUncaughtError`, `onCaughtError`) with `Sentry.reactErrorHandler()`.
- **Content-Security-Policy:** `https://*.sentry.io` added to `connect-src` in the Nginx header and in `appContentSecurityPolicy`, with a comment and a unit test in `csp.test.ts`. The OWASP notes (`docs/security/owasp.md`, A02 and A09) record why: reports go only to Sentry, and an attacker would first need to run a script, which `script-src 'self'` still prevents.
- **API (`apps/api`):** add `io.sentry:sentry-spring-boot-4` (the Sentry artifact for Spring Boot 4). In `application.properties`: `sentry.dsn=${SENTRY_DSN:}`, `sentry.environment=${SENTRY_ENVIRONMENT:local}`, `sentry.send-default-pii=false`, `sentry.max-request-body-size=none`, `sentry.logging.minimum-event-level=error`, `sentry.traces-sample-rate=0`. A small `MonitoringStartupCheck` bean, active only with `app.monitoring.startup-check=true`, sends the check event. Unit test for the bean and a Spring test that the context starts with no DSN.
- **CI and servers:** `ci-cd.yml` passes `VITE_SENTRY_DSN` from `vars.VITE_SENTRY_DSN_<env>` to the web Docker build and to the Android and desktop builds; the Dockerfile takes it as a build argument. `infra/compose.qa.yml` and `infra/compose.prod.yml` pass `SENTRY_DSN` and `SENTRY_ENVIRONMENT` to the API; the env examples document them.
- **Docs:** a *Monitoring (Sentry)* section in `docs/ci-cd/README.md`: projects, where each DSN goes, the alert rule, the privacy settings and the QA check.
- **Risks:**
  - *Free quota (5 000 errors a month):* no tracing, no replay; the alert is per new issue, not per event.
  - *An ad blocker drops the reports in some browsers:* accepted; the API side is not affected.
  - *A DSN is public by design (it only allows sending events):* it still lives in variables, not in the code, so each environment can change it.

## Tasks

- [ ] Sentry organisation, two projects and the alert rule (Joel, outside the repo)
- [ ] Web: `@sentry/react`, `initMonitoring` with the scrubbing hook, with unit tests
- [ ] CSP: `https://*.sentry.io` in Nginx and `csp.ts`, with a unit test; OWASP notes
- [ ] API: `sentry-spring-boot-4`, properties, startup check bean, with tests
- [ ] CI, Dockerfile, compose files and env examples
- [ ] *Monitoring (Sentry)* section in `docs/ci-cd/README.md`
- [ ] QA check (criterion 8); spec status *Done*

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3 | `initMonitoring` with and without a DSN: `Sentry.init` called with the expected options, or not called | Unit (Vitest) |
| 4 | `beforeSend` on an event with headers, cookies, user, an e-mail and a JWT in the message: all removed or replaced | Unit (Vitest) |
| 5 | `appContentSecurityPolicy` includes `https://*.sentry.io` in `connect-src` and nothing else changes; the existing Playwright CSP check passes | Unit and E2E |
| 2, 3 | Context starts with no DSN; the startup check sends one `ERROR` event only when enabled | Unit and Spring test |
| 7 | `git grep -n "sentry.io/" -- ':!docs'` finds no DSN; Gitleaks in CI passes | CI |
| 6, 8 | In the browser console of QA: `setTimeout(() => { throw new Error('GPW-142 web check') })`; API restarted once with `APP_MONITORING_STARTUP_CHECK=true`; both events in Sentry with environment `qa`, alert e-mail received | Manual |

## Out of scope

- Performance tracing, session replay and user feedback widgets.
- Source maps upload to Sentry (needs an auth token in CI; can follow later).
- Monitoring of uptime (Site24x7) and of the infrastructure (CloudWatch).
- Sentry for the Android and desktop shells themselves: they run the same web build, so the web SDK covers their pages.

## Open questions for the Product Owner

- Which e-mail addresses should the alert go to: the whole team, or only the Scrum Master and the owner?
