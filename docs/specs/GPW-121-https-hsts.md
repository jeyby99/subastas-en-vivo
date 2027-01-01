# GPW-121 — Serve QA and PROD over HTTPS and add HSTS

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Steven |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-03 |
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
7. **Given** the load balancer, **then** it accepts web traffic only from CloudFront, so its plain
   `http://` address no longer answers from the internet. API Gateway keeps working because its
   integration calls the CloudFront address instead of the load balancer.
8. **Given** a lab that blocks CloudFront, **then** criteria 1 to 5 and 7 do not apply yet: the Android
   and desktop apps keep HTTPS through API Gateway, and the web app stays on HTTP until the project
   has a domain. The spec is updated to say so.
9. `docs/security/owasp.md` shows HTTPS and HSTS as done under A02 and A04, and `infra/README.md` lists
   the HTTPS URL of QA and PROD.

## Contract

| Interface | Change |
|---|---|
| Stack `live-auctions-<env>` | New CloudFront distribution with the load balancer as origin; new output `WebUrl` (`https://<id>.cloudfront.net`); `CorsOrigins` adds it |
| Cache behaviour | `redirect-to-https`; no caching for `/api/*`, `/ws` and `/ws/*`, with all headers, cookies and query strings forwarded; WebSocket upgrade allowed |
| Response headers policy | `Strict-Transport-Security: max-age=31536000` added by CloudFront, so it is never sent over plain HTTP |
| Load balancer security group | Port 80 open only to the managed prefix list `com.amazonaws.global.cloudfront.origin-facing`, instead of `0.0.0.0/0` |
| API Gateway integrations | Call `https://<id>.cloudfront.net/api/{proxy}` and `/actuator/health` instead of the load balancer |

## Plan

- `infra/aws/live-auctions-environment.yaml`: `AWS::CloudFront::Distribution`, a cache policy for the
  static files, the managed "caching disabled" policy for the API and WebSocket, and a response
  headers policy with HSTS.
- Same template: the load balancer security group takes the CloudFront prefix list, and the API
  Gateway integrations point to the distribution.
- `infra/aws/manage-environment.sh`: wait for the distribution and check `WebUrl/health` and the API
  through API Gateway. The deploy job keeps checking health on the server, so it does not depend on
  the CloudFront address, which changes each time the environment is created.
- Docs: `infra/README.md`, `infra/aws/README.md` (cost), `docs/security/owasp.md`.
- Risks:
  - The AWS Academy lab may not allow CloudFront. Check it in the lab first; if it is blocked, see
    criterion 8.
  - Creating or deleting a distribution takes several minutes, which makes `create` and `delete`
    slower.
  - Once the load balancer accepts only CloudFront, everything depends on the distribution: if it
    fails, the web app and the API through API Gateway are both down. The server still answers on
    its own ports from inside the VPC for troubleshooting over SSH.

## Change for the course domains (2026-12-24)

Approved by the Product Owner, Julián Guevara, on 2026-12-24 (#232). The lab stack of the plan above no longer exists. QA and PROD
now have a course domain behind Cloudflare (GPW-202), which already serves HTTPS with a valid certificate.
Checked on 2026-12-24, two things were missing on both domains: `http://` answered `200` instead of a
redirect (criterion 2), and no response had HSTS (criterion 3).

- **What changes:** `apps/web/nginx.conf` redirects the visitors who came over HTTP and sends HSTS to the
  ones over HTTPS. It reads the `CF-Visitor` header, because Cloudflare calls the server over HTTP.
- **Why not in Cloudflare:** its "Always Use HTTPS" option does the same, but the zone belongs to the
  instructor. Both can be on at the same time.
- **Why not Let's Encrypt on the server (#162):** it protects the Beanstalk host name, which is not an
  official address since GPW-202.
- **What stays open:** the traffic from Cloudflare to the server is plain HTTP. Criterion 7 and this part
  move to the load balancer of GPW-200.
- **Test:** `apps/web/e2e/auction-flow.spec.ts` checks the redirect and HSTS against the web image. After
  each deployment, `curl -I` on `http://` and `https://` of the domain.

## State on 2026-12-30

**The plan that was replaced** is the one of 2026-12-03: CloudFront in front of the load balancer of the lab (the
Plan, Contract and Tasks of this file, and criteria 7 and 8). **What replaced it:** Cloudflare in front of the
course domains, with the redirect and HSTS in `apps/web/nginx.conf` (#232, the change above), and the load
balancer of GPW-200 for the encryption up to AWS ([GPW-199](GPW-199-high-availability.md), point 5). The Let's
Encrypt container of #162 is not part of it. The criteria are not changed.

| Criterion | QA (`1.2.0-qa.891`) | PROD (`1.1.0`) |
|---|---|---|
| 1. HTTPS with `/api` and `/ws` on the same origin | Yes. `/ws` answers `101` over HTTPS (2026-12-31) | The address is HTTPS, but the API answers `403` to that origin |
| 2. `http://` redirects | Yes | No: needs the next release |
| 3. HSTS | Yes | No: needs the next release |
| 4. Secure context, install on Android | Not checked this day | Not checked |
| 5. No CSP violation on the HTTPS address | Not checked (the E2E tests check the web image) | Not checked |
| 6. CORS has the HTTPS origin | Yes | No (`403`) |
| 7. Only CloudFront reaches the load balancer | **Open**, now for the load balancer of GPW-200: the fixed IPs answer over plain HTTP | **Open** |
| 8. The lab blocks CloudFront | Does not apply: the lab is retired (GPW-196) | Does not apply |
| 9. Documents | `docs/security/owasp.md` has the state; the addresses are in `infra/beanstalk/README.md` | The same |

Checked on 2026-12-30 with `GET` requests to both domains.

## Tasks

These tasks belong to the replaced plan, so they are not ticked.

- [ ] Check that the lab allows CloudFront.
- [ ] Add the distribution and the headers policy to the template.
- [ ] Restrict the load balancer to CloudFront and point the API Gateway integrations to it.
- [ ] Update `manage-environment.sh` and the CORS origins.
- [ ] Run `create` in QA and check criteria 1 to 7.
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
| 7 | `curl` to the load balancer address times out; `<ApiGatewayUrl>/actuator/health` answers `UP` | Manual |
| 8 | Only if the lab blocks CloudFront: the spec says so and the apps still reach the API | Review |
| 9 | Review of the docs | Review |

## Out of scope

- A custom domain and its certificate.
- `preload` in HSTS.
- Removing the `crypto.subtle` fallback of hotfix #35 (it still helps on plain `http://` QA addresses).

## Open questions for the Product Owner

None. Answered by the Product Owner on 2026-12-03:

- A `*.cloudfront.net` address is acceptable for the demo; no custom domain is needed.
- If the lab blocks CloudFront, HTTPS through API Gateway for the apps is enough, and the web app
  stays on HTTP until there is a domain (criterion 8).
- The load balancer accepts traffic only from CloudFront (criterion 7).
