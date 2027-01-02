# apps/api

Backend API built with **Java 17 and Spring Boot**: REST endpoints, WebSocket (STOMP) for real-time bids, security with JWT.

Architecture: hexagonal (ports and adapters), see [ADR-0003](../../docs/architecture/adr/0003-hexagonal-api.md). The REST and realtime contract is [`docs/api/openapi.yaml`](../../docs/api/openapi.yaml).

## API documentation (Swagger UI)

The API serves Swagger UI at `/api/docs` and the generated OpenAPI document at `/api/docs/openapi.json` (GPW-132). Both are behind their own HTTP Basic login, separate from the users' JWT. They are off unless the environment sets `APP_DOCS_ENABLED=true`; local and QA turn them on, each with its own password. PROD keeps them off until it is served over HTTPS (GPW-121, GPW-167).

| Environment | URL | Docs login |
|---|---|---|
| Local stack (`docker compose up`) | http://localhost:8081/api/docs | User `docs`, password `local-only-docs-password` (set in `compose.yaml`, local only) |
| QA | https://grupo2qa.programacionwebuce.net/api/docs | `APP_DOCS_USER` and `APP_DOCS_PASSWORD` in the [environment properties](../../infra/beanstalk/README.md) of Beanstalk. Ask the account owner |
| PROD | Off (`404`). It can be turned on after the release that serves PROD only over HTTPS (GPW-121, GPW-167) | Its own login, different from the one of QA |

To call a protected endpoint from Swagger UI:

1. Open **Auth → POST /api/auth/login**, choose *Try it out*, send an e-mail and password, and copy `token` from the response.
2. Choose **Authorize** (top right), paste the token (without `Bearer`) and confirm.
3. Call the endpoint, for example **Bids → POST /api/auctions/{id}/bids** with an `Idempotency-Key` header. Swagger UI sends `Authorization: Bearer <token>`.

The generated document must match `docs/api/openapi.yaml`: `OpenApiContractTest` fails when a controller or the contract changes alone.

| Variable | Default | Meaning |
|---|---|---|
| `APP_DOCS_ENABLED` | `false` | Serves Swagger UI and the OpenAPI document |
| `APP_DOCS_USER` | empty | Docs login user. Required when the docs are on |
| `APP_DOCS_PASSWORD` | empty | Docs login password. Required when the docs are on; never in Git |

## SOAP for partner systems (GPW-158)

`POST /api/soap` has one operation, `GetAuctionResult`: how an auction ended and for how much. It is public and gives only a part of what `GET /api/auctions/{id}` gives. The contract is [`auctions.xsd`](src/main/resources/soap/auctions.xsd); the WSDL (`/api/soap/auctions.wsdl`) and the Java classes are generated from it, so change the XSD and never the classes.

| Variable | Default | Meaning |
|---|---|---|
| `APP_SOAP_ADDRESS` | empty | Public address of the service, written in the WSDL. Empty: the address of the request |

Postman has the requests in the folder *7. Auction result over SOAP*. The comparison with REST is in the [SOAP vs REST study](../../docs/training/soap-vs-rest/README.md#our-own-endpoint-the-same-answer-in-soap-and-in-rest).

## Staff routes (GPW-146)

`/api/admin/**` is only for the people of the team, who sign in with Keycloak. It has its own security chain (`StaffSecurityConfiguration`): a token of Keycloak opens nothing else, and the JWT of a buyer or a seller does not open it, even with `ADMIN` in our database.

| Variable | Default | Meaning |
|---|---|---|
| `APP_STAFF_ISSUER` | empty | Address of the realm as the browser sees it. Empty: the staff routes answer `404` |
| `APP_STAFF_JWKS_URL` | empty | Where the API reads the public keys of Keycloak. Required when there is an issuer |

The API reads the keys on the first staff request, so it starts without Keycloak. Each `401` and `403` of these routes writes one `ACCESS_DENIED` line in the log.

## Payments with Stripe in test mode (GPW-133)

When an auction closes with a winner, the API charges the winning bid with a Stripe PaymentIntent in
**test mode** (amount taken from the winning bid) and waits for Stripe's signed
webhook at `POST /api/webhooks/stripe`. `payment_intent.succeeded` turns the auction's `outcome` into
`SOLD`; `payment_intent.payment_failed` leaves it `PENDING` with `paymentStatus` `FAILED`.

| Variable | Value | Without it |
|---|---|---|
| `STRIPE_SECRET_KEY` | Secret key of the test mode, `sk_test_...`. Any other key stops the start | Auctions close and nobody is charged |
| `STRIPE_WEBHOOK_SECRET` | Signing secret of the webhook endpoint, `whsec_...` | Every webhook gets `400` |
| `STRIPE_PUBLISHABLE_KEY` | Publishable key of the same account, `pk_test_...`. Any other key stops the start | Nobody can register a card |

The first two are secrets: keep them in your shell or in a `.env` file next to `compose.yaml` (ignored by
Git), never in the repository. The publishable key is public, but it goes with them, because each
environment uses its own account.

### Local end-to-end test

1. In the [Stripe Dashboard](https://dashboard.stripe.com), turn on **Test mode** and copy the secret key
   from **Developers > API keys**.
2. Install the [Stripe CLI](https://docs.stripe.com/stripe-cli) (1.56 or later), run `stripe login`, then
   leave this running. It prints the `whsec_...` secret and forwards the three events the API handles:

   ```powershell
   stripe listen --events payment_intent.succeeded,payment_intent.payment_failed,setup_intent.succeeded --forward-to localhost:8081/api/webhooks/stripe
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

### Registering a card (GPW-237)

`POST /api/payments/card-registrations` creates a Stripe SetupIntent for the signed-in user and answers
`{ clientSecret, publishableKey }`. The browser gives both to Stripe.js and the user types the card in
Stripe's own fields, so **the number, the expiry date and the security code never reach this API**. When
Stripe accepts the card it sends the signed event `setup_intent.succeeded`; only then the API saves the
card's id (`pm_...`) and `GET /api/auth/me` answers `cardVerified: true`.

- One Stripe Customer per user, created with the first registration. It carries the user id and no
  personal data.
- With several verified cards, the one in use is the registration that **started** last, whatever the
  order of the events.
- It needs the secret key and the publishable key. Without one of them, or when Stripe does not answer
  within a few seconds, the answer is `503 PAYMENTS_UNAVAILABLE` and nothing is saved.
- The saved ids belong to one Stripe account. After changing the keys to another account, the users who
  already had a Customer get `503` until their rows in `payment_customers` and `card_registrations` are
  deleted.

To test it without the form, run the same SetupIntent from Postman: see
[`docs/api/postman`](../../docs/api/postman/README.md#stripe-in-test-mode).

### Which card the winner pays with (GPW-237)

- **With a verified card:** their Stripe Customer and their card in use, with `off_session=true`, because
  nobody is on the page when the auction closes. The attempt keeps both ids, so a retry always sends the
  first card, even if the winner has changed it.
- **Without one:** Stripe's shared test card `pm_card_visa`, until GPW-66 asks for a card before the bid.
  These attempts have an empty `customer_reference`, and they do not prove that the winner's card works.
- **If the bank declines the card,** Stripe answers `402` with the id of the payment. The API saves that id,
  and the signed event `payment_intent.payment_failed` moves the attempt to `FAILED`. It is not sent again.
- **After a decline, the winner has 24 hours to register another card (GPW-85).** When Stripe verifies it, the
  API saves the next attempt of each declined purchase of that user, with the same amount and deadline and its
  own idempotency key, and sends it. If the card had already changed during the declined charge, the next attempt
  starts at once. The deadline is in `payment_attempts.recovery_deadline` and another decline never moves it.
  The same registered card is never charged twice for one purchase. If the winner registers the same physical card
  again, Stripe gives it a new id, so it is a new try.
- **When the 24 hours end,** the job of the retries closes the auction as `CLOSED_WITHOUT_SALE` (GPW-89). It waits
  for a charge in progress. An attempt with a `send_error` is also in progress for the API: see the next section.

### When Stripe refuses a charge

An attempt that does not reach Stripe stays `PENDING`. The API sends it again every 15 seconds with the
same idempotency key only when the failure can change on its own (no answer, `409`, `429` or `5xx`). Any
other answer except a declined card (an invalid request, a wrong key, a key already used with other
parameters) is logged once as an error and saved in `payment_attempts.send_error`, and the attempt is
no longer sent. After fixing the cause, send it again by clearing the column:

```sql
select id, send_error from payment_attempts where send_error is not null;
update payment_attempts set send_error = null where id = '<attempt id>';
```

Stripe keeps an idempotency key for 24 hours: an attempt refused with `IdempotencyException` can only be
sent again after that.

### QA

`STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET` and `STRIPE_PUBLISHABLE_KEY` are environment properties of the
QA Beanstalk environment (GPW-170, GPW-237, see `infra/beanstalk/README.md`). The Stripe webhook endpoint is
`https://d3c4b42o70et93.cloudfront.net/api/webhooks/stripe` with the events `payment_intent.succeeded`, `payment_intent.payment_failed` and `setup_intent.succeeded`. PROD keeps payments off.

## E-mails of a closed auction with n8n (GPW-154)

After each close, and after a declined charge (GPW-85), the API calls a workflow of n8n, which writes the e-mails. It is only for local use: see
[`infra/n8n/README.md`](../../infra/n8n/README.md).

| Variable | Value | Without it |
|---|---|---|
| `APP_N8N_WEBHOOK_URL` | Address of the webhook, `http://n8n:5678/webhook/auction-closed` in Docker | The API calls nobody |
| `APP_N8N_WEBHOOK_TOKEN` | The token that n8n expects in the header `X-Webhook-Token` | With the address set, the API does not start |

## Search by meaning and assistant of the rules (GPW-153)

`POST /api/assistant/auction-search` and `POST /api/assistant/questions`. Both need the four first values; without one of them they answer `503 ASSISTANT_UNAVAILABLE` and the rest of the API does not change. QA and PROD do not have them.

| Variable | Value |
|---|---|
| `APP_VECTOR_DATASOURCE_URL` | JDBC address of a PostgreSQL with pgvector, with its user and password. Never the database of the auctions |
| `APP_AI_API_KEY` | Key of Google Gemini. It is a secret: keep it in the `.env` file next to `compose.yaml` |
| `APP_AI_MODEL` | Language model, `gemini-3.5-flash-lite` in the local stack |
| `APP_AI_EMBEDDING_MODEL` | Model of the embeddings, `gemini-embedding-2` in the local stack. A change prepares all the vectors again |
| `APP_AI_DAILY_LIMIT` | Searches, questions and suggestions of everybody in one day (UTC). 100 by default. `0` stops them |
| `APP_AI_DAILY_LIMIT_PER_USER` | The most of them that one user can make. 20 by default. The counts are in memory: they start again with the API |
| `APP_ASSISTANT_MAXIMUM_DISTANCE` | A rule farther than this from the question is not used. The evaluation below decides it |

How to start it: [`infra/README.md`](../../infra/README.md). Its architecture: [`embeddings.md`](../../docs/architecture/embeddings.md). The rules that it knows are in [`rules.md`](src/main/resources/assistant/rules.md), in Spanish: when a rule changes in the code, change it there too.

### Evaluation with the real provider

The normal tests use a fake Gemini, so they prove our code and not the quality of the answers. This one asks 20 questions and makes 5 searches with your key, in about three minutes, and writes [`docs/quality/assistant-evaluation.md`](../../docs/quality/assistant-evaluation.md). Run it again after a change in the rules, the models or the maximum distance. In PowerShell, from `apps/api`, with the key in your shell:

```powershell
$env:ASSISTANT_EVALUATION = "true"; $env:APP_AI_MODEL = "gemini-3.5-flash-lite"; $env:APP_AI_EMBEDDING_MODEL = "gemini-embedding-2"; ./mvnw test "-Dtest=AssistantEvaluationTest"
```

## Suggestion of a title and a description from a photo (GPW-152)

`POST /api/auctions/suggestion` sends the photo of the form to Gemini and answers a first text. It needs only `APP_AI_API_KEY` and `APP_AI_MODEL`; without one of them it answers `503 SUGGESTION_UNAVAILABLE`, and publishing works the same. It shares the limits of the day with the assistant. Each request writes one line, `Item suggestion: <result>, in <n> ms`, without the photo, the texts or the key.

The tests use a fake Gemini. A real call, with photos of the team and without people, is done by hand.

## The catalog with GraphQL (GPW-156)

`POST /api/graphql` reads the auctions and their bids. It is public, as `GET /api/auctions`, and it cannot write. The schema is [`catalog.graphqls`](src/main/resources/graphql/catalog.graphqls):

```bash
curl http://localhost:8081/api/graphql -H "Content-Type: application/json" \
  -d '{"query": "{ auctions(status: OPEN) { title currentPrice bids(first: 3) { bidderName amount } } }"}'
```

- **Errors** come with HTTP `200`, in `errors[].extensions.code`, with the codes of REST.
- **Limits:** a query can cost 100 at most, with 1,000 tokens and 10,000 characters. The list or one auction costs 40, the bids 10, any other field 1, and an alias 20 more. In the list, `bids(first: 30)` costs 30, because it is read for every auction. The request limits count it as a read.
- **Failures:** the alarm of GPW-91 counts them, although their status is `200`.

The Postman folder *8. Catalog over GraphQL* has examples. How it compares with REST: [the study](../../docs/training/graphql-vs-rest/README.md). Spec: [`GPW-156`](../../docs/specs/GPW-156-graphql-catalog.md).

## Tests

`./mvnw verify` runs the unit tests and the integration tests against PostgreSQL 17 in Docker (Testcontainers), so Docker must be running.
