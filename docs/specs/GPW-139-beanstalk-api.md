# GPW-139 — Deploy the API to AWS Elastic Beanstalk (PaaS) from CI

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Steven Morales, 2026-12-09 |
| Jira | GPW-139 |
| Requirements | AWS hosting (requirement 6), PaaS vs IaaS (instructor request) |

## Context

QA runs on an EC2 server that the team configures by hand (IaaS): Docker, Compose, the load balancer and the updates are ours. The instructor asked to also show a PaaS. AWS Elastic Beanstalk takes a Docker Compose bundle and manages the server, the health checks, the logs and the rolling deploys, so the team deploys an application instead of configuring a machine.

The QA EC2 server runs in the AWS Academy lab, which stops when the lab session ends. A Beanstalk environment in Jhon's own AWS account keeps running without the lab, so it also gives the CloudFront web (GPW-138) an API that is up for the review.

## Domain model (DDD)

Not applicable: this task changes where the API runs, not the domain.

## Acceptance criteria

1. **Given** the Beanstalk environment, **when** `GET /actuator/health` and `GET /api/auctions` are called on its URL, **then** both answer `200`, and the environment health in the console is Green.
2. **Given** a push to `test`, **when** the pipeline finishes, **then** Beanstalk runs the API image of that commit (`sha-<commit>` tag) and the environment returns to Green.
3. **Given** the Postman collection of GPW-136, **when** it runs against the Beanstalk URL (SOAP request left out), **then** every test passes.
4. **Given** the CloudFront distribution of GPW-138, **when** its `/api/*` and `/ws*` behaviours point to Beanstalk, **then** a user signs in and bids on the CloudFront URL, and a second window sees the bid live.
5. **Given** the repository and the run logs, **then** no database password or JWT key appears in them: they are Beanstalk environment properties set from GitHub secrets.
6. **Given** the review is over, **then** the environment is terminated and `infra/aws/README.md` says how.

## Contract

| Interface | Change |
|---|---|
| New bundle | `infra/beanstalk/docker-compose.yml`: PostgreSQL 17 with a volume and the API image from Docker Hub, one replica (GPW-110) |
| New CI job | `deploy-api-beanstalk` in `ci-cd.yml`, on push to `test`, after the API image is pushed. AWS access through the GitHub OIDC role of GPW-138 with Beanstalk permissions added |
| Environment properties | `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `APP_JWT_SECRET`, `APP_CORS_ALLOWED_ORIGINS` (the CloudFront URL) |
| CloudFront | Origin `qa-server` replaced by the Beanstalk environment URL (HTTP, port 80) |

## Plan

| Piece | Decision |
|---|---|
| Platform | "Docker running on 64bit Amazon Linux 2023", single instance (no load balancer, so no load balancer cost) |
| Instance | `t3.micro` (free-tier eligible); `t3.small` only if the API runs out of memory |
| Database | PostgreSQL in the same bundle with a Docker volume, as in QA. Amazon RDS is out of scope (cost) |
| Health | Beanstalk health check on `/actuator/health` |
| Deploy | The job writes the image tag into the bundle, zips it, uploads it to the Beanstalk S3 bucket, creates an application version and updates the environment |
| Cost | Paid from the account's free-plan credits, not real money: about USD 0.30 to 0.40 a day for the instance and its public IPv4. The environment runs only from the day before the review until it ends, then it is terminated |

## Tasks

- [ ] Spec approved by the Product Owner.
- [ ] Bundle `infra/beanstalk/docker-compose.yml`.
- [ ] Beanstalk application and environment, with its environment properties.
- [ ] OIDC role permissions and the CI job.
- [ ] CloudFront origin switched; Postman run against Beanstalk.
- [ ] `infra/aws/README.md`: cost, how to stop it and how to terminate it.

## Test plan

| Criterion | Check | Type |
|---|---|---|
| 1 | `curl -i` on both paths; console screenshot | Manual |
| 2 | Pipeline run on `test`; the environment's running version | CI, manual |
| 3 | Postman runner against the Beanstalk environment | Manual |
| 4 | Two windows on the CloudFront URL | Manual |
| 5 | Search the repository and the run log | Manual |
| 6 | The environment no longer listed in the console | Manual |

## Out of scope

- Amazon RDS, a load balancer and auto scaling (cost).
- PROD on Beanstalk.

## Answered questions

- Answered: the database starts empty. Postman registers its own users and auctions, and the demo creates the rest.
