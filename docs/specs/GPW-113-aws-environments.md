# GPW-113 — Provision the AWS QA and PROD environments: EC2, Application Load Balancer and API Gateway

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Jhon |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-03 |
| Jira | GPW-113 |
| Requirements | Thursday 2026-12-03 delivery: the auction model running in QA and PROD and used from web, Android and desktop. OWASP A02 (`docs/security/owasp.md`) |

## Context

The web, Android and desktop apps need a public API for each environment. The branch model is
dev → test (QA) → main (PROD), and every environment runs the images of GPW-110 with Docker
Compose. This task puts an Application Load Balancer and an Amazon API Gateway HTTP API in front of
the server of each environment, so the apps get an HTTPS address and only the load balancer reaches the containers.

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
   and API ports of the server (QA 8091 and 8181; PROD 8092 and 8281), and open SSH only to the
   CIDRs passed in `SshCidr1` to `SshCidr4`. On a reused server the stack does not change its own
   groups. **While the load balancer exists**, the public rule for the web port (8091 in QA, 8092 in
   PROD) is removed from them, so the web app is reached only through the load balancer. When the
   environment is deleted after the demo, the rule comes back, so QA stays reachable between demos.
4. **Given** the load balancer, **then** `/api/*`, `/ws`, `/ws/*` and `/actuator/health` go to the
   target group of the API (one replica, see GPW-110; health check `/actuator/health`) and everything else goes to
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
- [ ] Close port 8091 of the QA server to the internet while the load balancer exists, and open it
      again on `delete` (criterion 3). The deploy job is not affected: `deploy-web.sh` checks health
      on the server itself, and `PUBLIC_URL` is not set in `qa`.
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
- Keeping the load balancer and API Gateway running between reviews: they are created before a
  review or demo and deleted after it.

## Open questions for the Product Owner

None. Answered by the Product Owner on 2026-12-03:

- The environment is created before the demo and deleted after it; it does not stay up all week.
- While the load balancer exists, port 8091 of the QA server is closed to the internet, so only the
  load balancer reaches the web app (criterion 3).
- Later the same day (review of the GPW-98 spec): the API target group has one target, because QA and
  PROD run one API replica until the STOMP broker is shared in Sprint 3 (criterion 4).
