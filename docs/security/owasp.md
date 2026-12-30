# OWASP Top 10 for Live Auctions

Jira: GPW-112. Owner: Joel. Reviewer: Jhon.

This document maps each risk of the [OWASP Top 10:2025](https://owasp.org/Top10/) to Live Auctions. For each risk it gives the threat in our system, the control we chose and why, where the control lives, and whether it is done. The 2021 category is shown too, because some course material still uses it.

**State on 2026-12-03.** The Spring Boot code of GPW-95 to GPW-98 is merged into `dev` (pull requests #62, #65, #66 and #67), and the API controls were checked against it (see the [Sprint 2 code check](#sprint-2-code-check)). The web app still runs against the in-browser mock until GPW-99 to GPW-101 connect it to the API; the mock is not secure and must not be deployed as the product (see [architecture](../architecture/README.md#what-the-sprint-1-prototype-simulates)).

Status values:
- **Done**: present in the repository today.
- **Partial**: part of the control is in place.
- **Planned**: designed in the contract or the ADRs, not yet in the code.

## Summary

| 2025 | 2021 | Risk | Status |
|---|---|---|---|
| A01 | A01 | Broken Access Control | Done (code checked on 2026-12-03) |
| A02 | A05 | Security Misconfiguration | Partial (API CORS and web CSP done; HSTS on CloudFront and, with GPW-121, on the course domains) |
| A03 | A06 | Software Supply Chain Failures | Partial (CI scans done; Dependabot alerts off in settings) |
| A04 | A02 | Cryptographic Failures | Partial (BCrypt and JWT done; HTTPS up to Cloudflare or CloudFront, plain HTTP from there to the server) |
| A05 | A03 | Injection | Done (code checked on 2026-12-03) |
| A06 | A04 | Insecure Design | Partial (row lock and idempotency done; no bid rate limit) |
| A07 | A07 | Authentication Failures | Partial (login limit per email and per client IP, tested; one count for all the instances with Valkey, GPW-150) |
| A08 | A08 | Software or Data Integrity Failures | Partial |
| A09 | A09 | Security Logging and Alerting Failures | Partial (no secrets in logs, tested by GPW-120; Sentry alerts by GPW-142; security events in the log by GPW-127) |
| A10 | — | Mishandling of Exceptional Conditions | Partial |

SSRF, category A10 in 2021, is now part of A01. Live Auctions makes no server-side requests to URLs that users supply, so it has no SSRF surface today. Photo upload (Sprint 3) must not accept a URL to fetch; it must accept only a file.

## A01 Broken Access Control

**Risk in Live Auctions.**
- A buyer could publish, edit or cancel an auction that is not theirs.
- A seller could bid on their own auction to push the price up (shill bidding).
- Anyone could call the bid endpoint without signing in.
- A client could read or change another user's data by changing an ID in the URL.

**Control.**
- Deny by default. The Spring Security filter chain requires a valid JWT on every endpoint, except those marked `security: []` in [`openapi.yaml`](../api/openapi.yaml): register, login, list auctions, auction detail and bid history.
- Role checks: `SELLER` to publish, `BUYER` to bid. A missing role returns `403 FORBIDDEN`.
- Staff routes (`/api/admin/**`) have their own chain and accept only Keycloak tokens with `ADMIN` (GPW-146). Without `APP_STAFF_ISSUER` they answer `404`.
- Ownership checks inside the domain:
  - The `Auction` aggregate rejects a bid from its own seller with `403 SELLER_CANNOT_BID`.
  - Editing or cancelling an auction checks that the caller is its seller.
- The user ID always comes from the JWT, never from the request body.

**Why this control.** Spring Security's role checks block the wrong kind of user. They cannot know who owns a given auction, so the ownership and seller rules live in the aggregate ([invariants](../specs/README.md#invariants-of-the-auction-aggregate)), where every path that changes an auction has to pass. Taking the user ID from the token removes the "change the ID in the request" attack completely, so we do not need an extra check for each field.

**Where.**
- Contract: done, in `docs/api/openapi.yaml` (security schemes and the 401/403 responses).
- Code, done: `shared/security/SecurityConfiguration` (deny by default, `SELLER` to publish, `BUYER` to bid), `AuctionController` and `BidController` (the user ID comes from the JWT subject), and `SellerCannotBidException` in the bidding rules (GPW-95 to GPW-97). `AuctionControllerTest` and `BidControllerTest` cover `401` and `403`.
- Editing or cancelling an auction has no endpoint yet, so its ownership check is still to write.
- The web app already redirects `/vender` to sign-in, but that is only a convenience: the API enforces the check.

**Status.** Done for publishing and bidding. Every new account gets both `BUYER` and `SELLER`, so today the roles separate endpoints, not people.

## A02 Security Misconfiguration

**Risk in Live Auctions.**
- Missing security headers, which allow clickjacking or MIME sniffing.
- A server version banner that helps attackers.
- CORS open to `*`, so that any website can call the API with a user's token.
- A container running as root.
- Spring Boot Actuator or Strapi admin endpoints exposed to the internet.
- Debug settings in PROD.

**Control.**
- Nginx in the web image:
  - Sends `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY` and `Referrer-Policy: strict-origin-when-cross-origin`.
  - Has `server_tokens off`.
  - Runs as a non-root user on port 8080 (`ghcr.io/nginx/nginx-unprivileged`).
  - Sends a `Content-Security-Policy` (GPW-122). Scripts load only from the app's own origin and from Stripe (next
    point), with no inline or `eval` code. `/api` and `/ws` are on that same origin. The font is part of
    the build (GPW-233); only `data:` images are added. Plugins are blocked and no other site can frame the app.
    Every E2E test fails if a page reports a violation (`apps/web/e2e/fixtures.ts`).
  - `script-src` also has `'wasm-unsafe-eval'`, for the photo codecs (GPW-155, ADR-0004 update). It allows
    WebAssembly only: `eval` and inline scripts stay blocked. CloudFront sends the same policy, and
    `csp.test.ts` compares the three copies.
  - Stripe is the only other site that can run scripts, open a frame and receive calls (GPW-66, ADR-0004 update).
    Its script is downloaded only on the card screen. The card is typed in its frame, so our code never sees it.
  - The build adds the same policy as a `<meta>` tag (`apps/web/src/csp.ts`, ADR-0004), because the
    Android and desktop apps load the files without Nginx. Its `connect-src` also allows the API Gateway
    address of the apps. A unit test keeps it equal to the Nginx header.
  - Both policies allow `https://*.sentry.io` in `connect-src` for the error reports (GPW-142, ADR-0004 update).
  - Redirects HTTP to HTTPS and sends `Strict-Transport-Security` on the course domains (GPW-121).
    CloudFront does the same on its own address (GPW-138).
- API:
  - CORS allows only the web, mobile and desktop origins of each environment, read from configuration.
  - Only `/actuator/health` is exposed.
  - Spring profiles `qa` and `prod` turn off stack traces in error responses.
- The desktop app opens external `https://` links in the system browser (`shell.openExternal`) and loads no remote code, except Stripe.js on the card screen (GPW-66).

**Why this control.** The headers cost one line each in Nginx and protect every page at once, which is cheaper than handling each risk in React. A CORS allow-list that comes from configuration lets QA and PROD differ without code changes. A wildcard would let any website use a stolen token from a user's browser. Running as non-root limits what an attacker gains from an exploit in Nginx.

**Where.**
- `apps/web/nginx.conf` (headers and CSP) and `apps/web/Dockerfile`: done.
- `apps/desktop/main.cjs`: done.
- API CORS: done in `shared/web/CorsConfiguration` (`app.cors.allowed-origins`, set per environment with `APP_CORS_ALLOWED_ORIGINS`; no credentials; `GET`, `POST` and `OPTIONS` only). The STOMP endpoint `/ws` uses the same origins and refuses client `SEND` frames (`shared/realtime/WebSocketConfiguration`).
- API headers: Spring Security's defaults (`nosniff`, `X-Frame-Options`, `Cache-Control`). Only `health` is exposed, with `show-details=never`. Errors never carry a stack trace (`ApiExceptionHandler`), so no `qa` or `prod` profile is needed for that.
- Release checklist item 6.1 checks CORS.

**Status.** Partial. The fixed IPs still answer over plain `http://` until the load balancer of GPW-200.

## A03 Software Supply Chain Failures

**Risk in Live Auctions.**
- A vulnerable or hijacked npm or Maven package.
- A tampered base image.
- A compromised GitHub Action that reads our secrets.

**Control.**
- Exact dependency trees from `package-lock.json`, installed with `npm ci`.
- SonarCloud on every PR. On `main`, a failed quality gate stops the PROD deployment (GPW-168). It only reads `apps/web/src`, so it does not stop a vulnerability in the Java code of `apps/api`.
- Official base images: `node:22-alpine`, `ghcr.io/nginx/nginx-unprivileged:stable-alpine` and `eclipse-temurin:17-jre-alpine`. The Nginx image comes from GitHub Container Registry because its Docker Hub copy (`nginxinc/nginx-unprivileged`) stopped getting new builds in October 2026, which left a fixable critical Nginx vulnerability in our image (GPW-123).
- The same tested image is pushed and deployed, by commit tag `sha-<commit>`.
- Dependabot version updates, every Monday, into `dev` (GPW-123):
  - npm: the root workspaces (`apps/web`, `apps/desktop`, `apps/mobile`), `apps/landing` and `apps/cms`.
  - Maven: `apps/api`.
  - Docker: the base images of `apps/web/Dockerfile` and `apps/api/Dockerfile`. Major versions of Node.js and the JDK are left out, because they are a platform decision.
  - GitHub Actions: the workflows and the composite action `start-web-container`.
  - Minor and patch updates come grouped in one PR per ecosystem.
- `npm audit` in the `web-unit-tests` job (GPW-123):
  - It fails on a high or critical advisory in the packages that run in the apps (`npm audit --omit=dev --audit-level=high`).
  - Advisories in build tools (devDependencies such as Electron Builder, the Capacitor CLI and node-gyp) are written to the job summary as a warning. Their fix usually depends on the tool's maintainers, and Dependabot opens the PR when there is one.
- Trivy scans of the web and API images, in the `docker-image` and `api-image` jobs, before any job tests or pushes them (GPW-123):
  - A report of every high and critical finding goes to the job summary.
  - The job fails on a critical finding that already has a fixed version, so `publish-image` never pushes that image to Docker Hub.
  - The Trivy action is pinned to a commit SHA, not to a tag, because its tags were hijacked in a supply-chain attack in March 2026.
- The web image runs `apk upgrade` on top of its base image, so the Alpine security fixes released since the base image was built are installed (GPW-123). The image then runs again as the non-root user 101.
- To add: turn on Dependabot alerts and Dependabot security updates in **Settings > Code security** (a repository admin must do it; both were off on 2026-12-02).

**Why this control.** Lockfiles and `npm ci` make builds repeatable, so a new malicious version cannot slip in between the tests and the deploy. Dependabot is free on GitHub and covers all four ecosystems we use without extra infrastructure. `npm audit` stops a known vulnerable package before it reaches a build. A Trivy scan catches problems in the OS packages of the base image and in the jars of the API, which `npm audit` does not see. The gates block only what is in the shipped apps and has a fix, so the team can always act on a red build; everything else is reported, not hidden.

**Where.**
- `package-lock.json` and `.github/workflows/ci-cd.yml` (`web-unit-tests`, `docker-image`, `api-image`): done.
- `apk upgrade` in `apps/web/Dockerfile`: done.
- `.github/dependabot.yml`: done.
- `.github/workflows/pr-checks.yml` accepts Dependabot PRs, whose titles and branches have no Jira key: done.
- Dependabot alerts and security updates: repository settings, off.

**Status.** Partial. The CI scans and the version updates are done; the alerts and security updates must be turned on in the settings.

Findings on 2026-12-02:
- `npm audit`: no advisory in the app dependencies. One high advisory in a build tool: `tar` 7.5.24 (fixed only in `tar` 8.0.2), used by `@capacitor/cli`, `app-builder-lib` (Electron Builder) and `node-gyp`, which all ask for `tar` 7. Six moderate advisories in `minimatch` through Electron Builder.
- `apps/landing` and `apps/cms`: no advisories.

## A04 Cryptographic Failures

**Risk in Live Auctions.**
- Passwords stored with a fast hash.
- A JWT signed with a weak or committed secret.
- Tokens and passwords sent over plain HTTP.
- Card numbers stored by us.

**Control.**
- BCrypt for passwords. The cost is 10 or more, and the password needs at least 8 characters (BCrypt uses only the first 72 bytes, as documented in the contract).
- The JWT is signed with HS256, using a secret of at least 256 bits read from the `APP_JWT_SECRET` environment variable. The secret is different for QA and PROD, and access tokens are short-lived.
- TLS from the client to the load balancer or API Gateway (GPW-113).
- Card data never touches our servers. Stripe collects it, and we keep only `providerToken` (`PaymentCard` in the UML model).

**Why this control.**
- BCrypt is slow on purpose, and Spring Security supports it out of the box (`BCryptPasswordEncoder`). Argon2 would also work, but it adds a native dependency and gives no benefit at our scale.
- HS256 is enough because a single service both signs and checks the tokens. RS256 would only be needed if other services had to verify tokens without the secret.
- Leaving card data to Stripe keeps us out of most of PCI DSS.

**Where.**
- Contract: done (`openapi.yaml`, register and login).
- Code, done (GPW-95):
  - `user/adapter/out/security/BCryptPasswordHasher`: cost 10, a random salt per password. `Registration` asks for 8 characters at least and 72 bytes at most.
  - `user/adapter/out/security/JwtTokenIssuer`: HS256, tokens valid for 2 hours.
  - `shared/security/SecurityConfiguration`: the key comes from `app.jwt.secret=${APP_JWT_SECRET}`, must decode to at least 32 bytes, and the API does not start without it.
- Environments: `compose.yaml` carries a local-only key; `infra/compose.qa.yml` and `infra/compose.prod.yml` require `APP_JWT_SECRET` from each server's `.env`. `infra/aws/bootstrap-al2023.sh` generates the key on the server, like the database password, and never replaces it.

**Status.** Partial. Passwords and tokens are done. TLS covers the visitor up to Cloudflare or CloudFront.
- The SHA-256 password hash in `apps/web/src/api/mock/seed.ts` is demo-only. It must not reach the real API.
- From Cloudflare and CloudFront to the server the traffic is plain HTTP, until GPW-200 adds a certificate there.

## A05 Injection

**Risk in Live Auctions.**
- SQL injection through search, filters or IDs.
- Stored cross-site scripting (XSS) through auction titles and descriptions that other users read.
- Header or log injection.

**Control.**
- Spring Data JPA repositories and named parameters only. No SQL is built by joining strings, and the Flyway migrations are static.
- Validation of every request with the limits from the contract. The API does it in the constructors of the domain records (`Registration`, `Credentials`, `NewAuction`, `NewBid`) instead of with Bean Validation annotations, so the same rules hold for any adapter, not only HTTP.
- React escapes text by default. The code does not use `dangerouslySetInnerHTML`, and the CSP (A02, done in GPW-122) is a second barrier: it blocks inline scripts, so injected markup cannot run code.

**Why this control.** Parameterized queries remove SQL injection at the source, while escaping and blocklists only catch the cases someone thought of. Validation at the API edge rejects bad input once, for every client: web, Android and desktop. React's escaping covers XSS without a sanitizing library, as long as we never render HTML from users.

**Where.**
- Web: done. A search of `apps/web/src` finds no `dangerouslySetInnerHTML`, and `apps/web/nginx.conf` sends the CSP.
- API, done: the JPQL queries in `AuctionJpaRepository` and `BidJpaRepository` use named parameters only, and the search escapes `%`, `_` and `!` before its `LIKE` (`AuctionPersistenceAdapter.likePattern`). The only migration, `V1__create_auction_schema.sql`, is static. Path IDs are typed as `UUID`, and query filters as enums.

**Status.** Done.

## A06 Insecure Design

**Risk in Live Auctions.**
- Business-logic abuse:
  - Two bids accepted at the same price.
  - Bids after the close, decided by the client's clock.
  - A double-click that charges two bids.
  - Bid spamming.

**Control.**
- One transaction with a row lock (`SELECT ... FOR UPDATE`) per bid ([ADR-0002](../architecture/adr/0002-bid-concurrency.md)).
- An optimistic `version` field on the auction.
- `Idempotency-Key` on every bid.
- The close is decided on the server clock.
- A limit of 10 bids per minute per user ([sequence diagram](../diagrams/gpw-32-bid-uml.md)).
- Every rule is written as an invariant of the `Auction` aggregate and gets an acceptance criterion in a spec (GPW-111).

**Why this control.** These risks come from the design, so they are fixed in the design. A row lock is simpler and safer than distributed locks at our volume. Idempotency keys make retries safe on mobile networks. The threat model is the set of SRS rules, written down as specs before coding, which is the point of SDD.

**Where.**
- Done: ADR-0002, the UML, the contract and `docs/specs/`.
- Code, done (GPW-97): `BiddingService` locks the auction row (`AuctionJpaRepository.lockById`), checks the rules on the server clock and saves in one transaction. A retry with the same `Idempotency-Key` returns the first bid, and the key is unique per auction and bidder in the database (`uq_bids_idempotency`).
- Not yet: the limit of 10 bids per minute per user, and the 20-parallel-bid test of GPW-105.

**Status.** Partial. Bid spamming is not limited yet.

## A07 Authentication Failures

**Risk in Live Auctions.**
- Password guessing and credential stuffing on login.
- User enumeration through different error messages.
- Long-lived stolen tokens.

**Control.**
- One message for a wrong email or a wrong password: `INVALID_CREDENTIALS`. Already done in the mock and in the contract.
- A login rate limit per IP and per email, for example 5 tries per minute, then `429`.
- Short-lived access tokens. A refresh token is planned for US-03.
- Passwords of at least 8 characters.
- The token stays in `localStorage` on the browser, Android and desktop clients, behind the same CSP on all three (ADR-0004, GPW-126). An `HttpOnly` cookie is planned for the refresh token once HTTPS (GPW-121) and refresh tokens are in place.

**Why this control.**
- A rate limit is the cheapest defence against brute force. It fits in a servlet filter (Bucket4j) and needs no CAPTCHA or extra service.
- One generic message gives an attacker nothing to learn about which accounts exist.
- ADR-0004 compares an `HttpOnly` cookie with `localStorage`. Today a cookie would not work: QA serves the web app over `http://`, so a `Secure` cookie is not sent, and for the Android and desktop apps the API is another site, so the cookie would be third-party (the Android WebView blocks those by default). A cookie also does not stop an injected script from acting as the user while the page is open, so the CSP is needed either way.

**Where.**
- `apps/web/src/lib/session.tsx`, and the login error in the contract and the mock: done.
- Token storage: decided in ADR-0004 (GPW-126). The CSP that protects it now reaches the Android and desktop apps too.
- API, done (GPW-95): `UserService.login` answers `INVALID_CREDENTIALS` for an unknown email and for a wrong password. `InMemoryLoginAttempts` blocks an email for 15 minutes after 5 failed sign-ins and the API answers `429 TOO_MANY_ATTEMPTS`. Tokens last 2 hours (`JwtTokenIssuer`).
- Gaps: the count lives in the memory of each API replica, so two replicas allow 10 tries; there is no limit per IP and none on `register`; the map of failures has no size limit. The throttling of API Gateway (GPW-113) covers part of this.

**Status.** Partial.

## A08 Software or Data Integrity Failures

**Risk in Live Auctions.**
- An image deployed that was not tested.
- A changed artifact in a release.
- A tampered or look-alike APK that installs over the real PROD app.
- A client that trusts data it should check, such as the price.

**Control.**
- The pipeline builds the image once, tests it, and pushes and deploys it by its `sha-<commit>` tag.
- PROD needs an approval in the `production` environment.
- Releases attach the APK and the `.exe` built by CI.
- The PROD APK is a release build signed with the project's release key (GPW-125). The keystore and its passwords exist only in four GitHub secrets and the owner's password manager, never in the repository (`.gitignore` blocks `*.jks`, `*.keystore` and `*.p12`). Only the PROD build step on pushes to `test` and `main` receives them, and the decoded keystore is deleted when the step ends. `apksigner verify --print-certs` runs on every PROD APK and the job fails if it is signed with the Android debug key. Pull requests sign with a throwaway key, so the signing path is tested without the real key.
- The client never decides a price or the close. The server accepts or rejects every bid, and the client applies an event only if its `version` is newer.
- Done: `test` and `main` are protected: pull request with one approval, required CI checks, no direct or force pushes (GPW-124, see CONTRIBUTING.md).

**Why this control.** Deploying the exact tested image by its commit tag, and not by a mutable tag like `latest`, means what we tested is what runs. Android installs an update only if it is signed with the same key as the installed app, so a stable release key kept out of the repository stops a tampered APK from replacing the real PROD app, and the certificate fingerprint in the job summary lets anyone check where an APK came from. Branch protection closes the gap where someone can merge to `main` without review (US-01 AC2). It also matters for the key: repository secrets reach any run from a branch of this repository, including a pull request that edits the workflow, so the step condition only keeps the key out of normal pull request and `dev` runs. Who can push, and review of workflow changes, is what keeps the key from leaking. A later step is to move the four secrets into a GitHub environment that only `test` and `main` can use.

**Where.**
- `.github/workflows/ci-cd.yml` and `deploy-api-beanstalk.yml`, and `apps/web/src/lib/queries.ts` (`applyEvent`): done.
- APK signing: `apps/mobile/android/app/build.gradle` (`signingConfigs.release`) and the `android-apk` job of `ci-cd.yml`: done. Setup and key rotation: [`apps/mobile/README.md`](../../apps/mobile/README.md#release-signing). The release key itself is created by the repository admin.
- Branch protection: done in the GitHub settings (GPW-124).

**Status.** Partial.

## A09 Security Logging and Alerting Failures

**Risk in Live Auctions.**
- Attacks on login or bids go unseen.
- Passwords or tokens are written to logs.

**Control.**
- Structured logs (JSON) in the API of QA and PROD, written to stdout and collected by Docker.
- The API logs failed logins, `403` errors and rate-limit hits, each with a request ID and, if there is a session, the user ID (GPW-127). The client gets the same ID in `X-Request-Id`. No e-mail and no IP.
- It never logs passwords, JWTs, `Authorization` headers or card tokens. A Logback mask is a second barrier, and a test checks it.
- Errors of the web app and the API go to Sentry, which e-mails the team when a new kind of error appears (GPW-142). Off when no DSN is set. The web SDK collects no user, cookies, headers, bodies or query strings, and a `beforeSend` hook replaces e-mail addresses and tokens; the API SDK sends no personal data and no request bodies.
- To turn on: `infra/beanstalk/enable-alerts.sh` sends the logs to CloudWatch and e-mails the team after 20 failed logins in 5 minutes (second part of GPW-127). The owner of the AWS account runs it in each environment.

**Why this control.** We log the events an attacker would cause, not everything, so that the signal stays readable. Not logging secrets is safer than trying to protect log files after the fact.

**Where.** Sentry: `apps/web/src/monitoring.ts` and `apps/api/src/main/resources/application.properties` (GPW-142). Security events and request ID: `apps/api/.../shared/security/SecurityEventLog.java`, tested by `SecurityEventLogTest`; the JSON format is set in `infra/beanstalk/docker-compose.yml` (GPW-127). The contract already says that the password is never returned or logged.

**Status.** Partly done: error alerts with Sentry (GPW-142) and structured logs of the security events (GPW-127). The alarm has its script and is not turned on yet.

## A10 Mishandling of Exceptional Conditions

**Risk in Live Auctions.**
- Stack traces or SQL errors shown to users.
- A failure that leaves the system open:
  - A bid accepted when the lock times out.
  - An auction left open after a scheduler error.
- The web app crashing on a missing browser API.

**Control.**
- One `@RestControllerAdvice` maps every error to the contract's `{ code, message, params }` body with no stack trace, and maps unknown errors to `500 INTERNAL_ERROR`.
- Every bid runs in one transaction, so any exception rolls it back. Nothing is accepted unless the commit succeeds, and events are published only after the commit.
- The closing scheduler is idempotent and runs again on the next tick.
- In the web app, typed `ApiError` handling, and fallbacks when `crypto.subtle` or `crypto.randomUUID` are missing (`apps/web/src/lib/webCrypto.ts`, hotfix #35).

**Why this control.** Failing closed, where a rollback means no bid, protects the money rules better than trying to repair a half-done state. One error handler keeps the error format the same for the three clients and hides internal details in one place.

**Where.**
- Web: done (`apps/web/src/lib/webCrypto.ts` and the error handling in the API adapter).
- API, done: `shared/web/ApiExceptionHandler` maps every error to `{ code, message, params }` and logs unknown ones without sending the stack trace. Bids run in one transaction and `StompAuctionEvents` publishes only after the commit (GPW-97, GPW-98).
- API, to fix: an unknown route answers `500 INTERNAL_ERROR` instead of `404`, because the catch-all handler also takes `NoResourceFoundException`.
- API, planned: the closing scheduler.

**Status.** Partial.

## Sprint 2 code check

The table below lists the controls from the Jira task, checked against the code of GPW-95, GPW-96 and GPW-97 (and GPW-98) on `dev` at commit `212c172`, on 2026-12-03. GPW-120 added the tests named in the table and the limit per client IP on 2026-12-09. On 2026-12-02 no code existed yet. Paths are under `apps/api/src/main/java/com/liveauctions/api/`.

| # | Control | Where it is | Result |
|---|---|---|---|
| 1 | Access control: anonymous calls to publish or bid return `401`; a missing role returns `403`; the seller cannot bid (`SELLER_CANNOT_BID`); the user ID comes from the JWT | `shared/security/SecurityConfiguration`, `AuctionController`, `BidController`; tests in `AuctionControllerTest` and `BidControllerTest` | **Pass.** Every new account gets both roles, so the roles do not separate people yet |
| 2 | BCrypt for passwords; the JWT secret comes from the environment, not from the repository | `user/adapter/out/security/BCryptPasswordHasher` (cost 10), `JwtTokenIssuer` (HS256, 2 hours), `app.jwt.secret=${APP_JWT_SECRET}` (32 bytes at least, no default) | **Pass.** Tests: `AuthControllerTest.storesABcryptHashAndNeverThePassword`, `JwtKeyTest` (a 31-byte key is refused; the property has no default). `compose.yaml` keeps a local-only key on purpose. The AWS bootstrap script creates `APP_JWT_SECRET` on each server |
| 3 | Validation of every request; only JPA or named parameters, no string-built SQL | Domain records `Registration`, `Credentials`, `NewAuction`, `NewBid`; `AuctionJpaRepository`, `BidJpaRepository` | **Pass.** Validation lives in the domain records, not in Bean Validation annotations. Tests: `RegistrationTest`, `NewAuctionTest`, `NewBidTest`, `AuctionPersistenceAdapterTest.treatsLikeWildcardsTypedByTheUserAsPlainText` and `treatsSqlTypedByTheUserAsPlainText` |
| 4 | CORS allow-list per environment; security headers on API responses | `shared/web/CorsConfiguration`, `shared/realtime/WebSocketConfiguration`, Spring Security default headers | **Pass.** Tests: `AuctionControllerTest.allowsTheDesktopAppOriginAndRejectsOthers` (`/api`), `ClientFacingSecurityTest.acceptsTheWebSocketFromAnAllowedOriginAndRefusesAnUnknownOne` (`/ws` answers `101` or `403`). `/ws` also refuses client `SEND` frames |
| 5 | Login rate limit returns `429` | `user/adapter/out/security/InMemoryLoginAttempts` (5 failures per email in 15 minutes), `user/adapter/in/web/SignInLimitPerClient` (20 failures per client IP in 15 minutes, GPW-120) | **Pass.** Tests: `AuthControllerTest.answersTooManyAttemptsAfterFiveWrongPasswords`, `InMemoryLoginAttemptsTest`, `SignInLimitPerClientTest`, `ClientFacingSecurityTest.blocksAClientIpThatFailsWithManyEmailsAndNotTheOthers`. The IP comes from `X-Forwarded-For` only when Nginx (a private address) sends it (`server.forward-headers-strategy=native`). The limit per IP is higher than per email because a classroom shares one public IP. Behind CloudFront (GPW-138) the IP is the CloudFront edge address, shared by many users in one city; trusting CloudFront's addresses as proxies is left for later. Still open: the counters live in each replica's memory, and `register` has no limit |
| 6 | No passwords or tokens in logs | `toString` of `Credentials`, `Registration` and both request records leaves the password out; the only error log is in `ApiExceptionHandler` and does not log request bodies | **Pass.** Test: `SecretsStayOutOfLogsTest` captures the output of a sign-up, a sign-in, a signed-in request and a `500`, with Spring's web and security logs at `DEBUG`, and finds no password, JWT or `Authorization` header |

Other findings of the same check:
- `GET /api/auctions/{id}/bids` is public and returns each bid's `idempotencyKey` and `bidderId`. They cannot be used to replay a bid, because the key is unique per bidder, but other users do not need them.
- The API accepts a photo at any `http://` or `https://` address, while the web CSP of pull request #64 allows images only from `self` and `data:`. External photos would not show, and `http://` photos would be mixed content on HTTPS.
- An unknown route answers `500 INTERNAL_ERROR` instead of `404` (A10).
- There is no limit of 10 bids per minute per user yet (A06).

## Open risks for the backlog

Each risk has a Jira task for Sprint 3 (label `security`, created on 2026-12-02).

| Jira | Risk | Category | Owner | Reviewer |
|---|---|---|---|---|
| GPW-120 | Implement and test the six Sprint 2 controls above in `apps/api` | A01, A04, A05, A07, A09 | Jhon | Joel |
| GPW-121 | HTTPS on QA and PROD (load balancer or API Gateway with a certificate), then HSTS; related to GPW-113 | A02, A04 | Joel | Steven |
| GPW-122 | Content-Security-Policy in `apps/web/nginx.conf` | A02, A05 | Julian | Jhon |
| GPW-123 | Dependabot, `npm audit` and a Trivy scan in CI | A03 | Joel | Steven |
| GPW-124 | Branch protection with required checks and reviews on `test` and `main` | A08 | Joel | Steven |
| GPW-125 | Sign the release APK with a key stored in GitHub secrets | A08 | Joel | Steven |
| GPW-126 | Move the token from `localStorage` to an `HttpOnly` cookie, or document the accepted risk in an ADR (ADR-0004, with the CSP as a `<meta>` tag for the apps) | A07 | Julian | Jhon |
| GPW-127 | Alert on spikes of failed logins | A09 | Steven | Joel |

Found in the Sprint 2 code check (2026-12-03). No Jira task yet; the owner is the one proposed for each.

| Risk | Category | Proposed owner |
|---|---|---|
| Login limit shared by the API replicas, plus a limit per IP and on `register` | A07 | Jhon |
| Limit of 10 bids per minute per user | A06 | Jhon |
| Leave `idempotencyKey` and `bidderId` out of the public bid history | A01 | Jhon |
| Agree where auction photos live: accept only `https://` from allowed hosts and add them to the CSP, or keep photos on our own origin (photo upload, Sprint 3) | A02, A05 | Jhon and Julian |
| Answer `404` for unknown routes instead of `500` | A10 | Jhon |
