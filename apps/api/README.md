# apps/api

Backend API built with **Java 17 and Spring Boot**: REST endpoints, WebSocket (STOMP) for real-time bids, security with JWT.

Status: placeholder. Architecture details are being defined in `docs/`.

## Payments with Stripe in test mode (GPW-133)

When an auction closes with a winner, the API charges the winning bid with a Stripe PaymentIntent in
**test mode** (test card `pm_card_visa`, amount taken from the winning bid) and waits for Stripe's signed
webhook at `POST /api/webhooks/stripe`. `payment_intent.succeeded` turns the auction's `outcome` into
`SOLD`; `payment_intent.payment_failed` leaves it `PENDING` with `paymentStatus` `FAILED`.

| Variable | Value | Without it |
|---|---|---|
| `STRIPE_SECRET_KEY` | Secret key of the test mode, `sk_test_...`. Any other key stops the start | Auctions close and nobody is charged |
| `STRIPE_WEBHOOK_SECRET` | Signing secret of the webhook endpoint, `whsec_...` | Every webhook gets `400` |

Both are secrets: keep them in your shell or in a `.env` file next to `compose.yaml` (ignored by Git),
never in the repository.

### Local end-to-end test

1. In the [Stripe Dashboard](https://dashboard.stripe.com), turn on **Test mode** and copy the secret key
   from **Developers > API keys**.
2. Install the [Stripe CLI](https://docs.stripe.com/stripe-cli) (1.56 or later), run `stripe login`, then
   leave this running. It prints the `whsec_...` secret and forwards the two events the API handles:

   ```powershell
   stripe listen --events payment_intent.succeeded,payment_intent.payment_failed --forward-to localhost:8081/api/webhooks/stripe
   ```
3. Start the stack with both values (PowerShell):

   ```powershell
   $env:STRIPE_SECRET_KEY = "sk_test_..."; $env:STRIPE_WEBHOOK_SECRET = "whsec_..."; docker compose up -d --build api
   ```

4. Publish an auction that closes in a couple of minutes, bid on it with another account, and wait.
   The PaymentIntent appears under **Payments** in the Stripe Dashboard, `stripe listen` shows
   `payment_intent.succeeded` answered with `200`, and `GET /api/auctions/{id}` shows `"outcome": "SOLD"`
   and `"paymentStatus": "SUCCEEDED"`.

Without a Stripe account, the automated tests cover the same flow with a simulated provider and
webhooks signed in the test (`StripeWebhookIntegrationTest`).

### When Stripe refuses a charge

An attempt that does not reach Stripe stays `PENDING`. The API sends it again every 15 seconds with the
same idempotency key only when the failure can change on its own (no answer, `409`, `429` or `5xx`). Any
other answer (an invalid request, a wrong key, a key already used with other parameters) is logged once
as an error and saved in `payment_attempts.send_error`, and the attempt is no longer sent. After fixing
the cause, send it again by clearing the column:

```sql
select id, send_error from payment_attempts where send_error is not null;
update payment_attempts set send_error = null where id = '<attempt id>';
```

Stripe keeps an idempotency key for 24 hours: an attempt refused with `IdempotencyException` can only be
sent again after that.

### QA

Fill `STRIPE_SECRET_KEY` and `STRIPE_WEBHOOK_SECRET` in `qa.env` on the server (see
`infra/qa.env.example`). The Stripe webhook endpoint is `<ApiGatewayUrl>/api/webhooks/stripe` with the
events `payment_intent.succeeded` and `payment_intent.payment_failed`. PROD keeps payments off.
