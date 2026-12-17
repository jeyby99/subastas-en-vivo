# Web app on S3 and CloudFront (GPW-138)

The QA web app is also served as static files from Amazon S3 through Amazon CloudFront, over HTTPS:
**https://d3c4b42o70et93.cloudfront.net**. CloudFront sends `/api/*` and `/ws*` to the API on
Elastic Beanstalk (GPW-139, [`../../beanstalk/README.md`](../../beanstalk/README.md)), which keeps
running when the AWS Academy lab stops. The origin of the QA server stays in the distribution, so
the behaviors can point back to it. Spec: [docs/specs/GPW-138-s3-cloudfront.md](../../../docs/specs/GPW-138-s3-cloudfront.md).

```
Browser --HTTPS--> CloudFront d3c4b42o70et93.cloudfront.net
                    |-- /api/*, /ws*  --HTTP :80----> Beanstalk live-auctions-api-qa (API), no cache
                    '-- everything else --OAC-------> S3 bucket live-auctions-web-qa-jhon1209 (private)
```

## Resources

All of them live in the AWS account of the DevOps owner (Jhon Avila), region `us-east-1`, with the
tags `project=live-auctions` and `env=qa`. They are not part of the AWS Academy lab, so they do not
stop when a lab session ends.

| Resource | Name / ID | Purpose |
|---|---|---|
| S3 bucket | `live-auctions-web-qa-jhon1209` | Holds the built files of `apps/web`. Private: Block Public Access on, ACLs off, SSE-S3 encryption |
| CloudFront distribution | `E1GDJOQNXKQWI5` (`live-auctions-web-qa`) | HTTPS address, cache at the edge locations, routing to two origins |
| Origin access control | created with the distribution | CloudFront signs its requests to S3; the bucket policy accepts only this distribution |
| CloudFront Function | `live-auctions-spa-rewrite` ([spa-rewrite.js](spa-rewrite.js)) | Default behavior, viewer request: paths without a file extension get `index.html` |
| CloudFront Function | `live-auctions-api-same-origin` ([api-same-origin.js](api-same-origin.js)) | `/api/*` and `/ws*`, viewer request: drops `Origin` when it is the distribution itself |
| Response headers policy | `live-auctions-web-security-headers` ([security-headers.json](security-headers.json)) | Same CSP and security headers as `apps/web/nginx.conf`, plus HSTS |
| IAM OIDC provider | `token.actions.githubusercontent.com` | Lets AWS trust tokens issued by GitHub Actions |
| IAM role | `live-auctions-web-qa-deploy` | Assumed by the `deploy-web-s3.yml` job; can only write to the bucket and clear this distribution |

### Behaviors

| Path | Origin | Cache policy | Origin request policy | Function |
|---|---|---|---|---|
| `/api/*` | `beanstalk-api`: Beanstalk, HTTP, port 80 (before GPW-139: `qa-server`, port 8091) | `Managed-CachingDisabled` | `Managed-AllViewerExceptHostHeader` | `live-auctions-api-same-origin` |
| `/ws*` | `beanstalk-api`: Beanstalk, HTTP, port 80 (before GPW-139: `qa-server`, port 8091) | `Managed-CachingDisabled` | `Managed-AllViewerExceptHostHeader` | `live-auctions-api-same-origin` |
| `*` (default) | S3 bucket (OAC) | `Managed-CachingOptimized` | none | `live-auctions-spa-rewrite` |

The default root object is `index.html`. There are **no custom error responses**: they apply to the
whole distribution and would turn the API's own 404 answers into `index.html` with status 200.

### Why each piece

- **The bucket policy also grants `s3:ListBucket`** to the distribution. Without it, S3 answers 403
  for a file that does not exist, because it will not tell a caller that cannot list the bucket
  whether the file is there. With it, a missing `/assets/...` file is a real 404, like Nginx.
- **`api-same-origin`**: browsers send `Origin: https://d3c4b42o70et93.cloudfront.net` on POST
  requests and on the WebSocket handshake. The API only accepts the origins in
  `APP_CORS_ALLOWED_ORIGINS`, and the QA server belongs to another AWS account. A same-host request
  is not cross-site, so the function removes that one `Origin`; any other site keeps its `Origin`
  and the API still answers `403 Invalid CORS request`.
- **`AllViewerExceptHostHeader`** forwards the viewer's headers (`Authorization`, the WebSocket
  `Upgrade` headers) but sends the origin's own host name, which is what Nginx on the QA server expects.
- **Price class: all edge locations.** It includes South America, so users in Ecuador are served
  from Bogotá or Lima instead of Miami. With this traffic it costs the same as the cheaper classes.

## Deployment (CI)

`ci-cd.yml` calls [`deploy-web-s3.yml`](../../../.github/workflows/deploy-web-s3.yml) on every push
to `test`, after the E2E and load tests. It does not depend on the SSH deployment job.

1. Builds `apps/web` in `qa` mode with the same data source as the QA image (`VITE_API_MODE_QA`).
2. Gets temporary AWS credentials with **OpenID Connect**: GitHub issues a signed token for the run,
   and AWS trades it for credentials of `live-auctions-web-qa-deploy` that expire after the job.
   The role only trusts the `qa` environment of this repository. The repository uses GitHub's
   immutable subject format, so the trust policy accepts both forms of the claim:
   `repo:jeyby99@342734892/subastas-en-vivo@1466133531:environment:qa` (the one GitHub sends) and
   `repo:jeyby99/subastas-en-vivo:environment:qa`. With only the second one, the job fails with
   *Not authorized to perform sts:AssumeRoleWithWebIdentity*.
3. Uploads `assets/` with `Cache-Control: public, max-age=31536000, immutable` (the file names
   carry a hash) and the rest with `no-cache`, deleting files the new build no longer has.
4. Uploads `manifest.webmanifest` again with `Content-Type: application/manifest+json`, because the
   AWS CLI does not know that extension.
5. Clears the CloudFront cache (`/*`) and checks `/` and `/api/auctions`.

**Credentials: nobody has to refresh anything.** No AWS key is stored in GitHub, and the resources
are not in the AWS Academy lab, so the job keeps working between lab sessions and on the day of the demo.
The bucket, the distribution ID, the role ARN and the URL are plain inputs in `ci-cd.yml`, because
they are not secret and only an admin of the repository can create environment variables.

## Check it

```bash
D=https://d3c4b42o70et93.cloudfront.net
curl -sI $D/ | grep -iE "content-security|strict-transport|x-frame|x-content-type|referrer"
curl -s -o /dev/null -w "%{http_code}\n" $D/auctions/123                  # 200 (index.html)
curl -s -o /dev/null -w "%{http_code}\n" $D/assets/missing.js             # 404
curl -s -w " %{http_code}\n" $D/api/auctions/00000000-0000-0000-0000-000000000000   # 404 NOT_FOUND
curl -s -o /dev/null -w "%{http_code}\n" https://live-auctions-web-qa-jhon1209.s3.us-east-1.amazonaws.com/index.html  # 403
```

## Cost and teardown

S3 and CloudFront stay inside the free tier with this traffic (CloudFront: 1 TB and 10 million
requests a month; S3: a few MB). The functions and policies have no fixed cost.

To remove everything (AWS console, account of the owner):

1. **CloudFront > Distributions > `live-auctions-web-qa` > Disable**, wait until it is deployed, then **Delete**.
2. **CloudFront > Functions**: delete `live-auctions-spa-rewrite` and `live-auctions-api-same-origin`.
3. **CloudFront > Policies > Response headers**: delete `live-auctions-web-security-headers`.
4. **S3 > `live-auctions-web-qa-jhon1209` > Empty**, then **Delete**.
5. **IAM > Roles**: delete `live-auctions-web-qa-deploy`; **IAM > Identity providers**: delete
   `token.actions.githubusercontent.com` if nothing else uses it.
6. Remove the `deploy-qa-s3` job from `ci-cd.yml`, or it fails on the next push to `test`.
