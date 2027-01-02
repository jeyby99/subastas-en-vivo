# QA and PROD on AWS Elastic Beanstalk (GPW-139, GPW-196)

The lab servers of GPW-113 are IaaS: the team installs Docker, writes the Compose file, opens the ports
and updates the machine, and they answer only while an AWS Academy lab session runs. Elastic Beanstalk
is a PaaS: it receives an application bundle (here a Docker Compose file) and takes care of the server,
the security group, the health monitoring, the logs and the switch to each new version.

Both environments run in the team AWS account (Jhon's), so they stay on when the lab session ends.
Each one has a **course domain** that serves the whole app: the web files, `/api` and `/ws`. Behind the
domain, Cloudflare sends the traffic to the fixed IP (an Elastic IP) of the environment.

## What runs

```mermaid
flowchart LR
    U[Instructor and team<br/>browser] -->|HTTPS| DNS[Cloudflare<br/>grupo2qa and grupo2prod<br/>.programacionwebuce.net]
    DNS -->|"QA fixed IP (HTTP 80)"| QA
    DNS -->|"PROD fixed IP (HTTP 80)"| PR
    B[Browser] -->|HTTPS| CF[CloudFront<br/>d3c4b42o70et93.cloudfront.net]
    CF -->|"* (web app)"| S3[(S3 bucket)]
    CF -->|"/api/*, /ws* (HTTP 80)"| QA
    GT[GitHub Actions<br/>push to test] -->|new version| QA
    GM[GitHub Actions<br/>push to main, approved] -->|new version| PR
    subgraph QA[live-auctions-api-qa: one EC2 instance, Elastic IP]
        W1[web Nginx :80] --> A1[api :8080] --> D1[(PostgreSQL 17)]
    end
    subgraph PR[live-auctions-prod: one EC2 instance, Elastic IP]
        W2[web Nginx :80] --> A2[api :8080] --> D2[(PostgreSQL 17)]
    end
```

| | QA | PROD |
|---|---|---|
| Environment | `live-auctions-api-qa` | `live-auctions-prod` |
| Address | `grupo2qa.programacionwebuce.net` | `grupo2prod.programacionwebuce.net` |
| Fixed IP (behind the domain) | `184.196.224.172` | `32.198.246.37` |
| Images | Built from `test` (`sha-<commit>`, first version `qa`) | Built from `main` (`sha-<commit>`, first version `prod`) |
| Deployed by | Job **Deploy QA to Beanstalk**, every push to `test` | Job **Deploy PROD to Beanstalk**, every push to `main`, after the reviewer of the `production` environment approves it |
| GitHub environment and IAM role | `qa`, `live-auctions-web-qa-deploy` | `production`, `live-auctions-prod-deploy` |
| Swagger UI | On once its login is set (GPW-132, [GPW-170](#payments-monitoring-and-api-docs-in-qa-gpw-170)) | Off until PROD has HTTPS (GPW-167) |
| Stripe charge (test mode) and Sentry | On once their properties are set (GPW-170) | Off: no property set |
| Request limits ([GPW-226](#request-limits-gpw-226)) | On: 10 writes and 100 reads a minute per host, 10 bids per user | On, the same |
| Also used by | The CloudFront web app (`/api/*` and `/ws*`) | Nothing else |

Shared by both:

| Resource | Name | Purpose |
|---|---|---|
| Application | `live-auctions` | Groups the versions and both environments |
| Platform | Docker running on 64bit Amazon Linux 2023 | Runs [`docker-compose.yml`](docker-compose.yml) |
| Instance | one per environment, single instance (no load balancer) | `t3.small` (2 GiB): PostgreSQL 256 MiB, API 512 MiB, web 64 MiB. QA used 90 % of the 1 GiB of `t3.micro` with only two containers |
| Versions bucket | `elasticbeanstalk-us-east-1-876875539579` | One zip per deployed version |
| Service role | `aws-elasticbeanstalk-service-role` | Lets Beanstalk read the health data |
| Instance profile | `aws-elasticbeanstalk-ec2-role` | Lets the server send its logs |

Only the web container publishes a port (80). The API and PostgreSQL are reached only inside the
Compose network, and the security group that Beanstalk creates opens port 80 only.

## Addresses

| Environment | Address | Check |
|---|---|---|
| QA | https://grupo2qa.programacionwebuce.net | `curl -i https://grupo2qa.programacionwebuce.net/api/auctions` |
| PROD | https://grupo2prod.programacionwebuce.net | `curl -i https://grupo2prod.programacionwebuce.net/api/auctions` |

These are the official addresses since GPW-202: share these, not an IP. The instructor owns the domain
and its Cloudflare zone.

- **Allowed origins.** Sign-in and bids work on `https://` only if `APP_CORS_ALLOWED_ORIGINS` has the
  domain; without it, every `POST` from the page answers `403`. `create-environment.sh` adds it: run it
  again on an existing environment. The API restarts once, so agree on the moment for PROD.
- **Cloudflare stays in *Flexible* mode** while there is no certificate on the AWS side: the traffic is
  encrypted up to Cloudflare, and plain HTTP from there to the fixed IP. GPW-200 closes this gap.
- **HTTP goes to HTTPS (GPW-121).** Nginx redirects a visitor who came to the domain over HTTP, and sends
  HSTS to the ones over HTTPS. It reads the `CF-Visitor` header of Cloudflare. Do not redirect by
  `$scheme` or `X-Forwarded-Proto`: Cloudflare always calls the server over HTTP, so it would loop.
  - Use `https://` in every tool (Postman, Site24x7). A `POST` to `http://` also gets the redirect, and
    most clients repeat it as `GET`.
  - A browser remembers HSTS for one year, so the domains cannot go back to plain HTTP during the course.
- **Each visitor counts on their own (GPW-226).** The sign-in limit is per address. Nginx takes the address
  of the visitor from `X-Forwarded-For` when the request comes from a server of Cloudflare or CloudFront,
  listed in `apps/web/nginx/real-ip-ranges.conf`. The workflow *Real IP ranges* fails on the first day of
  a month if the lists changed: run `bash infra/nginx/update-real-ip-ranges.sh` and open a pull request.

The fixed IPs still answer, for checks without Cloudflare. They go away with the load balancer of
GPW-200. An Elastic IP stays while the environment exists, also across new versions and restarts. It changes
only if the environment is terminated or rebuilt.

## Secrets

`POSTGRES_PASSWORD` and `APP_JWT_SECRET` are generated by [`create-environment.sh`](create-environment.sh)
with `openssl` inside CloudShell and stored only as **environment properties**, different in each
environment. Beanstalk gives them to Docker Compose in a `.env` file on the server. They are not in
Git, in GitHub or in any log. The CI jobs only change the version, so they never see them.

To read or change them: **Elastic Beanstalk > Environments > (environment) > Configuration >
Updates, monitoring, and logging > Environment properties**.

## Database (GPW-200)

The bundle can run with its own database or with a managed one. Two environment properties decide it:

| Environment | `COMPOSE_PROFILES` | `SPRING_DATASOURCE_URL` | Database |
|---|---|---|---|
| Single instance (QA and PROD today) | `local-db` | not set | The `db` container and its volume, as always |
| Two instances (`create-ha-environment.sh` sets it) | not set | `jdbc:postgresql://<address>:5432/live_auctions?sslmode=require` | Amazon RDS, shared by the instances |

> [!IMPORTANT]
> **Order.** Set `COMPOSE_PROFILES=local-db` in QA and in PROD **before** this version of the bundle
> reaches each one: [download](#create-them-once-each) `create-environment.sh` again, because an older copy
> does not set it, and run it for `qa` (or `prod`). The API restarts once. Without either property the API
> has no database, so the deployment job stops before it changes the environment.

With a managed database, leave `BACKUP_TARGET` empty: RDS makes its own [daily backups](#database-backups-gpw-92).

## Payments, monitoring and API docs in QA (GPW-170)

The bundle passes nine more properties to the api container ([GPW-170](../../docs/specs/GPW-170-qa-integrations.md),
[GPW-237](../../docs/specs/GPW-237-stripe-card.md)).
Each default turns its feature **off**, so an environment that does not set the property runs as
before. Only QA sets them (GPW-171, by the account owner); **PROD sets none of them**: payments stay
off and Swagger UI stays off until PROD has HTTPS (GPW-167, GPW-121).
[`scripts/check-beanstalk-bundle.sh`](../../scripts/check-beanstalk-bundle.sh) checks these defaults
in CI, and both deployments wait for it.

| Property | Default in the bundle | Secret | QA value comes from |
|---|---|---|---|
| `STRIPE_SECRET_KEY` | empty: auctions close without a charge | Yes | Stripe Dashboard, **test mode**, Developers > API keys. Only `sk_test_…`: the API refuses to start with any other key |
| `STRIPE_WEBHOOK_SECRET` | empty: every webhook answers `400` | Yes | Signing secret (`whsec_…`) of the QA endpoint below |
| `STRIPE_PUBLISHABLE_KEY` | empty: nobody can register a card | No | Same page as the secret key, same account. Only `pk_test_…`: the API refuses to start with any other key |
| `SENTRY_DSN` | empty: nothing is sent | Not a password, kept out of Git | Sentry project `live-auctions-api`, Settings > Client Keys (DSN) |
| `SENTRY_ENVIRONMENT` | `qa` | No | Default. An environment that sets `SENTRY_DSN` and is not QA must set it too (PROD: `prod`) |
| `APP_DOCS_ENABLED` | `false`: `/api/docs` answers `404` | No | `true` (already set by `create-environment.sh qa`) |
| `APP_DOCS_USER` | empty | No | A user name chosen by the account owner |
| `APP_DOCS_PASSWORD` | empty | Yes | `openssl rand -base64 24`, run in CloudShell, so it never leaves the account |
| `APP_SOAP_ADDRESS` | empty: the WSDL has the address of the request, which behind CloudFront is the server | No | Public address of the SOAP service (GPW-158): `https://grupo2qa.programacionwebuce.net/api/soap` |
| `APP_MONITORING_STARTUP_CHECK` | `false` | No | `true` for one restart during the Sentry check, then `false` |

One more property is only for an environment with an API Gateway (GPW-200): **`APP_GATEWAY_SECRET`**, the
value of `/live-auctions/<env>/gateway-secret` in Parameter Store. With it, the API counts the failed
sign-ins of each visitor by the address that the gateway writes. Without it, the API sees one address
for all of them, and 20 failed sign-ins block everybody for 15 minutes. `create-gateway.sh --apply` sets it.

> [!IMPORTANT]
> **Order in QA.** `create-environment.sh qa` already sets `APP_DOCS_ENABLED=true`, and with docs on
> the API refuses to start without `APP_DOCS_USER` and `APP_DOCS_PASSWORD`. Set both (GPW-171)
> **before** the first version of this bundle reaches QA, or the API of QA does not start and the
> deployment job fails. To go back: deploy the previous version, or set `APP_DOCS_ENABLED=false`.

Where each piece lives:

```mermaid
flowchart LR
    S[Stripe Dashboard<br/>test mode] -->|"sk_test_, whsec_<br/>private channel"| P
    Y[Sentry projects] -->|"API DSN<br/>private channel"| P
    P[Beanstalk environment properties<br/>QA only, set by the account owner] -->|".env on the server"| C[docker-compose.yml<br/>api service]
    C --> A[Spring Boot API]
    G[GitHub repository variables<br/>VITE_API_BASE_URL_QA, VITE_SENTRY_DSN_QA] -->|build time| W[QA web, APK, Windows app]
    A -->|errors| Y
    S -->|"signed webhook, HTTPS<br/>CloudFront /api/webhooks/stripe"| A
```

- **Stripe webhook endpoint (test mode):** `https://d3c4b42o70et93.cloudfront.net/api/webhooks/stripe`,
  events `payment_intent.succeeded`, `payment_intent.payment_failed` and, from GPW-237,
  `setup_intent.succeeded` (without it no card is ever verified). Stripe needs HTTPS, so it
  uses the CloudFront address, never the fixed IP. PROD has no CloudFront, and Cloudflare would probably
  block Stripe on its domain: see [Cloudflare](../../docs/security/cloudflare.md#payments-in-prod-need-a-way-in-for-stripe).
- **Allowed origins:** QA already accepts the Android (`https://localhost`) and Windows (`app://web`)
  apps (GPW-196); nothing to change for GPW-170.
- **Use the CloudFront address for the docs login.** The fixed IP is plain HTTP, so HTTP Basic would
  travel unencrypted there.
- The values go from whoever creates them to the account owner through a private channel only, never
  in the team chat, Jira, Confluence, Git or screenshots. The deployment jobs never read them.

Checks in QA, after the properties and the promotion to `test`:

```bash
QA=https://d3c4b42o70et93.cloudfront.net
curl -i "$QA/api/docs"                                      # 401 and WWW-Authenticate: Basic
curl -i -u "<docs user>" "$QA/api/docs/index.html"          # 200 (curl asks for the password)
curl -i -H "Authorization: Bearer <JWT>" "$QA/api/docs"     # 401: a user token does not open the docs
curl -i -X POST "$QA/api/webhooks/stripe" -d '{}'           # 400: no Stripe-Signature, nothing changes
```

The end-to-end checks (a paid auction, Sentry events, the apps) are in the test plan of the spec.
To turn one feature off in QA without a new version, clear its property: empty `STRIPE_SECRET_KEY`,
`APP_DOCS_ENABLED=false` or empty `SENTRY_DSN`.

## Request limits (GPW-226)

The API limits each host (client IP) to 10 writes and 100 reads a minute, and each user to 10 bids a
minute, and answers `429 TOO_MANY_REQUESTS` with `Retry-After` above that ([spec](../../docs/specs/GPW-226-request-limit.md)).
Four optional properties change it; without them the bundle uses these defaults:

| Property | Default | Use |
|---|---|---|
| `APP_RATE_LIMIT_ENABLED` | `true` | `false` turns every limit off |
| `APP_RATE_LIMIT_WRITES_PER_HOST` | `10` | Register, sign in, publish and bid together |
| `APP_RATE_LIMIT_BIDS_PER_USER` | `10` | Bids of one signed-in user, from any host |
| `APP_RATE_LIMIT_READS_PER_HOST` | `100` | Every `GET /api/**`, and SOAP (GPW-158) |

**Classroom demo in QA.** The whole lab goes out through one public address, so it shares one host
limit. For the session, set `APP_RATE_LIMIT_WRITES_PER_HOST=300` and `APP_RATE_LIMIT_READS_PER_HOST=3000`
(Configuration > Updates, monitoring and logging > Environment properties; the API restarts once), set them
back after it, and record both changes in the release checklist.

**Postman in QA.** The collections send their writes in a few seconds from one computer, so run them with a
delay of 6.5 s between requests: Postman's *Delay* field, or `newman run ... --delay-request 6500`.

With two instances, both count together in Valkey (GPW-150). Without `APP_VALKEY_URL`, each instance counts
on its own.

## Create them (once each)

1. Sign in to the AWS console of the account, region **us-east-1**, and open **CloudShell**.
2. Run, for the environment you need:

   ```bash
   curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/create-environment.sh
   bash create-environment.sh qa     # or: bash create-environment.sh prod
   ```

3. Wait until **Health** is **Green** (5 to 10 minutes). The script prints the fixed IP. It also adds
   that IP, the course domain and the origins of the Android (`https://localhost`) and Windows (`app://web`) apps to the
   allowed origins of the API, and creates the GitHub deploy role of the environment,
   which can only deploy that environment and the one with two instances (GPW-200).

Running it again on an existing environment only refreshes the allowed origins, the
[local database](#database-gpw-200) property and the deploy role.

## Deploy

[`deploy-api-beanstalk.yml`](../../.github/workflows/deploy-api-beanstalk.yml) runs after the images are
on Docker Hub:

1. Writes the tags `sha-<commit>` of the web and API images into `docker-compose.yml` and zips it. If
   the push changed nothing in the API, the API keeps the environment tag (`qa` or `prod`).
2. Gets temporary AWS credentials through OIDC (no AWS keys in GitHub). The trust policy of each role
   accepts GitHub's immutable subject; see [Deployment (CI)](../aws/cloudfront/README.md#deployment-ci).
3. Stops if the environment has no [database](#database-gpw-200) property. Then uploads the zip,
   creates the application version and switches the environment to it.
4. Fails if Beanstalk rolled back to the previous version or if one server still runs it, then checks
   `/health` and `/api/auctions` on the fixed IP.

### Deploy to the environment with two instances (GPW-200)

Three repository variables (Settings > Secrets and variables > Actions > Variables) move the deployment
without a change in the code. While they do not exist, it goes to the current environment. For PROD the
names end in `_PROD`.

| Variable | Value | When |
|---|---|---|
| `BEANSTALK_ENVIRONMENT_QA` | `live-auctions-qa-ha` | Just before the final copy of the data. Merge nothing into `test` until that copy ends |
| `APP_DOMAIN_QA` | `grupo2qa.programacionwebuce.net` | When the domain points to the new environment. The job then checks `https://<domain>/health/api` |
| `API_GATEWAY_URL_QA` | The address of the API Gateway, `https://...` | Before `/api` is closed on the load balancer, or the job fails with `403` |

Before the first one, the account owner runs `create-environment.sh` again: it lets the deploy role reach
the new environment. To go back, delete the three variables. A deployment starts the API of its
environment, so never deploy to one that must stay stopped.

**Roll back:** Elastic Beanstalk > Applications > live-auctions > Application versions, select an
earlier version, **Actions > Deploy** to the environment. The database volume is kept.

## Environment with two instances (GPW-200)

[`create-ha-environment.sh`](create-ha-environment.sh) creates `live-auctions-qa-ha` or `live-auctions-prod-ha`:
two instances in two zones behind an Application Load Balancer. The current environment keeps serving and
does not change. The account owner runs it in CloudShell, in this order (for the whole move, see
[QA: every step in order](#qa-every-step-in-order)):

1. Confirm the credit, the plan and its expiry date, and take a checked [backup](#database-backups-gpw-92).
2. Set `COMPOSE_PROFILES=local-db` in the current environment, and then deploy a version of the bundle that
   accepts another database. Without that version the script stops.
3. Run `create-data-services.sh`, which creates the shared database and cache.
4. Create the environment:

```bash
curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/create-ha-environment.sh
bash create-ha-environment.sh qa            # what is missing and the cost; creates nothing
bash create-ha-environment.sh qa --apply    # creates it, 10 to 15 minutes
```

It prints the record that the instructor adds to Cloudflare to validate the certificate. When it is issued,
run the last command again: it adds HTTPS to the load balancer.

- **Keys:** the new environment gets the properties of the current one, without printing them. Only the
  ones of the database change, and `APP_VALKEY_URL` is added.
- **Read replica (GPW-227):** [`create-read-replica.sh`](create-read-replica.sh) `qa --apply` creates it, sets
  `APP_READ_DATASOURCE_URL` and checks that the queries of the auctions answer with `X-Read-Source: replica`. Run it
  when the new environment already serves the domain: the servers restart, and it refuses to start an API that
  `move-data.sh` stopped. It costs about USD 0.46 a day. `--off` sends the queries to the primary again, and
  `scale-down.sh` deletes the replica.
- **Live events (GPW-150):** each instance sends its events to the others through Valkey, at `APP_VALKEY_URL`.
  If Valkey stops, bids still work and each buyer sees only the ones of their own instance, until they reload
  or Valkey is back.
- **Limits (GPW-150):** the request limit and the two sign-in limits count once for all the instances, also in
  Valkey. If it stops, each instance counts on its own and the log has one warning every 5 seconds at most.
- **Its own role:** `live-auctions-qa-server` or `live-auctions-prod-server`, also as instance profile. Its
  servers can add backups only in the folder of their environment, and cannot replace the versions that
  Beanstalk deploys. The current environments still share `aws-elasticbeanstalk-ec2-role`, which can write in
  both folders, so PROD is separate from QA only when the current ones are terminated.
- **Not public yet.** Its database is empty until the data is copied, and the domain still points to the
  current environment. Its own address has no HTTPS: sign in there only with test accounts.
- **On the domain, visitors share their limits until the web calls the gateway.** Nginx does not know the load
  balancer, so the API sees the address of Cloudflare. Do steps 10 and 11 of the order below soon after step 9.

### QA: every step in order

The whole move of QA. Jhon runs the scripts in CloudShell, **us-east-1**, and downloads each one again just
before: they change. Without `--apply` they only say what they would do, so run them that way first. Nothing
here has run in AWS yet, so there are no real times: write down the ones you see.

| # | Who and what | It is right when | To go back |
|---|---|---|---|
| 1 | Jhon: `enable-backups.sh qa`, **the day before**: the first copy is at 03:00. The API restarts. Then `restore-backup.sh qa` | It prints the rows of each table | Nothing to undo |
| 2 | Jhon: the credit, the plan and its expiry date. Under USD 20 of margin, stop (GPW-199, point 10) | Joel has the three values | - |
| 3 | Jhon: `create-environment.sh qa`, once [#235](https://github.com/jeyby99/subastas-en-vivo/pull/235) is in `dev`. The API restarts | `COMPOSE_PROFILES` is `local-db` in the environment properties | Nothing to undo: the old bundle ignores it |
| 4 | Joel: promotion to `test` with that pull request | *Deploy QA to Beanstalk* is green and the auctions are still there | Deploy the previous version |
| 5 | Jhon: `create-data-services.sh qa --apply` | It prints the addresses of the database and the cache | See below |
| 6 | Jhon: `create-ha-environment.sh qa --apply`. Send Joel the record that it prints: the instructor adds it to Cloudflare. When the certificate is `ISSUED`, run it again | `Ready`, and the second time also `adding HTTPS` | See below |
| 7 | Jhon: `create-gateway.sh qa --apply`. Send Joel the address, which ends in `/qa` | `Ready` | See below |
| 8 | Jhon: `move-data.sh qa --apply`, a trial. QA stops for some minutes | The rows are the same, and QA works again | It undoes itself |
| 9 | **With the instructor available.** Joel: `BEANSTALK_ENVIRONMENT_QA`, and no promotion until this step ends. Jhon: `move-data.sh qa --apply --replace --final`. **QA is down until** the instructor points the domain to `live-auctions-qa-ha.us-east-1.elasticbeanstalk.com` and sets its SSL mode to *Full (strict)*. Jhon: the origins of CloudFront, `/api/*` to the gateway (path `/qa`) and `/ws*` to the domain | `/health/api` answers on the domain, and the auctions are there | `move-data.sh qa --apply --replace --final --back`, the domain, its SSL mode and the origins as before, and delete the variable |
| 10 | Joel: `APP_DOMAIN_QA`, `API_GATEWAY_URL_QA` and the [addresses of the web and the apps](../../docs/ci-cd/README.md#api-of-each-environment). Then a promotion to `test` | The deployment is green, and the browser calls `execute-api` | Put the variables back as they were and deploy again |
| 11 | Jhon: `create-gateway.sh qa --close` | `Done`. Then a bid in the web, the apps and CloudFront, and a test charge | `create-gateway.sh qa --open` |
| 12 | Jhon: `enable-alerts.sh qa` again. Everybody: the release checklist, also with one instance stopped | The checklist passes | - |
| 13 | Jhon: [`close-load-balancer.sh`](#close-the-load-balancer-gpw-147) `qa --apply` | `Done`. Then the web, the apps, CloudFront and a test charge again | `close-load-balancer.sh qa --open` |

- **Do steps 6 and 7 before 8.** The trial leaves the new API stopped, so both scripts would fail after it. Do
  not start it to fix that: with both running, each one closes the same auctions and charges them.
- **If a script stops halfway**, read its last line and run it again: it skips what exists.
- **It costs money from step 5:** about USD 0.77 a day the database and the cache, and from step 6 about
  USD 2.07 more, besides the USD 0.65 of the current environment. Stopping the app does not stop the cost.
- **To give up before step 9:** the domain has not moved, so QA does not notice. If the API of the new
  environment runs, terminate `live-auctions-qa-ha` in the console. Then `scale-down.sh qa --apply` deletes
  the rest.
- **The read replica (GPW-227) goes after step 9:** `create-read-replica.sh qa --apply`. Without it, the queries read
  the primary.
- **Terminate `live-auctions-api-qa` only after the checklist passes.** It is the way back, and it has the old data.

### PROD: what changes (GPW-201)

PROD follows the same order, with `prod` in each command, and **only after QA passes the release checklist with
two instances, also with one stopped**. If QA does not pass it, PROD stays as it is. These are the differences:

| Step of QA | In PROD |
|---|---|
| 1, backup | 1.1.0 has no backup files, so PROD needs the beta first. Then `enable-backups.sh prod`, and the next day `restore-backup.sh prod` |
| 2, credit | Look at it again. Both environments together use about USD 6 a day, and USD 20 of margin is still the limit |
| 3 and 4, profile of the database | `create-environment.sh prod` **before** the merge into `main` that brings [#235](https://github.com/jeyby99/subastas-en-vivo/pull/235), or the deployment stops. The instructor approves that merge, and Joel approves the `production` environment |
| 6, certificate | Another record for the instructor: the one of `grupo2prod.programacionwebuce.net` |
| 8, trial | PROD stops for some minutes: tell the team and the instructor before |
| 9, the real move | `BEANSTALK_ENVIRONMENT_PROD`, and no merge into `main` until it ends. The domain goes to `live-auctions-prod-ha.us-east-1.elasticbeanstalk.com`, also in *Full (strict)*. There is no CloudFront to change. Tell the instructor that the fixed IP `32.198.246.37` is no longer PROD |
| 10, gateway | `APP_DOMAIN_PROD`, `API_GATEWAY_URL_PROD` and the addresses of the web and the apps. They enter **with the next merge into `main`**, because only that push builds the web of PROD with the real API. So PROD needs one more pull request approved by the instructor |
| 11, close `/api` | The same, without CloudFront and without a test charge: PROD has no Stripe keys |
| 12, checks | The read-only ones of [Check them](#check-them). **Never Postman.** The sign-in, the bid and the closing that GPW-201 asks for stay in the PROD database: do them once by hand, if the Product Owner agrees |

- **Prepare the merge of step 10 before step 9.** PROD already works with two instances after step 9, and `/api`
  answers on the domain until step 11. But until the web calls the gateway, visitors share their limits: 10 writes
  a minute, and 20 failed sign-ins block everybody for 15 minutes.
- **Two zones for the database** and the read replica are optional, about USD 0.46 a day each. They are the first
  to go if the credit is short (GPW-199, point 10).
- **Swagger UI, at the end:** set `APP_DOCS_USER` and `APP_DOCS_PASSWORD` in `live-auctions-prod-ha`, and
  `APP_DOCS_ENABLED=true` in the same change. Without the login, the API does not start.
- **To go back:** the same commands as in QA, with `prod`, and the domain to the fixed IP in *Flexible* mode.

## Database backups (GPW-92)

Every day at 03:00 (Ecuador) the server copies its database with `pg_dump` to a private S3 bucket,
which keeps the copies of the last 7 days ([spec](../../docs/specs/GPW-92-database-backups.md)). It is off
until the account owner turns it on, once per environment, in CloudShell:

```bash
for f in enable-backups restore-backup; do
  curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/$f.sh
done
bash enable-backups.sh qa    # or prod; the app restarts, so agree on the time first
bash restore-backup.sh qa    # the next day, and at least once per sprint
```

`restore-backup.sh` restores the newest copy into a temporary database, prints the rows of each table
and the time it took, and fails if the copy is older than 25 hours. QA and PROD do not change.

To put a copy in a server, for example after losing one, follow the [recovery guide](../../docs/release/recovery-guide.md): it uses
[`restore-server.sh`](restore-server.sh).

- **The copies have personal data** (e-mails and password hashes): only the account owner reads them.
  The servers can add copies, not read or delete them. The bucket keeps the old version of an expired
  copy for 7 more days, so the data is stored for up to 14 days.
- **On Amazon RDS (GPW-200)** leave `BACKUP_TARGET` empty: RDS makes its own daily backups. For a copy by
  hand, `BACKUP_TARGET=s3://<bucket>/<qa|prod> backup-database` on a server copies the RDS database.
- **If a copy is missing:** read the log of the server (**Logs > Request logs**, or
  `journalctl -u backup-database` on the server).

### Moving the data to another database (GPW-200)

Each server has three commands, for root. They use the managed database of `SPRING_DATASOURCE_URL` or,
without it, the `db` container, so the same ones serve to move to RDS and to go back:

| Command | What it does |
|---|---|
| `backup-database` | Copies the database to S3 (needs `BACKUP_TARGET`) |
| `restore-database [--replace] < copy.dump` | Puts a copy in the database, in one transaction, and prints the rows of each table |
| `count-rows` | Prints the rows of each table, to compare the two databases |

1. Agree on the time: nobody can use the environment meanwhile. Stop the `api` container of every server
   of both environments. What is written after the copy is lost.
2. Copy the old database, restore it in the new one, and compare `count-rows` in both.
3. Start the API of the new environment (Flyway checks the schema) and test it before moving the domain.

`restore-database` refuses a database that already has data. `--replace` **deletes that data**: use it only
to repeat a move, or to go back.

## Managed database and cache (GPW-200)

High availability needs one database and one cache for both instances ([GPW-199](https://github.com/jeyby99/subastas-en-vivo/pull/183)).
[`create-data-services.sh`](create-data-services.sh) creates them. **Nothing in AWS changes before** the
account owner confirms the credit, the plan and its expiry date, and QA has a checked backup. Then, in CloudShell:

```bash
curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/create-data-services.sh
bash create-data-services.sh qa            # what is missing and the cost; creates nothing
bash create-data-services.sh qa --apply    # creates it, 10 to 15 minutes
```

- **Only the instances reach them.** The instances of the new environment use the security group
  `live-auctions-<env>-app`; the database and the cache accept connections from that group only.
- **The password is never printed.** It is generated there and stored encrypted in Parameter Store, in
  `/live-auctions/<env>/database-password`.
- **If AWS rejects the 7 days of backups** or a service because of the account plan, stop: that is part
  of the credit check, not something to work around.
- **PROD in two zones (Multi-AZ)**, only if the credit check of GPW-199 allows it (about USD 0.46 more a
  day): `aws rds modify-db-instance --db-instance-identifier live-auctions-prod --multi-az --apply-immediately`.
- **They cost money while they exist**, also with the app stopped. The database is protected against
  deletion; the steps to remove both after the grading come with `scale-down.sh` (GPW-199, point 11).

## Move the data to the environment with two instances (GPW-200)

[`move-data.sh`](move-data.sh) copies the database of the current environment to the new one, compares the
rows of every table, and can go back. The account owner runs it in CloudShell, at a time agreed with the
team: the API of **both** environments stops for a few minutes. If something fails, the origin starts again.

```bash
curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/move-data.sh
bash move-data.sh qa                             # what it would do; changes nothing
bash move-data.sh qa --apply                     # a trial
bash move-data.sh qa --apply --replace --final   # the real one; then move the domain at once
```

- **`--replace` deletes the data of the destination**, after copying it to the folder `<env>-replaced` of the
  bucket. To go back with the new data: `--apply --replace --final --back`. The script copies only from the
  environment that has the good data: a final move writes its name in Parameter Store, in
  `/live-auctions/<env>/current-environment`.
- **`--final`** leaves the API of the origin stopped, so that nobody writes there after the copy. **Before it,**
  change the environment that `ci-cd.yml` deploys to: a deployment starts the old API again. **Right after it,**
  move the domain and, in QA, the origins `/api/*` and `/ws*` of CloudFront, which also carry the Stripe webhook.
- **It needs** the backups turned on, the same version in both environments, and a version with
  `restore-database` on the servers.
- **Permission:** the servers accept no remote commands. The script lets the roles of both environments
  receive them and removes it at the end. The current QA and PROD share one, so PROD has it too meanwhile. It
  gives no access to passwords.
  The first time, the servers can take up to an hour to answer: the script then says that nothing changed.
- **A trial leaves the API of the destination stopped.** With both running, each one would close the same
  auctions and charge them with its own key. Start it only to test, away from the end of an auction.

## Alerts by e-mail (GPW-127, GPW-91)

[`enable-alerts.sh`](enable-alerts.sh) sends the logs of the environment to CloudWatch and e-mails the team in
four cases. The subject of the e-mail has the name of the alarm:

| Alarm (`qa` or `prod` in the name) | It fires with, in 5 minutes | Task |
|---|---|---|
| `live-auctions-qa-failed-sign-ins` | 20 `SIGN_IN_FAILED` lines | [GPW-127](../../docs/specs/GPW-127-failed-login-alerts.md) |
| `live-auctions-qa-charge-failed` | 1 `CHARGE_FAILED` line | GPW-91 |
| `live-auctions-qa-error-rate-high` | 1 `ERROR_RATE_HIGH` line: at least 20 requests and more than 5% of them failed | GPW-91 |
| `live-auctions-qa-bid-limit-repeated` | 1 `BID_LIMIT_REPEATED` line: a user passed the bid limit in 3 different minutes of the last 10. **It is a sign to check, not a proof of abuse:** in a classroom everybody shares one address and its limit | GPW-91 |

The account owner runs it once per environment, in CloudShell:

```bash
curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/enable-alerts.sh
bash enable-alerts.sh qa <e-mail> <e-mail>...   # or prod; the app may restart, so agree on the time first
bash enable-alerts.sh qa --test                 # when everybody has confirmed the message of AWS
```

- **The test** fails to sign in 20 times in QA, waits for the lines and then for the alarm. It says which
  part does not work. It takes up to 15 minutes, and CloudShell cannot sign in to QA for 15 minutes.
- **The logs in CloudWatch have the IP of the visitors**, because the access log of Nginx goes to the same
  place as the log of the API. AWS deletes them after 14 days.
- **Run it again** after the move to the environment with two instances (GPW-200): it follows the one in use.
  Run it again also to add the alarms of GPW-91 where the one of GPW-127 is already on: that one stays the same.
- **An alarm sends one e-mail when it fires**, not one for each line. Two charges that fail in the same minutes
  give one e-mail, so read all the lines. In CloudShell, `<log>` is the group that ends in `stdouterr.log`:

  ```bash
  aws logs filter-log-events --log-group-name <log> --filter-pattern '"event CHARGE_FAILED"' \
    --start-time "$(date -d '1 hour ago' +%s)000" --query 'events[].message'
  ```

### Testing the alarms of GPW-91 in QA

`--test` covers only the failed sign-ins. Each of these alarms goes back to OK by itself in some minutes.

- **Failed charge:** register the Stripe test card `4000 0000 0000 0341`, which is accepted and later declined.
  Win an auction with it and wait for the close.
- **Error rate:** agree on the time first, because QA stops working for some minutes. On the server, stop the
  database, ask for the auctions 30 times and start the database again. Each request may wait 30 seconds. With
  a managed database there is no `db` container, so test it before the move:

  ```bash
  db=$(sudo docker ps -q --filter label=com.docker.compose.service=db)
  sudo docker stop "$db"
  for i in $(seq 30); do curl -s -o /dev/null -w '%{http_code}\n' http://localhost/api/auctions & done; wait
  sudo docker start "$db"
  ```

  The answers must be `500`. The API writes the line in the next minute, and the e-mail comes some minutes later.

- **Repeated bid limit:** with the token of a buyer, send 11 bids in one minute, and do it again in 2 more minutes.
  From the 11th the answer is `429`, and the third minute writes the line. That user gives no other in 10 minutes.

### Cost of the alarms

CloudWatch gives 10 alarms and 10 metrics of our own for free in the whole account.

| | Alarms | Metrics |
|---|---|---|
| QA and PROD, 4 each | 8 | 8 |
| With a load balancer in both (GPW-200): Beanstalk normally adds 2 alarms to each | 12 | 8 |

Only the last case passes the limit: 2 alarms, about US$0.20 a month. Each extra metric would cost US$0.30.

## Team access

Nobody signs in with the owner's account. A teammate who needs the console gets an IAM user of their
own, with MFA and no access keys, in the group `live-auctions-devops` that
[`team-access.sh`](team-access.sh) creates:

```bash
bash team-access.sh add <user-name>
```

The teammate changes the one-time password on the first sign-in and must turn on MFA before anything
else works. The MFA device must have the same name as the IAM user: each user can manage only that one. The group can see both environments, read their logs and restart the app, read the web
bucket and invalidate the CloudFront cache. It cannot change or terminate an environment, touch IAM or
see billing. CloudTrail records every action under the teammate's name. Changes to the app go through
the pipeline.

**The group cannot read the environment properties**, because they hold the database password and the
JWT and Stripe keys. AWS's `AWSElasticBeanstalkReadOnly` policy does show them, so the script denies
the calls that return them, or that may keep a copy: the environment settings, the CloudFormation
stacks, the CloudTrail history and the saved configurations. The **Configuration** page of the
console therefore gives an error to the group; the account owner reads and changes it. A group
created before this rule gets it when the account owner runs `bash team-access.sh` again.

## API Gateway of the environment with two instances (GPW-200)

[`create-gateway.sh`](create-gateway.sh) puts an API Gateway in front of `/api`, with at most 50 requests a
second. The account owner runs it in CloudShell when the load balancer already has HTTPS. It also gives the
API the secret of the gateway, which restarts its servers:

```bash
curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/create-gateway.sh
bash create-gateway.sh qa            # what is missing; creates nothing
bash create-gateway.sh qa --apply    # creates it and prints its address
bash create-gateway.sh qa --close    # later: /api answers only through the gateway
```

- **`--close` comes last**, when the web and the apps already call the gateway (GPW-205). Before that it
  would leave them without an API: the script checks the web, and you check the apps, CloudFront (with the
  Stripe webhook) and the deployment job, which calls `/api` directly. If it fails or is interrupted, it
  undoes itself. Later, `--open` undoes it. To repeat `--apply` after that, use `--open` first.
- **The address of the client** arrives in `X-Client-Ip`. The API may trust it only with the secret of
  `X-Origin-Verify`, stored in Parameter Store in `/live-auctions/<env>/gateway-secret`.
- **To check in QA first:** AWS documents this private connection without saying if it works with a public
  load balancer like ours. If it does not, `--apply` fails and the old way keeps working; the alternative is
  in [GPW-199](https://github.com/jeyby99/subastas-en-vivo/pull/183), point 1.

### Close the load balancer (GPW-147)

Until this step, who knows the address of the load balancer skips the filters of Cloudflare.
[`close-load-balancer.sh`](close-load-balancer.sh) lets in only Cloudflare, with the list of addresses of this
repository, and the API Gateway. CloudFront enters by the gateway and by the domain, so it needs no rule.

```bash
curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/close-load-balancer.sh
bash close-load-balancer.sh qa            # who can enter now; changes nothing
bash close-load-balancer.sh qa --apply    # closes it, and opens it again if the domain or the gateway fail
bash close-load-balancer.sh qa --open     # undoes it
```

- **Open it before any other script of this page** that works with the environment of two instances, and close it
  again after: `move-data.sh`, `create-gateway.sh`, `create-read-replica.sh`, `restore-server.sh`, `scale-down.sh`
  and the test of `enable-alerts.sh` call the load balancer directly.
- **When Cloudflare changes its addresses,** the monthly workflow opens a pull request with the new list. After
  merging it, run `--apply` again in both environments: it adds the new ones before removing the old ones.
- **Port 80 stays open for Cloudflare.** It uses it for visitors that write `http://`, and Nginx sends them to HTTPS.
- **It has not run in AWS yet.** CI checks it against a pretend AWS, which does not prove that Beanstalk accepts
  the change of security group.

## Check them

```bash
SITE=https://grupo2qa.programacionwebuce.net    # or https://grupo2prod.programacionwebuce.net
curl -i "$SITE/health"          # Nginx of the web container
curl -i "$SITE/health/api"      # the API of that instance and its database (GPW-200)
curl -i "$SITE/api/auctions"    # Nginx, API and database
# 200: the page can sign in. 403: the domain is missing in the allowed origins. It writes nothing
curl -i -X OPTIONS "$SITE/api/auth/login" -H "Origin: $SITE" \
  -H "Access-Control-Request-Method: POST" -H "Access-Control-Request-Headers: content-type"
```

After a restart, `/api` and `/health/api` answer `502` for about a minute while the API starts; `/health`
answers at once.

`/health/api` is the check of the load balancer (GPW-199). It answers `503` when the database fails, and it
does not read the cache or the read replica, because an instance works without them. Until the load balancer
exists, nothing depends on it. The header `X-Instance` of the web says which container answered.

**What to run after a deployment:**

| Environment | Checks |
|---|---|
| QA | The commands above, the full Postman collection and a bid in the browser |
| PROD | **Read-only checks only**: `/`, `/health`, `/api/auctions` and the `/ws` handshake. Never the Postman collection or any test that writes: its folders create users, auctions and bids, which stay in the PROD database |

The `/ws` handshake, which must answer `101 Switching Protocols`, writes nothing:

```bash
curl -i -N --max-time 5 --http1.1 "$SITE/ws" -H "Origin: $SITE" \
  -H "Connection: Upgrade" -H "Upgrade: websocket" \
  -H "Sec-WebSocket-Version: 13" -H "Sec-WebSocket-Key: $(openssl rand -base64 16)"
```

Logs: environment page > **Logs > Request logs > Last 100 lines** (includes the container output). The API writes one JSON object per line. Search for `SIGN_IN_FAILED`, `ACCESS_DENIED` or `RATE_LIMITED` to find security events, or for the `X-Request-Id` of an answer to find every line of that request (GPW-127).

## Cost

Paid from the free-plan credits of the account, not real money. About **USD 0.65 a day** for each
environment on `t3.small` (USD 0.0208 an hour), its public IPv4 address (USD 0.005 an hour) and an
8 GiB disk; about USD 0.37 a day on `t3.micro`. There is no load balancer, no RDS database and no NAT
gateway, which are the expensive parts of a Beanstalk setup. An AWS Budgets alert e-mails the account
owner if a month goes over USD 50.

## After the grading: back to one server (GPW-200)

The load balancer, the managed database and the cache cost about USD 67 a month in each environment, also with
one server. [`scale-down.sh`](scale-down.sh) deletes them. The account owner runs it in CloudShell, in this order:

1. Create the environment with one server again if it was terminated: `create-environment.sh`.
2. Bring the data back: `bash move-data.sh qa --apply --replace --final --back`.
3. Point the domain to the environment with one server and, in QA, the origins of CloudFront. If its IP is new,
   the instructor changes the record.
4. In GitHub, delete `BEANSTALK_ENVIRONMENT_QA`, `APP_DOMAIN_QA` and `API_GATEWAY_URL_QA`, take the gateway out of
   the addresses of the web and the apps, and deploy again.
5. Delete what is left:

```bash
curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/scale-down.sh
bash scale-down.sh qa            # checks that nobody uses it and shows what it would delete
bash scale-down.sh qa --apply    # deletes it, 20 to 30 minutes; it cannot be undone
```

- **It stops before deleting anything** if the data was not brought back, if an address does not reach the
  environment with one server, or if the web still calls the gateway. It cannot check the installed apps.
- **A last copy of the database stays** in RDS > Snapshots, for a few cents a month. The script prints the
  command that deletes it, for when the data has been checked.
- **What is free stays:** certificate, roles, security groups and the secrets of Parameter Store.

## Stop them

**Terminate** deletes the instance, its security group, its Elastic IP and **the database volume**:

1. **Elastic Beanstalk > Environments > (environment) > Actions > Terminate environment**.
2. When both are gone: **Applications > live-auctions > Actions > Delete application** (also deletes
   the versions), and empty and delete the versions bucket if nothing else uses it.
3. **IAM > Roles**: delete `live-auctions-prod-deploy`; on `live-auctions-web-qa-deploy`, detach
   `AdministratorAccess-AWSElasticBeanstalk` and delete the inline policy `only-own-beanstalk-environment`.
   Of the environments with two instances, delete `live-auctions-qa-server` and `live-auctions-prod-server`.
4. In `ci-cd.yml`, remove the job of the terminated environment, or it fails on the next push. The
   GitHub release of that environment (`release-apps`) depends on it.
5. If the CloudFront distribution stays and QA is terminated, point its `/api/*` and `/ws*` behaviors
   back to the lab server (see [`../aws/cloudfront/README.md`](../aws/cloudfront/README.md)).
6. Update the row of the group in the instructor's workbook.

## PaaS compared with the lab servers

| | Lab servers (IaaS, GPW-113) | Beanstalk (PaaS, GPW-139, GPW-196) |
|---|---|---|
| Who installs Docker and updates the system | The team (`bootstrap-al2023.sh`) | AWS (platform version) |
| How a version arrives | SSH, `docker compose pull`, `up -d` | Upload a bundle; Beanstalk switches and rolls back on failure |
| Health and logs | Load balancer health check; `docker logs` over SSH | Health dashboard and logs in the console |
| Flexibility | Anything: several apps, Nginx, ports | One bundle per environment, inside the platform's rules |
| Runs when the lab stops | No | Yes (team account) |
