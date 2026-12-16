# GPW-121 — Serve QA and PROD over HTTPS and add HSTS

| Field | Value |
|---|---|
| Status | Approved (plan changed on 2026-12-16, see "Change of plan") |
| Owner | Joel Paredes |
| Reviewer | Steven |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-03; new plan decided by Joel Paredes, 2026-12-16 |
| Jira | GPW-121, source GPW-112. Related: GPW-113, GPW-122, GPW-138, GPW-167, GPW-196 |
| Requirements | OWASP Top 10 2025 A02 (Security Misconfiguration) and A04 (Cryptographic Failures), `docs/security/owasp.md` |

## Context

Passwords and session tokens must not travel in clear text (A04), `Strict-Transport-Security` can only
be sent over HTTPS (A02), and only an HTTPS page is a secure context: without it `crypto.subtle` is
missing (hotfix #35 added a fallback) and Android does not offer to install the PWA (GPW-102).

Where each environment runs now (GPW-196, the lab servers of GPW-113 are retired):

- **QA** already has HTTPS: the CloudFront distribution of GPW-138,
  `https://d3c4b42o70et93.cloudfront.net`, serves a certificate from AWS, redirects `http://` to
  `https://` and sends `Strict-Transport-Security: max-age=31536000` from its response headers policy.
- **PROD** is the Elastic Beanstalk environment `live-auctions-prod`: one instance with a fixed IP,
  `32.198.246.37`, and the host name `live-auctions-prod.us-east-1.elasticbeanstalk.com`. Both
  answer over plain HTTP only.

## Change of plan (2026-12-16)

The approved plan put CloudFront in front of the load balancer of the lab stack. That stack is gone,
so the Product Owner chose on 2026-12-16:

- **PROD gets a Let's Encrypt certificate** for its Beanstalk host name, served by a new `edge`
  container on the instance. Free, and no domain is needed: `elasticbeanstalk.com` has no CAA record,
  so Let's Encrypt may issue for it. Alternatives that were rejected: a second CloudFront distribution
  (also free) and a load balancer with ACM (needs our own domain, about USD 16 to 18 a month per
  environment, and loses the fixed IP).
- **QA keeps CloudFront** (GPW-138); nothing changes there.
- **The fixed IPs stay on plain HTTP**, because the instructor's workbook lists them (GPW-196) and no
  trusted certificate can be issued for a bare IP. This is a recorded deviation; the HTTPS addresses
  below are the ones to use.
- The project accepts the Let's Encrypt Subscriber Agreement and registers no e-mail address.
- PROD gets HTTPS with the next release that the instructor approves for `main`, not with a manual
  deployment.

## Domain model (DDD)

Not applicable: this task changes how the environments are reached, not the auction domain.

## Acceptance criteria

1. **Given** QA or PROD, **then** the web app is served at an `https://` address with a certificate
   that the browser trusts (QA: `https://d3c4b42o70et93.cloudfront.net`; PROD:
   `https://live-auctions-prod.us-east-1.elasticbeanstalk.com`), and `/api` and `/ws` (as `wss://`)
   work on the same origin.
2. **Given** a request to one of those host names over `http://`, **then** it is redirected to `https://`.
3. **Given** a response over HTTPS, **then** it carries `Strict-Transport-Security: max-age=31536000`
   (no `includeSubDomains` or `preload`: the parent domains belong to AWS). **Given** a response over
   plain HTTP, **then** it does not.
4. **Given** the web app opened over HTTPS, **then** `window.isSecureContext` is `true`,
   `crypto.subtle` is available, and Chrome on Android offers to install the app.
5. **Given** the CSP of GPW-122, **then** the main flows report no violation on the HTTPS address.
6. **Given** the API of PROD, **then** its CORS origins include the HTTPS address of PROD.
7. **Given** the fixed IP of PROD over plain HTTP, **then** the app still answers `200`, but
   `/api/docs` answers `404`, so the Swagger login (GPW-167) never travels in clear text.
8. **Given** the certificate, **then** it renews by itself before it expires, and a new instance gets
   a new one without manual steps.
9. `docs/security/owasp.md` shows HTTPS and HSTS as done under A02 and A04, and `infra/README.md` lists
   the HTTPS address of QA and PROD.

## Contract

| Interface | Change |
|---|---|
| Bundle `infra/beanstalk/docker-compose.yml` | New `edge` container (Nginx) publishes ports 80 and 443 and forwards to `web`, which no longer publishes a port. New `certbot` container. New volumes `letsencrypt` and `acme-challenge`. The bundle carries `infra/beanstalk/edge/` |
| Environment property `TLS_DOMAIN` | New, PROD only: the Beanstalk host name. Without it the edge serves HTTP only and certbot stays idle |
| Environment property `APP_CORS_ALLOWED_ORIGINS` of PROD | Adds `https://live-auctions-prod.us-east-1.elasticbeanstalk.com` |
| Security group of the PROD instance | Port 443 open to the internet, next to port 80 |
| Job "New version on Beanstalk" | Where `TLS_DOMAIN` is set, checks `https://` with HSTS and the `http://` redirect |

## Plan

- `edge/start.sh` writes the Nginx configuration: port 80 always; port 443 and the redirect only once
  the certificate exists. It checks every five minutes and reloads Nginx when the certificate appears
  or is renewed.
- `edge/renew.sh` runs `certbot certonly --webroot --keep-until-expiring` every 12 hours: it issues
  the certificate the first time and renews it when less than 30 days are left.
- HSTS is added by the 443 server of the edge, so it is never sent over plain HTTP.
- `create-environment.sh prod` opens port 443, sets `TLS_DOMAIN` and the CORS origin. Jhon or Joel runs
  it in CloudShell after the release reaches PROD.
- Risks:
  - If the instance is replaced, the certificate volume is lost; certbot asks for a new one. Let's
    Encrypt allows 5 certificates for the same host name a week, far more than we need.
  - The Beanstalk host name changes if the environment is terminated and created again; the script
    then sets the new one.
  - The web container sends `X-Forwarded-Proto: http` to the API. For GPW-167, check that Swagger UI
    builds `https://` URLs behind the edge.

## Tasks

- [x] Bundle: `edge` and `certbot` containers, tested locally with a self-signed certificate.
- [x] Deploy job and `create-environment.sh prod`.
- [x] Docs.
- [ ] Release to `main`, then `create-environment.sh prod` in CloudShell (Jhon or Joel).
- [ ] Checks of the test plan in PROD, with evidence in GPW-121.
- [ ] Steven reviews.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | `curl -I` on `http://` and `https://` of each address; the browser shows a valid certificate | Manual, and the deploy job for PROD |
| 1 | Sign in and bid on the HTTPS address; the price updates live over `wss://` | Manual |
| 3, 7 | `curl -I http://32.198.246.37/` has no HSTS; `/api/docs/index.html` answers `404` | Manual, and locally with Docker |
| 4 | `isSecureContext` and `crypto.subtle` in the console; install prompt on an Android phone | Manual |
| 5 | Browser console on the main flows | Manual |
| 6 | A request from the HTTPS origin gets the CORS headers | Manual |
| 8 | `docker logs` of certbot; the certificate dates in the browser | Manual |
| 9 | Review of the docs | Review |

## Out of scope

- A domain of our own, and HTTPS on the bare IPs.
- `includeSubDomains` and `preload` in HSTS.
- Moving the CloudFront origin of QA to HTTPS.
- Removing the `crypto.subtle` fallback of hotfix #35 (it still helps on the `http://` IP addresses).
