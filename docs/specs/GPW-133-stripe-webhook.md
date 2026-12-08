# GPW-133 — Charge the winner in Stripe test mode and confirm the payment with a signed webhook

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Julián Guevara |
| Reviewer | Jhon Avila |
| Approved by (Product Owner) and date | |
| Jira | GPW-133 (story GPW-84, US-26) |
| Requirements | US-26 (reduced scope); Flow 02 of `docs/diagrams/gpw-32-bid-uml.md`; `payment_attempts` of `docs/diagrams/gpw-33-relational-model.md`; study GPW-17 (`docs/training/payment-webhooks`); requirement 7 (payment gateway) and 14 (webhooks) of the course |

## Context

US-26 asks that the winner be charged automatically when the auction closes. This week the scope is reduced to Stripe **test mode**: no real cards, and every winner pays with the test payment method `pm_card_visa`, because card verification (US-08, GPW-66) is not built yet. The task also adds the webhook, a new way of communication the instructor asked for: Stripe calls our API when the payment succeeds or fails, and the API trusts only calls signed with the webhook secret. It depends on GPW-130 and GPW-131, which close the auction and pick the winner.

## Domain model (DDD)

- **Bounded context:** Payments (new in code), Bidding (the auction outcome), Realtime (status event).
- **Aggregate and entities touched:** `PaymentAttempt` (new, one per charge of a winning bid) and the `Auction` aggregate (its `outcome`).
- **Invariants this task must protect:**
  1. A winning bid is charged at most once per attempt. Retrying the request to Stripe never creates a second charge (Stripe idempotency key = attempt id).
  2. The amount charged is the final price of the auction (the winning bid), in USD cents.
  3. Only an event with a valid `Stripe-Signature` changes anything.
  4. The same Stripe event is applied at most once, whatever the number of deliveries.
  5. A payment moves only `PENDING → SUCCEEDED` or `PENDING → FAILED`. An event for a final state, or for an unknown payment, changes nothing.
  6. The auction becomes `SOLD` only when its payment succeeds (Flow 02).
- **Domain events:** consumes `AuctionClosed` (from GPW-130) and publishes `PaymentSucceeded` / `PaymentFailed` as an `AuctionClosed`-style `status` event after commit.
- **New terms:** *Payment attempt*: one charge of a winning bid at the payment provider (`PaymentAttempt`, `attempt_number = 1` in this task). *Provider event*: a webhook notification from Stripe, identified by its event id. Both are added to the ubiquitous-language table of `README.md`.

## Acceptance criteria

1. **Given** an auction that closes with a winner, **when** the closing transaction commits, **then** a `PaymentAttempt` with status `PENDING` is saved for the winning bid, and a Stripe PaymentIntent in test mode is created for the final price with `pm_card_visa`.
2. **Given** a `PENDING` payment, **when** Stripe sends `payment_intent.succeeded` with a valid signature, **then** the payment becomes `SUCCEEDED`, the auction `outcome` becomes `SOLD`, its `version` increases, the API answers `200`, and a `status` event is published after commit.
3. **Given** a `PENDING` payment, **when** Stripe sends `payment_intent.payment_failed` with a valid signature, **then** the payment becomes `FAILED`, the auction `outcome` stays `PENDING`, and a `status` event is published. The recovery window is not started (Flow 03, out of scope).
4. **Given** a request to the webhook with a missing or wrong `Stripe-Signature`, or older than Stripe's 5-minute tolerance, **when** it arrives, **then** the API answers `400` and changes nothing.
5. **Given** an event that was already applied, **when** Stripe delivers it again, **then** the API answers `200` and changes nothing.
6. **Given** an event for a PaymentIntent the platform did not create, or of a type it does not handle, **when** it arrives with a valid signature, **then** the API answers `200`, logs it and changes nothing.
7. **Given** the Stripe request fails at closing time (timeout or 5xx), **when** the next scheduler run starts, **then** the attempt is retried with the same idempotency key, so at most one PaymentIntent exists.
8. **Given** any environment, **when** the API starts with a Stripe key that is not a test key (`sk_test_…`), **then** it refuses to start. **Given** no Stripe key at all (local default), **then** auctions still close and no payment is attempted.

## Contract

| Interface | Change |
|---|---|
| `POST /api/webhooks/stripe` | New. Public (no JWT), protected by the `Stripe-Signature` header. Raw JSON body. `200` when accepted or ignored, `400` on a bad signature. Not called by the apps |
| `Auction` schema and `StatusEvent` | `outcome` (from GPW-130) can now become `SOLD`. Adds `paymentStatus` (`PENDING`, `SUCCEEDED`, `FAILED` or `null`): the status only, never provider ids or card data |
| Database, migration `V2__payments.sql` (or the next free number) | `payment_attempts` (`id`, `bid_id` FK, `attempt_number`, `status`, `amount`, `currency`, `provider_reference` UNIQUE, `recovery_deadline` nullable, `created_at`, `updated_at`; UNIQUE `(bid_id, attempt_number)`) and `provider_events` (`event_id` PK, `type`, `received_at`), as in GPW-33 |
| Environment variables | New: `STRIPE_SECRET_KEY` (`sk_test_…`) and `STRIPE_WEBHOOK_SECRET` (`whsec_…`). Never in the repository |
| `docs/api/openapi.yaml` | Webhook path, `paymentStatus`, and "payments" removed from the out-of-scope note |

## Plan

- **Payments context** (`apps/api/src/main/java/com/liveauctions/api/payment`), hexagonal like `auction`:
  - **Domain:** `PaymentAttempt` and `PaymentStatus`, with the allowed transitions.
  - **Application:** `ChargeWinnerUseCase` (create the attempt, then call the provider) and `ConfirmPaymentUseCase` (apply a verified provider event).
  - **Output ports:** `PaymentProvider` (create a PaymentIntent with an idempotency key), `PaymentAttempts`, `ProviderEvents`.
- **Trigger:** the `ClosingService` of GPW-130 calls `ChargeWinnerUseCase` after the close commits, outside the row lock, so a slow Stripe call never blocks bids. The attempt row is committed **before** the Stripe call; the provider id is saved after it. The closing scheduler also retries `PENDING` attempts with no provider id older than 30 seconds (criterion 7).
- **Stripe adapter:** the official `stripe-java` SDK, pinned in the PR.
  - PaymentIntent: `amount` in cents, `currency=usd`, `payment_method=pm_card_visa`, `confirm=true`, card only, no redirects, `metadata.auctionId` and `metadata.attemptId`, and an idempotency key equal to the attempt id.
  - Configuration fails fast unless the key starts with `sk_test_`. With no key, a no-op provider is wired and a warning is logged.
- **Webhook adapter** (`adapter/in/web/StripeWebhookController`):
  - Reads the raw body as a `String` and verifies it with `Webhook.constructEvent(body, signature, secret)` before parsing anything.
  - Maps the event to `ConfirmPaymentUseCase`.
  - One transaction: insert the event id into `provider_events` (a duplicate ends here with `200`), lock the auction row (ADR-0002), apply the payment transition and the outcome, `version + 1`. The status event is published after commit.
- **Security:** permit `POST /api/webhooks/stripe` without JWT in `SecurityConfiguration`. The signature is its authentication. The path already reaches the API through Nginx, the load balancer and API Gateway (`/api/*`).
- **Environments:**
  - Locally, the developer sets both variables (Stripe dashboard in test mode, then `stripe listen --forward-to localhost:8081/api/webhooks/stripe`, which prints the `whsec_…` secret).
  - In QA, the two values are GitHub environment secrets of `qa`, written to `qa.env` by the deploy job.
  - The Stripe webhook endpoint points to `<ApiGatewayUrl>/api/webhooks/stripe` (HTTPS).
  - PROD keeps payments off.
- **Risks:**
  - *Double charge on retries:* idempotency key = attempt id.
  - *Webhook before the provider id is saved:* the event is matched by `metadata.attemptId`, not only by the provider reference.
  - *Event amount differing from the attempt:* logged and ignored, as the GPW-17 study recommends.
  - *Migration number clash with another branch:* use the next free number at merge time.

## Tasks

- [ ] Migration with `payment_attempts` and `provider_events`
- [ ] Payments domain and use cases, with unit tests (transitions, duplicate event, unknown payment)
- [ ] Stripe adapter (test-key guard, idempotency key) and no-op provider
- [ ] Hook into the closing flow of GPW-130, plus the retry of attempts without a provider id
- [ ] Webhook controller with signature check, and its security rule
- [ ] `paymentStatus` in `Auction`, `StatusEvent` and `docs/api/openapi.yaml`
- [ ] QA secrets in the deploy job, `qa.env.example` and `apps/api/README.md` (Stripe CLI steps); spec status *Done*

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 7 | Fake `PaymentProvider`: attempt saved before the call; a failing call leaves it `PENDING` without provider id and the retry uses the same key | Unit |
| 2, 3 | Signed test payloads (signature built in the test with a test secret) through `/api/webhooks/stripe`: payment and outcome updated, one status event | Integration (Testcontainers) |
| 4 | Wrong secret, missing header and an expired timestamp give `400` and no row changes | Web slice and integration |
| 5 | The same event posted twice: one `provider_events` row, one change, two `200` | Integration |
| 6 | Unknown PaymentIntent and an unhandled event type: `200`, nothing changes | Integration |
| 8 | Starting with `sk_live_…` fails; starting with no key closes auctions without payments | Unit (configuration) |
| Demo | Local API with the Stripe CLI: an auction closes with a winner, the PaymentIntent appears in the Stripe test dashboard, `stripe listen` forwards `payment_intent.succeeded`, and the auction shows `SOLD` | Manual |

## Out of scope

- Real cards, card verification and saved payment methods (US-08, GPW-66).
- The 24-hour recovery window, the second bidder and withdrawals with a penalty (Flow 03, US-27 onwards).
- Refunds, disputes, payouts to the seller and the platform fee.
- Payments in PROD.

## Open questions for the Product Owner

- Jira says to mark the auction `PAID` or `PAYMENT_FAILED`. The model of GPW-29 and GPW-33 uses `outcome = SOLD` and a payment status instead, so a failed payment can still be recovered later (Flow 03). Is the model's version acceptable (proposed)?
- Jira names the table `payments`. The relational model names it `payment_attempts`, which is ready for the second attempt and the second bidder of Flow 03. Is the model's name acceptable (proposed)?
- Should `paymentStatus` be visible to every visitor, or only to the seller and the winner?
