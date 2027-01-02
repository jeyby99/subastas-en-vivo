# Specs: spec-driven development with a domain-driven model

Jira: GPW-111. Every Sprint 2 task is built from a written spec. The spec says what the task must do and how we will check it. It is written before the code and approved by the Product Owner.

The specs use the language and model of the auction domain, following domain-driven design (DDD). SDD tells us **how we work**, and DDD tells us **how we model what we build**.

## The flow

| Step | Who | Output |
|---|---|---|
| 1. **Spec** | Task owner | `docs/specs/GPW-<n>-<short-name>.md`, copied from [`_template.md`](_template.md), with status *Draft* |
| 2. **Approve** | Product Owner, with the reviewer of the task | Status *Approved*. Open questions are answered or moved out of scope |
| 3. **Plan** | Task owner | The *Plan* section of the spec: files and layers to touch, contract changes, migrations, risks |
| 4. **Tasks** | Task owner | The *Tasks* checklist of the spec: small steps, each one a commit or a short PR |
| 5. **Code** | Task owner | Branch `type/GPW-<n>-short-name`. Code and tests follow the spec, and the names come from its domain model |
| 6. **Verify** | Reviewer | Every acceptance criterion checked. The PR links the spec, and the spec status becomes *Done* |

If the code needs to differ from an approved spec, change the spec first, in the same PR or before it, and ask the Product Owner again when the acceptance criteria change.

The PR template asks for the spec link. On demo day each task is presented from its spec: the goal, the acceptance criteria, and how they were verified.

## Why SDD and not ODD

ODD here means *outcome-driven development*: the team starts from a measurable result, such as "more bids per auction", and iterates on the product until the metric moves, without a written spec for each change.

We chose SDD for Live Auctions for these reasons:

- **The rules are strict and known in advance.** The SRS and the business flows fix the minimum raise, closing on the server clock, no bids from the seller, one winner per price and the recovery window. These rules have to be implemented exactly, not discovered from metrics. A spec turns each rule into Given/When/Then criteria that a test can check.
- **Four people work in parallel on the same contract.** The back end (GPW-95 to GPW-98) and the front end (GPW-99 to GPW-101) are built at the same time against the OpenAPI contract of GPW-94. A spec per task fixes the contract and the errors each side must handle before anyone writes code.
- **The course evaluates traceability.** Each spec links the FR, NFR and BR IDs of the SRS and the story in Jira, so the review can follow a requirement down to its test.
- **There is nothing to measure yet.** ODD needs real users and analytics, and the platform has neither until it runs in production. Product metrics can guide later sprints once there is traffic.
- **AI-assisted coding works better from a spec.** A clear spec with acceptance criteria and out-of-scope items gives a code assistant the context it needs, and gives the reviewer something concrete to check its output against.

The cost of SDD is time spent writing before coding. To keep it small, a spec stays short (one to two pages), and only the sections that apply are filled in.

## How DDD fits in

Every spec has a *Domain model* section. It names the bounded context and the aggregate the task touches, the invariants that the aggregate protects, and the domain events it publishes. It uses the words of the table below, in code, API and UI alike.

### Bounded contexts

| Context | What it owns | Main tasks |
|---|---|---|
| **Accounts** | Users, credentials, sessions (JWT), verified payment card | GPW-95, GPW-99 |
| **Catalog** | Items and their listing: title, description, category, images, starting price | GPW-96, GPW-100 |
| **Bidding** | Auctions, bids, closing, outcome; the core of the product | GPW-97, GPW-98, GPW-101, GPW-105 |
| **Payments** | Charges to the winner, payment attempts, recovery window, withdrawals and penalties | Sprint 3 |
| **Realtime** | Delivery of domain events to connected screens over STOMP | GPW-98, GPW-101 |

### Ubiquitous language

| Term | Meaning | In the model |
|---|---|---|
| Auction | A time-boxed sale of one item. Open until `closesAt` on the server clock | Aggregate root `Auction` (`status`, `outcome`, `currentPrice`, `minimumRaise`, `closesAt`, `version`) |
| Bid | An offer from a buyer, accepted only if it meets the rules at the moment it is processed | Entity `Bid` inside the `Auction` aggregate (`amount`, `status`, `idempotencyKey`) |
| Minimum raise | The smallest amount over the current price that a new bid must add ($5) | `Auction.minimumRaise` |
| Current price | The latest accepted bid, or the starting price if there is none | `Auction.currentPrice` |
| Seller / Buyer | Roles of the same `User`. A seller cannot bid on their own auction | `User`, rule `SELLER_CANNOT_BID` |
| Provisional winner | The highest accepted bid when the auction closes, before payment | `Auction.winner` (`Winner`) → `Bid` with status `WON` (the other bids become `LOST`) |
| Due auction | An `OPEN` auction whose `closesAt` has passed on the server clock; the closing scheduler closes it within 2 seconds (GPW-130) | `Auction.isDueAt(now)` |
| Final price | The amount of the winning bid, shown once the auction is `CLOSED` with a winner (GPW-131) | `Auction.finalPrice()` |
| Outcome | The result of an auction: `PENDING` until it is paid, `SOLD`, or `CLOSED_WITHOUT_SALE` when nobody bid | `Auction.outcome` (`AuctionOutcome`) |
| Payment attempt | One charge of the winning bid at the payment provider, for the final price, `PENDING` until the provider reports `SUCCEEDED` or `FAILED` (GPW-133) | `PaymentAttempt` (`status`, `amount`, `providerReference`) |
| Provider event | A signed notification from the payment provider; each one is applied at most once | `ProviderEvent`, table `provider_events` |
| Recovery window | The time a winner has to fix a declined payment before the next bidder is offered the item | `PaymentAttempt.recoveryDeadline` |
| Withdrawal | A winner who gives up the purchase voluntarily; carries a penalty, unlike a declined payment | `Withdrawal` (`penaltyAmount`) |
| Next eligible bidder | The highest other bidder, who is offered the purchase after a withdrawal or an expired window (PO-15) | Chosen by amount among `Bid`s that are not the winner's |
| Closing (screen state) | The browser clock has passed `closesAt` but the server has not confirmed the close yet; screens stop new bids and show no result | `auctionResult` in `apps/web/src/lib/result.ts` (GPW-134) |

### Invariants of the `Auction` aggregate

Changes to an auction and its bids go through the aggregate, inside one transaction with a row lock (ADR-0002):

1. A bid is accepted only while `status = OPEN` and before `closesAt` on the server clock.
2. A bid must be at least `currentPrice + minimumRaise`, except that the first bid may equal the starting price.
3. The seller cannot bid on their own auction.
4. Only one bid can be accepted at a given amount; a concurrent bid is checked again against the updated price.
5. A listing can be edited or cancelled only before the first accepted bid.

### Domain events

`BidAccepted` (new price), `AuctionClosed` (outcome), `PaymentDeclined`, `WithdrawalRecorded`. They are published only after the transaction commits, and the Realtime context sends them to `/topic/auctions/{id}/price|bids|status`.

## Writing a spec

1. Copy `_template.md` to `GPW-<n>-<short-name>.md`, using the same short name as the branch.
2. Fill in the sections that apply and delete the hints. Keep it to one or two pages.
3. Open a PR with the spec alone, or push it as the first commit of the task branch, and ask the Product Owner to approve it.
4. Link the spec in the PR template.

## Sprint 2 specs

| Task | Spec | Owner | Status |
|---|---|---|---|
| GPW-66 | [Card form: register and verify the buyer's card in the web app](GPW-66-card-form.md) | Jhon Avila | Approved |
| GPW-67, GPW-68 | [Edit or cancel a listing before the first bid](GPW-67-edit-cancel-listing.md) | Jhon Avila | Draft |
| GPW-95 | [Implement register, sign-in (BCrypt + JWT) and request validation in apps/api](GPW-95-auth-jwt.md) | Jhon Avila | Draft |
| GPW-96 | [Implement the auctions API and Flyway schema: list, detail and publish](GPW-96-auctions-api.md) | Jhon Avila | Approved |
| GPW-97 | [Implement bid placement with row lock, eligibility rules and idempotency](GPW-97-bids.md) | Jhon Avila | Approved |
| GPW-98 | [Publish price, bid and status events over STOMP after commit](GPW-98-realtime-events.md) | Jhon Avila | Approved |
| GPW-99 | [Connect the sign-up and sign-in screens to the API](GPW-99-auth-api.md) | Julián Guevara | Draft |
| GPW-100 | [Connect the catalog screens to the API](GPW-100-catalog-api.md) | Julián Guevara | Draft |
| GPW-101 | [Build the HTTP + STOMP adapter and connect the live auction room](GPW-101-live-room.md) | Julián Guevara | Draft |
| GPW-102 | [Installable and responsive web app](GPW-102-installable-pwa.md) | Julián Guevara | Draft |
| GPW-105 | [Test the bidding rules: Testcontainers integration tests and 20 parallel bids](GPW-105-bidding-rules-tests.md) | Steven Morales | Approved |
| GPW-109 | [Implement Turborepo on the monorepo](GPW-109-turborepo.md) | Steven Morales | Approved |
| GPW-110 | [Build and push Docker images to Docker Hub per environment](GPW-110-docker-images.md) | Joel Paredes | Approved |
| GPW-113 | [Provision the AWS QA and PROD environments](GPW-113-aws-environments.md) | Joel Paredes | Approved |
| GPW-114 | [Automate CI/CD: checks on every PR, deploy test to QA and main to PROD](GPW-114-ci-cd-pipeline.md) | Joel Paredes | Approved |
| GPW-115 | [Run the full stack locally on every team member's machine](GPW-115-local-stack.md) | Joel Paredes | Approved |
| GPW-117 | [Package apps/web as a desktop app with Electron](GPW-117-desktop-electron-app.md) | Steven Morales | Approved |
| GPW-119 | [Create the monorepo structure: npm workspaces, apps and shared packages](GPW-119-monorepo-structure.md) | Steven Morales | Approved |
| GPW-121 | [Serve QA and PROD over HTTPS and add HSTS](GPW-121-https-hsts.md) | Joel Paredes | Approved |
| GPW-127 | [Alert on spikes of failed sign-ins](GPW-127-failed-login-alerts.md) | Joel Paredes | Draft |
| GPW-122 | [Add a Content-Security-Policy to the web app Nginx](GPW-122-web-csp.md) | Julián Guevara | Draft |
| GPW-94, GPW-107, GPW-112 | No spec: the deliverable is itself the document that is reviewed (`docs/api/openapi.yaml`, the next bidder rule PO-15 in `docs/diagrams/gpw-32-bid-uml.md`, `docs/security/owasp.md`) | Joel Paredes | n/a |
| GPW-103 | Covered by the specs of GPW-110 and GPW-114, which extend its CI and Docker Compose stack | Joel Paredes | n/a |
| GPW-108, GPW-111 | No spec: process tasks (accepting the sprint and the demo, this SDD guide) | Joel Paredes | n/a |
| Every other Sprint 2 task (GPW-94 to GPW-118) | To be written by each owner from `_template.md` and added to this table | Task owner | Missing |

## Sprint 3 specs

| Task | Spec | Owner | Status |
|---|---|---|---|
| GPW-69 | [Informational pages about the platform](GPW-69-info-pages.md) | Joel Paredes | Approved for part (a) |
| GPW-120 | [Implement and test the Sprint 2 security controls in apps/api](GPW-120-api-security-controls.md) | Jhon Avila | Approved |
| GPW-130, GPW-131 | [Close auctions automatically and determine the winner](GPW-130-auto-close.md) | Julián Guevara | Approved |
| GPW-132 | [Expose Swagger UI with JWT authorization, protected in QA and disabled in PROD](GPW-132-swagger-auth.md) | Julián Guevara | Approved |
| GPW-133 | [Charge the winner in Stripe test mode and confirm the payment with a signed webhook](GPW-133-stripe-webhook.md) | Julián Guevara | Approved |
| GPW-134 | [Show the closed status, final price and winner on every screen](GPW-134-closed-status-ui.md) | Joel Paredes | Approved |
| GPW-91 | [Alerts for unusual activity](GPW-91-unusual-activity-alerts.md) | Joel Paredes | Approved |
| GPW-151 | [Uptime checks and alerts](GPW-151-uptime-alerts.md) | Joel Paredes | Approved |
| GPW-135 | [Manage client state with Zustand and server state with TanStack Query refreshed by STOMP events](GPW-135-zustand-state.md) | Joel Paredes | Approved |
| GPW-136 | [Test the front-end and back-end integration with a Postman collection and run it with Newman in CI](GPW-136-postman-collection.md) | Steven Morales | Approved |
| GPW-138 | [Host the web app and the Astro landing on Amazon S3 with CloudFront](GPW-138-s3-cloudfront.md) | Jhon Avila | Approved |
| GPW-139 | [Deploy the API to AWS Elastic Beanstalk (PaaS) from CI](GPW-139-beanstalk-api.md) | Jhon Avila | Approved |
| GPW-142 | [Add Sentry error monitoring to the web app and the API with an e-mail alert](GPW-142-sentry.md) | Joel Paredes | Approved |
| GPW-145 | [The seller area as a microfrontend](GPW-145-seller-microfrontend.md) | Jhon Avila | Approved |
| GPW-147 | [Cloudflare in front of QA and PROD](GPW-147-cloudflare.md) | Joel Paredes | Approved |
| GPW-152 | [Suggest the title and the description of an item from its photo](GPW-152-ai-suggestion.md) | Steven Morales | Approved |
| GPW-143 | [Add a persistent dark mode and check WCAG 2.2 AA accessibility on the main screens](GPW-143-dark-mode-a11y.md) | Joel Paredes | Approved |
| GPW-149 | [The story of each auction in MongoDB](GPW-149-mongodb-audit.md) | Julián Guevara | Approved |
| GPW-160 | [Tailwind with the design tokens, and the Formik, Chakra UI and MUI modules](GPW-160-ui-libraries.md) | Jhon Avila | Approved |
| GPW-161 | [Dashboard for the administrator](GPW-161-admin-dashboard.md) | Jhon Avila | Approved |
| GPW-159 | [Public catalogue with Next.js](GPW-159-nextjs-catalog.md) | Julián Guevara | Approved |
| GPW-168 | [Stop the PROD deployment when the SonarCloud quality gate fails](GPW-168-security-gate.md) | Joel Paredes | Draft |
| GPW-153 | [Search auctions by meaning, and an assistant for the bidding rules](GPW-153-search-assistant.md) | Julián Guevara | Approved |
| GPW-156 | [Read the catalog with GraphQL, asking only for the fields of each screen](GPW-156-graphql-catalog.md) | Julián Guevara | Approved |
| GPW-157 | [The API tells a notification service about each closed auction, over gRPC](GPW-157-grpc-notifications.md) | Steven Morales | Approved |
| GPW-162 | [Notify the instructor on WhatsApp when a pull request to main is opened](GPW-162-whatsapp-main-pr.md) | Jhon Avila | Approved |
| GPW-154 | [Send the result of an auction by e-mail with n8n](GPW-154-n8n-emails.md) | Julián Guevara | Approved |
| GPW-158 | [Give the result of an auction to partner systems over SOAP](GPW-158-soap-auction-result.md) | Julián Guevara | Approved |
| GPW-170 | [Turn on Stripe charging, Sentry, Swagger UI and the real API for the Android and Windows apps in QA](GPW-170-qa-integrations.md) | Julián Guevara | Approved |
| GPW-167 | [Turn on Swagger UI in PROD behind its own login](GPW-167-swagger-prod-login.md) | Joel Paredes | Approved |
| GPW-196 | [Run QA and PROD in the team AWS account with a fixed IP each](GPW-196-qa-prod-fixed-ip.md) | Jhon Avila | Approved |
| GPW-199 | [High availability in QA and PROD: API Gateway, load balancer, shared database and broker](GPW-199-high-availability.md) | Steven Morales | Approved |
| GPW-197 | [Show the app version on screen in the web, Android and Windows apps](GPW-197-app-version.md) | Jhon Avila | Draft |
| GPW-206 | [Screens of a declined payment](GPW-206-declined-payment-screens.md) | Jhon Avila | Approved |
| GPW-221 | [Installers of the desktop app for Windows and macOS](GPW-221-desktop-installers.md) | Joel Paredes | Draft |
| GPW-234 | [Mock server and mock data from the OpenAPI contract](GPW-234-mock-server.md) | Julián Guevara | Approved |
| GPW-80, GPW-90 | [Keep a record of every bid and every payment operation](GPW-80-audit-record.md) | Steven Morales | Approved |
| GPW-237 | [Register and verify the buyer's card with Stripe, in test mode](GPW-237-stripe-card.md) | Julián Guevara | Approved |
| GPW-85 | [Recover a declined payment in 24 hours, block bids meanwhile, or close without a sale](GPW-85-declined-payment-recovery.md) | Steven Morales | Approved |
