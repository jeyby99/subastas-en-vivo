# Sprint 2 plan

- **Jira sprint:** *Sprint 2 - Core API and live bidding* (board 34), 2026-11-27 to 2026-12-03.
- **Goal:** a signed-in buyer bids on a real auction served by Spring Boot, and every open screen shows the new price live. The front end follows the Figma design validated in the Sprint 1 prototype.
- **Scope source:** the ranked user stories written by Julian in GPW-30 (US-01 to US-35, GPW-59 to GPW-93). Sprint 2 takes the top of the backlog that does not depend on payments.
- **Roles this week** (Confluence, *Team and workflow*): Jhon Tech Lead + Backend, Julian UX/UI Designer + Frontend, Steven Scrum Master + DevOps, Joel Product Owner + Business Analyst. Every task has an owner and a different reviewer.

## User stories in the sprint

| Story | Jira | Epic | Priority |
|---|---|---|---|
| US-01 Automated delivery pipeline | GPW-59 | X. Platform and quality | Highest |
| US-02 Create an account | GPW-60 | M1. Accounts and Access | Highest |
| US-03 Sign in and stay signed in | GPW-61 | M1 | Highest |
| US-04 Validate every protected request | GPW-62 | M1 | High |
| US-05 Browse open auctions without signing in | GPW-63 | M2. Items and Auctions | High |
| US-06 See an auction's full details | GPW-64 | M2 | Medium |
| US-07 Publish an item for auction | GPW-65 | M2 | Highest |
| US-12 Works on mobile, tablet and desktop; installable PWA | GPW-70 | X | High |
| US-13 Enter the live auction room | GPW-71 | M3. Live Auction Room | Highest |
| US-14 Place a bid | GPW-72 | M3 | Highest |
| US-15 Reject ineligible bids | GPW-73 | M3 | High |
| US-16 Process simultaneous bids one at a time | GPW-74 | M3 | High |
| US-17 See the new price instantly on every screen | GPW-75 | M3 | Highest |

## Tasks

| Jira | Task | Owner | Reviewer | Due | Parent |
|---|---|---|---|---|---|
| GPW-94 | Write the OpenAPI contract for the Sprint 2 endpoints | Joel | Jhon | 2026-12-01 | GPW-3 |
| GPW-95 | Implement register, sign-in (BCrypt + JWT) and request validation in apps/api | Jhon | Steven | 2026-12-02 | GPW-60 |
| GPW-96 | Implement the auctions API and Flyway schema: list, detail and publish | Jhon | Steven | 2026-12-02 | GPW-65 |
| GPW-97 | Implement bid placement with row lock, eligibility rules and idempotency (ADR-0002) | Jhon | Steven | 2026-12-02 | GPW-72 |
| GPW-98 | Publish price, bid and status events over STOMP after commit | Jhon | Julian | 2026-12-02 | GPW-75 |
| GPW-99 | Connect the sign-up and sign-in screens to the API | Julian | Jhon | 2026-12-02 | GPW-61 |
| GPW-100 | Connect the auction list, detail and publish screens to the API | Julian | Jhon | 2026-12-02 | GPW-63 |
| GPW-101 | Build the HTTP + STOMP adapter and connect the live auction room | Julian | Jhon | 2026-12-02 | GPW-71 |
| GPW-102 | Make apps/web an installable PWA and check mobile, tablet and desktop against Figma | Julian | Joel | 2026-12-02 | GPW-70 |
| GPW-103 | Set up CI for apps/web and apps/api and a Docker Compose stack | Joel | Jhon | 2026-12-02 | GPW-59 |
| GPW-104 | Merge the open Sprint 1 PRs and promote GPW-34 to test | Steven | Jhon | 2026-11-28 | GPW-5 |
| GPW-105 | Test the bidding rules: Testcontainers integration tests and 20 parallel bids | Steven | Jhon | 2026-12-02 | GPW-74 |
| GPW-106 | Run the Sprint 2 ceremonies: planning, daily stand-ups, review and retrospective | Steven | Joel | 2026-12-03 | GPW-5 |
| GPW-107 | Resolve the open point on the next bidder after a voluntary withdrawal (FR-028 vs GPW-29) | Joel | Julian | 2026-11-30 | GPW-2 |
| GPW-108 | Accept the Sprint 2 stories and prepare the Thursday demo | Joel | Steven | 2026-12-03 | GPW-5 |
| GPW-109 | Implement Turborepo on the monorepo | Steven | Jhon | 2026-12-02 | GPW-59 |
| GPW-110 | Build and push Docker images to Docker Hub per environment (qa, prod) | Joel | Jhon | 2026-12-02 | GPW-59 |
| GPW-111 | Adopt spec-driven development (SDD): spec template and one spec per Sprint 2 task | Joel | Steven | 2026-12-01 | GPW-5 |
| GPW-112 | Map the OWASP Top 10 to Live Auctions and justify each control | Joel | Jhon | 2026-12-02 | GPW-3 |
| GPW-113 | Provision the AWS QA and PROD environments: EC2, Application Load Balancer and API Gateway | Joel | Jhon | 2026-12-02 | GPW-59 |
| GPW-114 | Automate CI/CD: checks on every PR, deploy test to QA and main to PROD | Joel | Jhon | 2026-12-02 | GPW-59 |
| GPW-115 | Run the full stack locally on every team member's machine | Joel | Steven | 2026-12-02 | GPW-5 |
| GPW-116 | Package apps/web as an Android app with Capacitor (apps/mobile) | Julian | Joel | 2026-12-02 | GPW-70 |
| GPW-117 | Package apps/web as a desktop app with Electron (apps/desktop) | Steven | Julian | 2026-12-02 | GPW-70 |
| GPW-118 | Write and run the release checklist in QA and PROD for web, mobile and desktop | Steven | Joel | 2026-12-03 | GPW-5 |
| GPW-119 | Create the monorepo structure: npm workspaces, apps and shared packages | Steven | Jhon | 2026-12-01 | GPW-59 |

Each Jira task lists its definition of done as a checklist. All tasks carry the label `sprint-2`.

Owners follow the weekly role rotation and the Jira assignees (updated on 2026-12-03). In Jira, the tasks still open on 2026-12-02 were moved to 2026-12-03, the last day of the sprint; the dates above are the planned ones.

## Order of work

1. GPW-104 (merge Sprint 1 PRs) and GPW-94 (OpenAPI contract) first: they unblock everyone.
2. Backend in this order: GPW-96 (schema and auctions), GPW-95 (auth), GPW-97 (bids), GPW-98 (STOMP).
3. Front end can start at once against the contract and the Sprint 1 mock, then switch to the real API with GPW-101.
4. GPW-103 (CI and Compose) early, so GPW-105 and the demo run on the full stack.

## Left for Sprint 3

- US-08 (GPW-66) card verification, and payments M5: GPW-84 to GPW-90. Ranked *Highest* by the PO but they need the Stripe sandbox study (GPW-26, still in progress).
- Closing and awarding M4: GPW-81 to GPW-83, GPW-88, GPW-89.
- US-09, US-10, US-11, US-18 to US-22, US-33 to US-35.
