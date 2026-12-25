# GPW-237 — Register and verify the buyer's card with Stripe, in test mode

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Julián Guevara |
| With | Jhon Avila (card form, GPW-66) |
| Reviewer | Steven Morales |
| Approved by and date | Pending. The owner is the Product Owner of Sprint 5, so the reviewer approves this spec |
| Jira | GPW-237 (story GPW-66, US-08) |
| Requirements | Instructor's feedback of 2026-12-22 (use the Stripe endpoints); FR-029, FR-030, BR-014, NFR-013 |

## Context

Every winner pays today with the Stripe test card `pm_card_visa`, whoever they are, and `cardVerified` is always `false` (GPW-133). This task lets a buyer register a test card, and charges the winner on that card. It builds the API and its contract. Jhon builds the form (GPW-66).

## Domain model (DDD)

- **Bounded context:** Payments (the card) and Users (the verified flag).
- **Aggregate and entities touched:** `PaymentCard` (new, at most one verified card per user) and `PaymentAttempt` (it now keeps the card it charges).
- **Invariants this task must protect:**
  1. The number, the expiry date and the security code never reach our API, database or logs. The browser sends them to Stripe.
  2. Only a signed Stripe event verifies a card. The API never trusts the browser for that.
  3. An event verifies a card only for the user who started that registration.
  4. All the retries of an attempt charge the same card, even if the winner changes it meanwhile.
  5. A failed registration never removes the card that was already verified.
- **New terms:** *Card registration*: one try to save a card, a SetupIntent in Stripe.

## Flow

```mermaid
sequenceDiagram
    actor B as Buyer
    participant W as Web app
    participant A as API
    participant S as Stripe (test mode)
    B->>W: Opens the card form
    W->>A: POST /api/payments/card-registrations
    A->>S: Create the Customer (first time only) and the SetupIntent
    S-->>A: client_secret
    A-->>W: clientSecret, publishableKey
    B->>W: Types the card in Stripe's fields
    W->>S: confirmSetup (card data goes only here)
    S-->>W: Accepted or declined
    S->>A: Signed event setup_intent.succeeded
    A->>A: Save the payment method id, cardVerified = true
    W->>A: GET /api/auth/me until cardVerified is true
```

## Acceptance criteria

1. **Given** a signed-in user, **when** they start a registration, **then** the API answers `201` with a client secret and the publishable key, and Stripe has one Customer for that user, however many times they start.
2. **Given** a registration in progress, **when** Stripe sends `setup_intent.succeeded` with a valid signature, **then** the payment method id is saved and `GET /api/auth/me` answers `cardVerified: true`.
3. **Given** a declined test card, **when** the user confirms it, **then** Stripe gives the error to the browser, no payment method is saved, and `cardVerified` does not change.
4. **Given** the same event twice, or an event of a SetupIntent that the platform did not create, **then** the API answers `200` and changes nothing.
5. **Given** a user with a verified card who registers another one, **then** the new card replaces the old one only when Stripe confirms it. If the events arrive in the wrong order, the registration started last wins.
6. **Given** a winner with a verified card, **when** the auction closes, **then** the PaymentIntent uses their Customer and their card, and it appears in the Stripe test dashboard.
7. **Given** a charge that Stripe did not answer, **when** the winner changes the card before the retry, **then** the retry uses the first card with the same idempotency key.
8. **Given** a card that Stripe accepts and later declines (`4000 0000 0000 0341`), **when** its owner wins, **then** the payment becomes `FAILED`.
9. **Given** no Stripe key, **then** the registration answers `503 PAYMENTS_UNAVAILABLE` and the rest of the API works as today.

## Contract

| Interface | Change |
|---|---|
| `POST /api/payments/card-registrations` | New, needs a token, no body. `201` `{ clientSecret, publishableKey }`, `401`, `503` |
| `POST /api/webhooks/stripe` | Also handles `setup_intent.succeeded`. Same signature check |
| `GET /api/auth/me` | No change in its shape. `cardVerified` can now be `true` |
| `ErrorCode` | New: `PAYMENTS_UNAVAILABLE` |
| Database, next free migration | `payment_customers` (`user_id` primary key, `customer_reference` unique). `card_registrations` (`id`, `user_id`, `setup_reference` unique, `payment_method_reference` nullable, `created_at`, `verified_at` nullable). `payment_attempts` gains `customer_reference` and `payment_method_reference`, both nullable |
| Environment | New `STRIPE_PUBLISHABLE_KEY`. The API does not start if it is set and is not `pk_test_…`. It is public, but it goes in the environment so that each one uses its own account |
| Content Security Policy | `script-src` and `frame-src`: `https://js.stripe.com https://*.js.stripe.com`; `frame-src` also `https://hooks.stripe.com`; `connect-src`: `https://api.stripe.com`. In the three places that hold the policy: `apps/web/nginx.conf`, `apps/web/src/csp.ts` (the `<meta>` tag of every build) and `infra/aws/cloudfront/security-headers.json` |

GPW-229 also plans a migration. The second one to merge takes the next number.

### Stripe endpoints used

| Call | When | What we keep |
|---|---|---|
| `POST /v1/customers` | First registration of a user | `cus_…` |
| `POST /v1/setup_intents` (`usage=off_session`) | Each registration | `seti_…`. The client secret is returned and never saved or logged |
| `POST /v1/payment_intents` (`customer`, `payment_method`, `off_session=true`, `confirm=true`) | The auction closes with a winner | `pi_…` |
| Event `setup_intent.succeeded` | Stripe verified the card | `pm_…` |
| Events `payment_intent.succeeded` and `payment_intent.payment_failed` | Result of a charge | Already in GPW-133 |

This table goes to the workbook of GPW-219.

## Decisions

**SetupIntent with Stripe's own fields.** Two options were left out. Stripe Checkout sends the buyer to another page, which is worse inside the Android and Windows apps. A form of our own would bring card numbers to our code, against NFR-013.

**The webhook verifies the card, not the answer of the browser.** A user could call our API and say that the card is fine. The form waits for `cardVerified` for a few seconds, which is the price of this choice.

**A winner without a card still pays with `pm_card_visa`.** Bidding without a card is still allowed, because the check before the bid is GPW-66 (criterion 4). Without this, every current user, the Postman flow and the k6 tests would stop working on the day of the merge. GPW-66 removes it.

**The attempt keeps its card.** Stripe refuses an idempotency key that is used again with other parameters. If the retry read the winner's current card, a change of card would leave the payment stopped.

## Plan

1. **Contract and migration.**
2. **Registration:** `RegisterCardUseCase`, port `CardProvider`, Stripe adapter. The Customer is created with an idempotency key made from the user id, so two requests at the same time create only one.
3. **Webhook:** the verifier reads the SetupIntent, and `VerifyCardUseCase` saves the card and sets the flag in one transaction, with the `provider_events` table that already avoids duplicates.
4. **Charge:** `ChargeWinnerService` copies the card to the attempt before calling Stripe.
5. **Postman folder** with the calls to Stripe. The key is a secret variable of each computer.

**Risks**

- **Card testing.** An endpoint that checks cards attracts abuse. It needs a token, and the request limit of GPW-226 must cover it.
- **Off-session authentication.** A bank can ask the buyer to confirm while they are away. The charge then fails, and the recovery is GPW-84.
- **Work outside the code.** The Stripe endpoint must be subscribed to `setup_intent.succeeded`, the publishable key must be set in QA, and the CloudFront policy must be updated. Whoever runs the QA release does it. PROD is not part of this task.
- **Overlap with pull request 230,** which changes `ChargeWinnerService`. It should be merged first.

## Tasks

- [ ] Contract and migration
- [ ] Registration
- [ ] Webhook
- [ ] Charge on the saved card
- [ ] Postman folder and table for GPW-219
- [ ] Content Security Policy, with Jhon

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 9 | Use case with a fake provider; controller with and without a token | Unit, web |
| 2, 4, 5 | Signed events against PostgreSQL: new, repeated, unknown and in the wrong order | Integration (Testcontainers) |
| 3 | Test card `4000 0000 0000 0002` with the Stripe CLI and the form | Manual |
| 6, 8 | Test cards `4242 4242 4242 4242` and `4000 0000 0000 0341`, with a capture of the test dashboard | Manual |
| 7 | Failed send, change of card, retry: same card and same key | Unit |
| Invariant 1 | Search of the log and the database after a registration: only Stripe ids | Manual |

## Out of scope

- The design of the form and the check before a bid (GPW-66).
- Several cards per user, or deleting a card.
- What happens after a declined charge (GPW-84).
- Live mode.
