# GPW-121 — Serve QA and PROD over HTTPS and add HSTS

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Joel Paredes |
| Reviewer | Steven |
| Approved by (Product Owner) and date | |
| Jira | GPW-121, source GPW-112. Related: GPW-113, GPW-122 |
| Requirements | OWASP Top 10 2025 A02 (Security Misconfiguration) and A04 (Cryptographic Failures), `docs/security/owasp.md` |

## Context

QA serves the web app over plain `http://` on a public IP, and the load balancer of GPW-113 listens
only on port 80. So passwords and session tokens travel in clear text, `Strict-Transport-Security`
cannot be sent (A02), and the page is not a secure context: `crypto.subtle` is missing (hotfix #35
added a fallback) and Android does not offer to install the PWA (GPW-102). API Gateway already serves
HTTPS, but only the Android and desktop apps use it.

An HTTPS listener on the load balancer needs a certificate from AWS Certificate Manager for a domain
that the team controls, and the project has no domain. A self-signed certificate would show a browser
warning, so it is not a valid certificate. This spec proposes an Amazon CloudFront distribution in
front of the load balancer: it serves HTTPS on its own `*.cloudfront.net` address with a certificate
from AWS, and needs no domain.

## Domain model (DDD)

Not applicable: this task changes how the environments are reached, not the auction domain.

## Acceptance criteria

1. **Given** QA or PROD, **then** the web app is served at an `https://` address with a certificate
   that the browser trusts, and `/api` and `/ws` (as `wss://`) work on the same origin.
2. **Given** a request to that address over `http://`, **then** it is redirected to `https://`.
3. **Given** a response over HTTPS, **then** it carries
   `Strict-Transport-Security: max-age=31536000` (no `preload`, since the address is not ours).
4. **Given** the web app opened over HTTPS, **then** `window.isSecureContext` is `true`,
   `crypto.subtle` is available, and Chrome on Android offers to install the app.
5. **Given** the CSP of GPW-122, **then** the main flows report no violation on the HTTPS address.
6. **Given** the API, **then** its CORS origins include the HTTPS address of the same environment.
7. `docs/security/owasp.md` shows HTTPS and HSTS as done under A02 and A04, and `infra/README.md` lists
   the HTTPS URL of QA and PROD.

## Contract

| Interface | Change |
|---|---|
| Stack `live-auctions-<env>` | New CloudFront distribution with the load balancer as origin; new output `WebUrl` (`https://<id>.cloudfront.net`); `CorsOrigins` adds it |
| Cache behaviour | `redirect-to-https`; no caching for `/api/*`, `/ws` and `/ws/*`, with all headers, cookies and query strings forwarded; WebSocket upgrade allowed |
| Response headers policy | `Strict-Transport-Security: max-age=31536000` added by CloudFront, so it is never sent over plain HTTP |
| `PUBLIC_URL` of each GitHub environment | Becomes `WebUrl` |

## Plan

- `infra/aws/live-auctions-environment.yaml`: `AWS::CloudFront::Distribution`, a cache policy for the
  static files, the managed "caching disabled" policy for the API and WebSocket, and a response
  headers policy with HSTS.
- `infra/aws/manage-environment.sh`: wait for the distribution and check `WebUrl/health`.
- Docs: `infra/README.md`, `infra/aws/README.md` (cost), `docs/security/owasp.md`.
- Risks:
  - The AWS Academy lab may not allow CloudFront. Check it in the lab first; if it is blocked, see
    *Open questions*.
  - Creating or deleting a distribution takes several minutes, which makes `create` and `delete`
    slower.
  - The load balancer address still answers over plain HTTP. Restricting it to CloudFront (the
    managed prefix list) is optional and listed as an open question.

## Tasks

- [ ] Check that the lab allows CloudFront.
- [ ] Add the distribution and the headers policy to the template.
- [ ] Update `manage-environment.sh`, the CORS origins and `PUBLIC_URL`.
- [ ] Run `create` in QA and check criteria 1 to 6.
- [ ] Update the docs.
- [ ] Steven reviews.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3 | `curl -I` on `http://` and `https://` of `WebUrl`; the browser shows a valid certificate | Manual |
| 1 | Sign in and bid on the HTTPS address; the price updates live over `wss://` | Manual |
| 4 | `isSecureContext` and `crypto.subtle` in the console; install prompt on an Android phone | Manual |
| 5 | Browser console on the main flows | Manual |
| 6 | A request from the HTTPS origin gets the CORS headers | Manual |
| 7 | Review of the docs | Review |

## Out of scope

- A custom domain and its certificate.
- `preload` in HSTS.
- Removing the `crypto.subtle` fallback of hotfix #35 (it still helps on plain `http://` QA addresses).

## Open questions for the Product Owner

- Is a `*.cloudfront.net` address acceptable for the demo, or does the course expect a custom domain?
- If the lab blocks CloudFront, is HTTPS through API Gateway for the apps enough, with the web app
  staying on HTTP until a domain exists?
- Should the load balancer accept traffic only from CloudFront, so the plain HTTP address stops
  working?
