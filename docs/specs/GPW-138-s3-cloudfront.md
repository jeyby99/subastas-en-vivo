# GPW-138 — Host the web app and the Astro landing on Amazon S3 with CloudFront

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Steven Morales, 2026-12-09 (#128) |
| Jira | GPW-138 |
| Requirements | AWS hosting (requirement 6), Astro / Jamstack, HTTPS for the PWA (GPW-121) |

## Context

Today the web app is served by Nginx inside Docker on the QA EC2 server, over plain HTTP. The React build (`apps/web/dist`) and the Astro landing (`apps/landing/dist`) are static files, so they do not need a server: Amazon S3 can store them and Amazon CloudFront can serve them over HTTPS from edge locations. This frees the EC2 server for the API only, gives the PWA the HTTPS it needs to install on Android, and shows the Jamstack approach the course asks for.

The browser build already calls the API on its own host (`/api` and `wss://<host>/ws`, see `apps/web/src/api/index.ts` and `apps/web/src/api/http/realtime.ts`). If CloudFront sends those two paths to the QA server, the web app works from S3 without any code change.

## Domain model (DDD)

Not applicable: this task changes where the front end is hosted, not the domain.

## Acceptance criteria

1. **Given** the QA web build is uploaded, **when** a user opens `https://<distribution>.cloudfront.net`, **then** the web app loads over HTTPS.
2. **Given** a user on the CloudFront URL, **when** they register, sign in and place a bid, **then** every `/api/*` call returns the same result as on the EC2 URL.
3. **Given** two windows on the CloudFront URL, **when** one places a bid, **then** the other shows it without reloading (`/ws` upgrades with `101 Switching Protocols` through CloudFront).
4. **Given** a deep link such as `/auctions/<id>`, **when** it is opened directly or reloaded, **then** the app shows that page instead of an S3 error: a CloudFront Function rewrites paths without a file extension to `/index.html`.
5. **Given** the bucket, **when** someone requests an object from its S3 URL directly, **then** S3 answers `403 Access Denied`: only CloudFront can read it (Origin Access Control).
6. **Given** a push to `test`, **when** the pipeline finishes, **then** the new build is in the bucket and CloudFront serves it within minutes (cache invalidation).
7. **Given** the Astro landing build, **when** it is opened from its own CloudFront URL, **then** the landing loads over HTTPS.
8. **Given** an unknown auction id, **when** `GET /api/auctions/<unknown id>` is called through CloudFront, **then** it still answers `404` with `code: NOT_FOUND`: the SPA rewrite never touches `/api/*` or `/ws*`.
9. **Given** a file that does not exist under `/assets/`, **when** it is requested, **then** CloudFront answers `404`, not `index.html`, as `apps/web/nginx.conf` does with `try_files $uri =404`.
10. **Given** any page of the web app served by CloudFront, **when** its headers are read, **then** they carry the same `Content-Security-Policy`, `X-Content-Type-Options`, `X-Frame-Options` and `Referrer-Policy` as `apps/web/nginx.conf`, plus `Strict-Transport-Security`.

## Contract

| Interface | Change |
|---|---|
| QA web URL | New: `https://<distribution>.cloudfront.net`. The EC2 URL keeps working until the review. |
| API CORS and WebSocket origins | `APP_CORS_ALLOWED_ORIGINS` in the QA `qa.env` adds the CloudFront URL, because the browser sends it as `Origin` on `POST` requests and on the `/ws` handshake. |
| CI/CD | New job that builds `apps/web` in `http` mode, runs `aws s3 sync` and creates a CloudFront invalidation on push to `test`. |

## Plan

**Pieces**

| Piece | Setting |
|---|---|
| S3 bucket `live-auctions-web-qa-<suffix>` | Private: Block Public Access on, no static website hosting, SSE-S3 encryption |
| S3 bucket `live-auctions-landing-qa-<suffix>` | Same settings, for the Astro build |
| CloudFront distribution (web) | Origin 1: the web bucket through **Origin Access Control**; default root object `index.html`; viewer protocol *Redirect HTTP to HTTPS*; price class *North America and Europe only* |
| Origin 2 (web distribution) | The QA load balancer DNS name on port 80, HTTP only (or the EC2 public DNS on port 8091 if the load balancer is not running) |
| Behavior `/api/*` | Origin 2, all HTTP methods, cache policy `CachingDisabled`, origin request policy `AllViewerExceptHostHeader` (forwards the JWT `Authorization` header, query strings and `Origin`) |
| Behavior `/ws*` | Origin 2, cache policy `CachingDisabled`, origin request policy `AllViewerExceptHostHeader` (CloudFront supports WebSocket upgrades) |
| Default behavior `*` | Origin 1 (S3), cache policy `CachingOptimized` |
| SPA fallback | CloudFront Function `live-auctions-spa-rewrite` (JavaScript 2.0 runtime) on the **viewer request** of the default `*` behavior only: if the last segment of the path has no `.`, the URI becomes `/index.html`. No custom error responses: they apply to the whole distribution and would turn the API errors into `index.html` with `200` |
| Security headers | Response headers policy `live-auctions-web-security-headers` on the default `*` behavior, with origin override on: the CSP string of `apps/web/nginx.conf` copied exactly, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin` and `Strict-Transport-Security: max-age=31536000`. `/api/*` and `/ws*` keep the headers that Nginx on the QA server already adds. If GPW-142 (Sentry) is merged first, its `https://*.sentry.io` in `connect-src` is copied too |
| CloudFront distribution (landing) | Its own bucket with OAC, default root object `index.html` |

**Steps**

1. Build `apps/web` with `VITE_API_MODE=http` and upload `dist/` by hand from the AWS console, to understand every piece.
2. Create the web distribution with both origins and the three behaviors, and add its URL to `APP_CORS_ALLOWED_ORIGINS` on the QA server.
3. Build the landing with the CMS running (Astro reads Strapi at build time) and publish it the same way.
4. Automate the web upload in `.github/workflows/deploy-web-s3.yml`, called on push to `test`; the AWS Academy credentials come from the `qa` environment secrets, which expire with each lab session.
5. Document the buckets, the distributions, the cost and how to delete them in `infra/aws/README.md`.

**Risks**

| Risk | Mitigation |
|---|---|
| The lab credentials expire and the CI job fails | The job fails with a clear message; a repo admin refreshes the secrets at the start of each session |
| CloudFront caches an old `index.html` | Invalidate `/*` after each upload; hashed assets can stay cached |
| `/api` or `/ws` blocked by CORS | Add the CloudFront URL to `APP_CORS_ALLOWED_ORIGINS` before testing |
| Lab budget | S3 and CloudFront stay inside the free tier for this traffic; both distributions are disabled and deleted after the review |
| The CSP of CloudFront drifts from the one in `nginx.conf` | Criterion 10 compares both with `curl -I`; any change to the CSP in `nginx.conf` must be copied to the response headers policy in the same pull request |

## Tasks

- [x] Spec approved by the Product Owner
- [x] Web bucket and distribution created by hand; criteria 1, 4, 5, 8, 9 and 10 checked with `curl`
- [ ] Criteria 2 and 3 checked in the browser (sign in, bid, two windows)
- [ ] Landing bucket and distribution; criterion 7 checked (proposed for Sprint 4, see below)
- [x] CI job for the web upload and invalidation
- [ ] Criterion 6 checked on the first push to `test` after this change
- [x] `infra/aws/README.md` updated (details in `infra/aws/cloudfront/README.md`)
- [ ] Evidence (screenshots of HTTPS, `/api` 200 and `/ws` 101) attached to GPW-138

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Open the CloudFront URL; the padlock shows a valid certificate | Manual |
| 2 | Register, sign in and bid; DevTools Network shows `/api/*` 200 or 201 | Manual |
| 3 | Two windows; DevTools shows `/ws` 101 and the bid appears in the other window | Manual |
| 4 | Reload `/auctions/<id>` | Manual |
| 5 | `curl -I https://<bucket>.s3.amazonaws.com/index.html` returns 403 | Manual |
| 6 | Push to `test`; the job is green and the new version is visible | CI + manual |
| 7 | Open the landing CloudFront URL | Manual |
| 8 | `curl -i https://<distribution>.cloudfront.net/api/auctions/00000000-0000-0000-0000-000000000000` returns `404` with `NOT_FOUND` | Manual |
| 9 | `curl -I https://<distribution>.cloudfront.net/assets/missing.js` returns `404` | Manual |
| 10 | `curl.exe -I https://<distribution>.cloudfront.net/` and `curl.exe -I http://<QA server>:8091/` show the same CSP and security headers; CloudFront adds `Strict-Transport-Security` | Manual |

## Implementation notes (changes from the approved plan)

| Plan | What was built | Why |
|---|---|---|
| Add the CloudFront URL to `APP_CORS_ALLOWED_ORIGINS` on the QA server | CloudFront Function `live-auctions-api-same-origin` on `/api/*` and `/ws*` drops `Origin` only when it equals the distribution host | The QA server is in another AWS account. A same-host request is not cross-site, and any other site keeps its `Origin`, so the API still rejects it (checked: `Origin: https://evil.example` gets `403 Invalid CORS request` on `/api` and `403` on `/ws`) |
| AWS Academy credentials in the `qa` secrets | Resources in the DevOps owner's own AWS account; the CI job uses an IAM role through GitHub OIDC | No key is stored and nothing expires with the lab session, which answers the review note about who refreshes the secrets: nobody needs to |
| Price class *North America and Europe only* | *All edge locations* | Includes South America (Bogotá, Lima); same cost at this traffic |
| Origin 2: the QA load balancer | The EC2 public DNS name on port 8091 | The load balancer is not running |
| Missing `/assets/` file | The bucket policy also grants `s3:ListBucket` to the distribution | Without it S3 answers 403 instead of 404 for a missing file |
| Landing on its own distribution (criterion 7) | Not built in this sprint | It needs the CMS running at build time; proposed as a Sprint 4 task for the Product Owner to decide |

## Out of scope

- A custom domain and an ACM certificate (the `cloudfront.net` certificate is enough for QA).
- Moving PROD to S3: it waits for the instructor's approval of the release.
- AWS WAF in front of CloudFront.

## Open questions for the Product Owner

- None.
