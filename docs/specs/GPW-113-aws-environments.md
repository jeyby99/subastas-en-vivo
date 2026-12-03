# GPW-113 — Provision the AWS QA and PROD environments: EC2, Application Load Balancer and API Gateway

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Joel Paredes |
| Reviewer | Jhon |
| Approved by (Product Owner) and date | |
| Jira | GPW-113 |
| Requirements | Thursday 2026-12-03 delivery: the auction model running in QA and PROD and used from web, Android and desktop. OWASP A02 (`docs/security/owasp.md`) |

## Context

The web, Android and desktop apps need a public API for each environment. The branch model is
dev → test (QA) → main (PROD), and every environment runs the images of GPW-110 with Docker
Compose. This task puts an Application Load Balancer and an Amazon API Gateway HTTP API in front of
the server of each environment, so the API runs as two replicas and the apps get an HTTPS address.

The environments run in the AWS Academy Learner Lab. Its credentials expire with each lab session
(about four hours), and the load balancer costs money even while the lab is stopped (about USD 0.80
per day per environment). So the environment is described in one CloudFormation template and can be
created and deleted from GitHub Actions in a few minutes.

## Domain model (DDD)

Not applicable: this task builds infrastructure and does not change the auction domain.

## Acceptance criteria

1. **Given** the template `infra/aws/live-auctions-environment.yaml` with `EnvironmentName` `qa` or
   `prod`, **when** the stack is created, **then** it creates the security groups, one Application
   Load Balancer, two target groups and one API Gateway HTTP API with a stage named like the
   environment.
2. **Given** a server that already runs the environment, **when** the stack is created with
   `ExistingInstanceId`, **then** the template reuses that server instead of creating one, and its
   other security groups do not change. Without `ExistingInstanceId` it creates one EC2 instance with
   Docker and Docker Compose (`bootstrap-al2023.sh`).
3. **Given** the security groups of the stack, **then** they let only the load balancer reach the web
   and API ports of the server (QA 8091, 8181-8182; PROD 8092, 8281-8282), and open SSH only to the
   CIDRs passed in `SshCidr1` to `SshCidr4`. On a reused server, its own groups are not changed, so
   the owner checks that they do not open those ports to the internet (see *Open questions*).
4. **Given** the load balancer, **then** `/api/*`, `/ws`, `/ws/*` and `/actuator/health` go to the
   target group of the two API replicas (health check `/actuator/health`) and everything else goes to
   the web app (health check `/health`).
5. **Given** the API Gateway stage, **then** `ANY /api/{proxy+}` and `GET /actuator/health` are
   proxied to the load balancer of the same environment, with throttling (50 requests per second,
   burst 100, set by parameters).
6. **Given** the **AWS environment** workflow with `environment` and `action` = `create`, **when** it
   runs, **then** it creates or updates `live-auctions-<env>`, configures the API CORS origins on the
   server and waits until the web app answers through the load balancer and the API answers through
   API Gateway. The run summary shows `ApiGatewayUrl` and `LoadBalancerUrl`.
7. **Given** the same workflow with `action` = `delete`, **then** the stack is deleted, the server
   and its containers keep running, and no load balancer or API named `live-auctions-<env>` is left.
8. **Given** expired lab credentials, **when** the workflow runs, **then** it stops at the first AWS
   call with a message that says to update the secrets.
9. AWS credentials live only in the secrets of the `qa` and `production` GitHub environments or in
   local AWS profiles, never in the repository.
10. `infra/README.md` lists the API Gateway, load balancer and web URLs of QA and PROD, and the
    teardown steps to control cost.

## Contract

| Interface | Change |
|---|---|
| Stack `live-auctions-<env>` | Outputs `ApiGatewayUrl`, `LoadBalancerUrl`, `CorsOrigins`, `InstanceSecurityGroup`, `InstanceId` |
| `https://<api-id>.execute-api.<region>.amazonaws.com/<env>/api/...` | Public API for the Android and desktop apps (`VITE_API_BASE_URL`) |
| `http://<load-balancer>/` | Web app; `/api` and `/ws` on the same origin (see the CSP of GPW-122) |
| Workflow **AWS environment** | Inputs `environment` (`qa`, `prod`) and `action` (`create`, `delete`) |
| GitHub environment secrets | `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`; variables `AWS_REGION`, `AWS_INSTANCE_ID` (optional) |

## Plan

- `infra/aws/live-auctions-environment.yaml`: security groups, optional EC2 with Elastic IP, load
  balancer, target groups, listener rules, HTTP API, integrations, routes and stage.
- `infra/aws/bootstrap-al2023.sh`: installs Docker and Compose, downloads the Compose file, writes
  the environment file with a generated `APP_JWT_SECRET` and starts the stack (pull request #72).
- `infra/aws/manage-environment.sh` and `.github/workflows/aws-environment.yml`: create and delete
  around the existing server (pull request #87).
- Risk: the lab credentials expire, so a scheduled teardown from GitHub cannot work. Deleting on a
  timer needs a timer inside AWS (next steps in `docs/ci-cd/README.md`).

## Tasks

- [x] CloudFormation template and `infra/aws/README.md`.
- [x] Bootstrap script with a generated JWT secret (pull request #72).
- [x] Create and delete workflow, and `deploy-web.sh` deploying through the Compose stack (pull request #87).
- [ ] Merge pull request #88 so the workflow can run for `qa` from `test`.
- [ ] The owner stores the lab secrets in the `qa` environment and runs `create`.
- [ ] Copy the QA URLs into `infra/README.md`.
- [ ] The same for PROD after pull request #80 reaches `main`.
- [ ] Jhon reviews.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 4, 5 | `aws cloudformation validate-template`, then the stack resources and outputs after `create` | Manual, AWS |
| 2, 6, 7 | `manage-environment.sh` with `aws`, `ssh` and `curl` stubbed in an Amazon Linux 2023 container (19 checks), then one real `create` and `delete` in QA | Script test, manual |
| 3 | Security group rules in the console; the API ports do not answer from outside the load balancer | Manual |
| 8 | Run the workflow with expired credentials | Manual |
| 9 | Secret scanning and review of the pull requests | Review |
| 10 | Review of `infra/README.md` | Review |

## Out of scope

- HTTPS for the load balancer and HSTS (GPW-121). API Gateway already serves HTTPS.
- A custom domain.
- Deleting the environment on a timer.

## Open questions for the Product Owner

- Is it enough for the demo to create the environment before the review and delete it afterwards,
  instead of keeping it running all week?
- The own security group of the QA server publishes the web app on port 8091 today. Once the load balancer exists, should that port be closed to the internet
  so that only the load balancer reaches it?
