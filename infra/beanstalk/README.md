# QA and PROD on AWS Elastic Beanstalk (GPW-139, GPW-196)

The lab servers of GPW-113 are IaaS: the team installs Docker, writes the Compose file, opens the ports
and updates the machine, and they answer only while an AWS Academy lab session runs. Elastic Beanstalk
is a PaaS: it receives an application bundle (here a Docker Compose file) and takes care of the server,
the security group, the health monitoring, the logs and the switch to each new version.

Both environments run in the team AWS account (Jhon's), so they stay on when the lab session ends.
Each one has a **fixed IP** (an Elastic IP) that serves the whole app: the web files, `/api` and `/ws`.
Over HTTPS (GPW-121), QA is reached through CloudFront and PROD through its Beanstalk host name with a
Let's Encrypt certificate ([HTTPS](#https-gpw-121)).

## What runs

```mermaid
flowchart LR
    U[Instructor and team<br/>browser] -->|"http://QA IP"| QA
    U -->|"http://PROD IP"| PR
    H[Browser] -->|"HTTPS, PROD host name"| PR
    B[Browser] -->|HTTPS| CF[CloudFront<br/>d3c4b42o70et93.cloudfront.net]
    CF -->|"* (web app)"| S3[(S3 bucket)]
    CF -->|"/api/*, /ws* (HTTP 80)"| QA
    GT[GitHub Actions<br/>push to test] -->|new version| QA
    GM[GitHub Actions<br/>push to main, approved] -->|new version| PR
    subgraph QA[live-auctions-api-qa: one EC2 instance, Elastic IP]
        E1[edge Nginx :80] --> W1[web Nginx :8080] --> A1[api :8080] --> D1[(PostgreSQL 17)]
    end
    subgraph PR[live-auctions-prod: one EC2 instance, Elastic IP]
        E2[edge Nginx :80, :443] --> W2[web Nginx :8080] --> A2[api :8080] --> D2[(PostgreSQL 17)]
        C2[certbot] -.->|certificate| E2
    end
```

| | QA | PROD |
|---|---|---|
| Environment | `live-auctions-api-qa` | `live-auctions-prod` |
| Fixed IP | `184.196.224.172` | `32.198.246.37` |
| Images | Built from `test` (`sha-<commit>`, first version `qa`) | Built from `main` (`sha-<commit>`, first version `prod`) |
| Deployed by | Job **Deploy QA to Beanstalk**, every push to `test` | Job **Deploy PROD to Beanstalk**, every push to `main`, after the reviewer of the `production` environment approves it |
| GitHub environment and IAM role | `qa`, `live-auctions-web-qa-deploy` | `production`, `live-auctions-prod-deploy` |
| HTTPS (GPW-121) | `https://d3c4b42o70et93.cloudfront.net` (CloudFront, GPW-138) | `https://live-auctions-prod.us-east-1.elasticbeanstalk.com` (Let's Encrypt), from the next release to `main` |
| Swagger UI | On (behind its own login, GPW-132) | Off until PROD has HTTPS (GPW-167); then only over HTTPS |
| Also used by | The CloudFront web app (`/api/*` and `/ws*`) | Nothing else |

Shared by both:

| Resource | Name | Purpose |
|---|---|---|
| Application | `live-auctions` | Groups the versions and both environments |
| Platform | Docker running on 64bit Amazon Linux 2023 | Runs [`docker-compose.yml`](docker-compose.yml) |
| Instance | one per environment, single instance (no load balancer) | `t3.small` (2 GiB): PostgreSQL 256 MiB, API 512 MiB, web 64 MiB, edge 64 MiB, certbot 128 MiB. QA used 90 % of the 1 GiB of `t3.micro` with only two containers |
| Versions bucket | `elasticbeanstalk-us-east-1-876875539579` | One zip per deployed version |
| Service role | `aws-elasticbeanstalk-service-role` | Lets Beanstalk read the health data |
| Instance profile | `aws-elasticbeanstalk-ec2-role` | Lets the server send its logs |

Only the edge container publishes ports (80, and 443 for HTTPS). The web app, the API and PostgreSQL
are reached only inside the Compose network. The security group that Beanstalk creates opens port 80;
`create-environment.sh prod` also opens port 443.

## Addresses

| Environment | Address | Check |
|---|---|---|
| QA | http://184.196.224.172 | `curl -i http://184.196.224.172/api/auctions` |
| PROD | http://32.198.246.37 | `curl -i http://32.198.246.37/api/auctions` |

An Elastic IP stays while the environment exists, also across new versions and restarts. It changes
only if the environment is terminated or rebuilt.

## HTTPS (GPW-121)

| Environment | HTTPS address | Certificate | HSTS sent by |
|---|---|---|---|
| QA | https://d3c4b42o70et93.cloudfront.net | AWS (`*.cloudfront.net`) | CloudFront response headers policy ([cloudfront/README.md](../aws/cloudfront/README.md)) |
| PROD | https://live-auctions-prod.us-east-1.elasticbeanstalk.com | Let's Encrypt, for the Beanstalk host name | The `edge` container, port 443 |

How PROD gets it ([`edge/`](edge)):

- The environment property `TLS_DOMAIN` holds the Beanstalk host name. Without it, as in QA, the edge
  serves HTTP only and certbot stays idle.
- `certbot` asks Let's Encrypt for the certificate about 30 seconds after the first start, with the
  HTTP-01 challenge on port 80, and renews it every 12 hours once less than 30 days are left. No
  e-mail address is registered. The certificate lives in the `letsencrypt` volume, so new versions
  keep it; a new instance gets a new one by itself.
- `edge` turns port 443 and the redirect on within five minutes of the certificate appearing, and
  reloads Nginx after each renewal. It adds `Strict-Transport-Security: max-age=31536000` only on 443.
- **The fixed IPs stay on plain HTTP** (the instructor's workbook): no trusted certificate exists for
  a bare IP. Where `TLS_DOMAIN` is set (PROD), `/api/docs` answers `404` over HTTP, so the Swagger
  login never travels in clear text. QA keeps Swagger on its IP and through CloudFront, as before.

Turn it on, once, after the release that carries `edge/` reaches PROD (Jhon or Joel, in CloudShell):

```bash
bash create-environment.sh prod   # opens port 443, sets TLS_DOMAIN and the HTTPS CORS origin
```

Check it:

```bash
H=live-auctions-prod.us-east-1.elasticbeanstalk.com
curl -sI https://$H/ | grep -i strict-transport           # max-age=31536000
curl -s -o /dev/null -w "%{http_code} %{redirect_url}\n" http://$H/   # 301 https://$H/
curl -sI http://32.198.246.37/ | grep -ic strict-transport  # 0: never over HTTP
curl -s -o /dev/null -w "%{http_code}\n" http://32.198.246.37/api/docs/index.html  # 404
```

Cost: nothing. Let's Encrypt is free and port 443 has no charge.

## Secrets

`POSTGRES_PASSWORD` and `APP_JWT_SECRET` are generated by [`create-environment.sh`](create-environment.sh)
with `openssl` inside CloudShell and stored only as **environment properties**, different in each
environment. Beanstalk gives them to Docker Compose in a `.env` file on the server. They are not in
Git, in GitHub or in any log. The CI jobs only change the version, so they never see them.

To read or change them: **Elastic Beanstalk > Environments > (environment) > Configuration >
Updates, monitoring, and logging > Environment properties**.

## Create them (once each)

1. Sign in to the AWS console of the account, region **us-east-1**, and open **CloudShell**.
2. Run, for the environment you need:

   ```bash
   curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/create-environment.sh
   bash create-environment.sh qa     # or: bash create-environment.sh prod
   ```

3. Wait until **Health** is **Green** (5 to 10 minutes). The script prints the fixed IP. It also adds
   that IP and the origins of the Android (`https://localhost`) and Windows (`app://web`) apps to the
   allowed origins of the API, and creates the GitHub deploy role of the environment,
   which can only deploy that environment.

Running it again on an existing environment only refreshes the allowed origins and the deploy role.

## Deploy

[`deploy-api-beanstalk.yml`](../../.github/workflows/deploy-api-beanstalk.yml) runs after the images are
on Docker Hub:

1. Writes the tags `sha-<commit>` of the web and API images into `docker-compose.yml` and zips it. If
   the push changed nothing in the API, the API keeps the environment tag (`qa` or `prod`).
2. Gets temporary AWS credentials through OIDC (no AWS keys in GitHub). The trust policy of each role
   accepts GitHub's immutable subject; see [Deployment (CI)](../aws/cloudfront/README.md#deployment-ci).
3. Uploads the zip, creates the application version and switches the environment to it.
4. Fails if Beanstalk rolled back to the previous version, then checks `/health` and `/api/auctions`
   on the fixed IP.

**Roll back:** Elastic Beanstalk > Applications > live-auctions > Application versions, select an
earlier version, **Actions > Deploy** to the environment. The database volume is kept.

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
the pipeline, and environment properties stay with the account owner.

## Check them

Replace `<IP>` with the address of the environment.

```bash
curl -i http://<IP>/health          # Nginx of the web container
curl -i http://<IP>/api/auctions    # Nginx, API and database
```

After a restart, `/api` answers `502` for about a minute while the API starts; `/health` answers at once.

**What to run after a deployment:**

| Environment | Checks |
|---|---|
| QA | The two commands above, the full Postman collection and a bid in the browser |
| PROD | **Read-only checks only**: `/`, `/health`, `/api/auctions` and the `/ws` handshake. Never the Postman collection or any test that writes: its folders create users, auctions and bids, which stay in the PROD database |

The `/ws` handshake, which must answer `101 Switching Protocols`, writes nothing:

```bash
curl -i -N --max-time 5 --http1.1 http://<IP>/ws -H "Origin: http://<IP>" \
  -H "Connection: Upgrade" -H "Upgrade: websocket" \
  -H "Sec-WebSocket-Version: 13" -H "Sec-WebSocket-Key: $(openssl rand -base64 16)"
```

Logs: environment page > **Logs > Request logs > Last 100 lines** (includes the container output).

## Cost

Paid from the free-plan credits of the account, not real money. About **USD 0.65 a day** for each
environment on `t3.small` (USD 0.0208 an hour), its public IPv4 address (USD 0.005 an hour) and an
8 GiB disk; about USD 0.37 a day on `t3.micro`. There is no load balancer, no RDS database and no NAT
gateway, which are the expensive parts of a Beanstalk setup. An AWS Budgets alert e-mails the account
owner if a month goes over USD 50.

## Stop them

**Terminate** deletes the instance, its security group, its Elastic IP and **the database volume**:

1. **Elastic Beanstalk > Environments > (environment) > Actions > Terminate environment**.
2. When both are gone: **Applications > live-auctions > Actions > Delete application** (also deletes
   the versions), and empty and delete the versions bucket if nothing else uses it.
3. **IAM > Roles**: delete `live-auctions-prod-deploy`; on `live-auctions-web-qa-deploy`, detach
   `AdministratorAccess-AWSElasticBeanstalk` and delete the inline policy `only-own-beanstalk-environment`.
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
