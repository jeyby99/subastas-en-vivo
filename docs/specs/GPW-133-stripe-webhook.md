# GPW-133 — Charge the winner in Stripe test mode and confirm the payment with a signed webhook

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Julián Guevara |
| Reviewer | Jhon Avila |
| Approved by (Product Owner) and date | Steven Morales (PO), 2026-12-08 |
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

- [x] Migration with `payment_attempts` and `provider_events`
- [x] Payments domain and use cases, with unit tests (transitions, duplicate event, unknown payment)
- [x] Stripe adapter (test-key guard, idempotency key) and no-op provider
- [x] Hook into the closing flow of GPW-130, plus the retry of attempts without a provider id
- [x] Webhook controller with signature check, and its security rule
- [x] `paymentStatus` in `Auction`, `StatusEvent` and `docs/api/openapi.yaml`
- [x] `qa.env.example` and `apps/api/README.md` (Stripe CLI steps); QA secrets by hand, see below
- [ ] Spec status *Done* (reviewer, after the end-to-end demo)

### Changes found during implementation

- **QA secrets.** The QA deploy job only deploys the web today, so `STRIPE_SECRET_KEY` and
  `STRIPE_WEBHOOK_SECRET` go into `qa.env` on the server by hand; `infra/compose.qa.yml` passes them to
  the API (empty keeps payments off). Writing them from GitHub environment secrets waits for the API
  deploy job.
- **Retry scheduler.** The retry of unsent attempts runs in its own scheduler (`PaymentRetryScheduler`,
  every 15 s), switched on and off with the closing scheduler (`app.closing.enabled`), instead of inside
  the closing run, so a slow Stripe call never delays a close.
- **Card only, without `payment_method_types`.** Stripe no longer accepts that parameter (methods are
  managed in the Dashboard). The PaymentIntent uses `automatic_payment_methods` with
  `allow_redirects=never` and the card `pm_card_visa`, so the charge is a card with no redirect.
- **Event matching.** Besides `metadata.attemptId`, an event whose PaymentIntent id differs from the one
  already saved for the attempt is ignored, as is one for another amount or currency.
- **Retry only what can change.** Found in the end-to-end test: a request Stripe refuses (here
  `payment_method_types`) gets the same answer forever, and Stripe then ties the idempotency key to it.
  Only no answer, `409`, `429` and `5xx` are retried; any other refusal is saved in the new column
  `payment_attempts.send_error` (`V3__payment_send_errors.sql`), logged once, and the attempt is not
  sent again until the column is cleared. The attempt stays `PENDING`, so the winner is not told that a
  payment was declined because of a platform error.
- **A winner is never left without a charge (GPW-84, 2026-12-22).** The close and the attempt are saved
  in two transactions, so an API that stopped between them left a winner with no attempt, and the retry
  did not see it. The retry now also charges the auctions that closed between 30 seconds and 24 hours ago
  with a winner and no attempt. The 24-hour limit keeps auctions that closed while payments were off from
  being charged when an environment turns them on. The attempt is still unique per bid, so nobody pays
  twice.
- **The charge does not hold the closing run (GPW-84, 2026-12-22).** It was called inside the loop that
  closes the due auctions, so a Stripe that did not answer delayed the others. `ChargeWinnerOnClose` now
  runs it on its own threads.
- **No retry after 23 hours (2026-12-24).** Stripe can remove an idempotency key after 24 hours. If it
  charged, its answer and its events were lost, and the retry came later than that, the winner would pay
  twice. An unsent attempt older than 23 hours is not sent again: it stays `PENDING` with the reason in
  `send_error`, and the log has one error line. A person then looks for its `attemptId` in the metadata of
  the Stripe payments. If there is a payment, its event can be sent again from Stripe. If there is none,
  clear `send_error` and set `created_at` to the current time, and the retry charges it.
- **Webhook answer.** `200` carries `{ "received": true, "result": "APPLIED" | "DUPLICATE" | "IGNORED" }`
  (schema `WebhookReceipt`), which Stripe ignores and the tests and the Stripe CLI log use.
- **Unreadable payment event.** A verified `payment_intent.succeeded` or `payment_intent.payment_failed`
  whose payment cannot be read gets `500` and its id is not stored in `provider_events`, so Stripe sends it
  again. Before, it was stored and answered with `200`: every later delivery was a duplicate and the payment
  stayed `PENDING`.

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

None. Answered by the Product Owner on 2026-12-08 (review of the spec):

- The model's version is kept: `outcome = SOLD` plus a payment status, so Flow 03 can still recover
  a failed payment. The Product Owner updates GPW-133 in Jira to match.
- The table is `payment_attempts`, as in the relational model (GPW-33).
- `paymentStatus` is public: it is only a status, and `outcome = SOLD` already tells the same to
  every visitor. Provider ids and card data stay out of every response.
