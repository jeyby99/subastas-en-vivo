# Postman collection of the Live Auctions API

Integration tests of the contract in [`docs/api/openapi.yaml`](../openapi.yaml), the same calls the web app makes through `apps/web/src/api/http/httpApi.ts`. Jira: GPW-136. Spec: [`docs/specs/GPW-136-postman-collection.md`](../../specs/GPW-136-postman-collection.md).

| File | Content |
|---|---|
| `live-auctions.postman_collection.json` | The collection: nine folders, 54 requests, each with tests |
| `stripe-test-api.postman_collection.json` | The five calls to Stripe itself, in test mode: see [Stripe in test mode](#stripe-in-test-mode) |
| `local.postman_environment.json` | `baseUrl` of the local stack (`http://localhost:8081`), and the address and the passwords of Keycloak for folder 9 |
| `qa.postman_environment.json` | `baseUrl` of QA (`https://grupo2qa.programacionwebuce.net`, GPW-202) |
| `mock.postman_environment.json` | `baseUrl` of the [mock server](../../../infra/mock/README.md) (`http://localhost:4010`, GPW-234), to send single requests without the API. The collections need the real API, because the mock server has no memory |

## What it checks

| Folder | Requests | Main checks |
|---|---|---|
| 1. Accounts | Register seller and buyer, duplicate e-mail, short password, sign in, wrong password, `me` with and without token | `201`/`200` with token and user; `EMAIL_TAKEN`, `VALIDATION_ERROR`, `INVALID_CREDENTIALS`, `UNAUTHORIZED` |
| 2. Catalog | Publish, the same publish again, other data with the same key, closing time too soon, list, list with filters, detail, unknown id | Every field of `Auction`, `Location` header, `version = 1`; `201` then `200` with the same auction, `IDEMPOTENCY_KEY_REUSED`, `VALIDATION_ERROR`, `NOT_FOUND` |
| 3. Bidding | Seller bids, first bid, retry with the same key, bid too low, missing `Idempotency-Key`, history, new price | `SELLER_CANNOT_BID`, `201` then `200` with the same bid, `BID_TOO_LOW` with `params.minimum`, one bid in the history, `version = 2` |
| 4. Closed auction | Publish an auction that closes in 61 seconds, then bid after it closes | `AUCTION_CLOSED`. Slow on purpose: it waits about one minute |
| 5. SOAP example | `NumberToWords` of a public SOAP service | XML envelope answer. Not run in CI; see the [SOAP vs REST study](../../training/soap-vs-rest/README.md) |
| 6. Payments webhook and health | Start a card registration, Stripe webhook with a false signature, auctions of the staff, audit trail of an auction, search by meaning, question about the rules, health check | `201`, or `503` `PAYMENTS_UNAVAILABLE` without Stripe keys; `INVALID_SIGNATURE`; `404` without Keycloak; `200`, or `503` `ASSISTANT_UNAVAILABLE` without the assistant; `200` with `status` `UP`. Every endpoint of the contract has at least one request |
| 7. Auction result over SOAP | Read the WSDL, result of the auction of folder 4 over SOAP and over REST, unknown auction, wrong identifier (GPW-158) | The operation and the address; `CLOSED_WITHOUT_SALE` in both; `Client` faults with `NOT_FOUND` and `VALIDATION_ERROR` |
| 8. Catalog over GraphQL | Open auctions with four fields, one auction with its bids, auctions where the buyer bid, unknown auction, wrong number of bids, a query that is too expensive, a mutation (GPW-156) | Only the fields of the query, the price and the bid of folder 3; `NOT_FOUND`, `VALIDATION_ERROR`; the last two are rejected |
| 9. Staff sign-in (local only) | Sign in with Keycloak, then the staff route with the role `ADMIN`, without a token and without the role | `200`, `401` and `403`. Not run in CI, and it sends nothing without the two passwords of Keycloak or against QA. How to run it: [`infra/keycloak`](../../../infra/keycloak/README.md#run-the-folder-of-postman) |

**On QA, do not count folders 3 and 8 since GPW-66.** QA has the keys of Stripe, so a bid needs a verified card, and the buyer of each run is new:

- **Folder 3:** the first bid gets `CARD_REQUIRED`, which is the right answer there. The retry, the bid that is too low, the history and the new price fail too, because they need that bid. The bid of the seller and the one without `Idempotency-Key` still get their own errors.
- **Folder 8:** the first three requests fail, because they look for the price and the bid of folder 3. The other ones work.
- **The other folders** do not need an accepted bid. In folder 4, `AUCTION_CLOSED` comes before the card.

Run the whole collection on a computer, without the keys of Stripe, as CI does.

How the variables work:

- Each run registers **its own users** (`seller.<runId>@example.test`, `buyer.<runId>@example.test`), so the collection can run again and again on the same database.
- **Sign in saves the JWT** in the collection variable `buyerToken` (and registration saves `sellerToken`); the protected requests send it as `Authorization: Bearer` with no manual step.
- **No secret is stored in the files.** The password of the test users comes from the environment variable `testPassword`; if it is empty, a random password is created for the run.

## Run it in Postman

1. Start the API: `docker compose -f infra/compose.local.yml up --build -d` from the repository root (see the root README).
2. In Postman: **Import** the JSON files of this folder.
3. Choose the environment **Live Auctions local** in the top-right corner.
4. Open the collection, choose **Run**, keep the folders in their order (leave out *5. SOAP example* if you are offline) and start the run. Every test must be green.

## Full flow, from sign-in to payment

`full-flow.postman_collection.json` tells the whole story in order (GPW-220), for the demo and for CI. The other collection checks each endpoint and its errors.

| Folder | What happens |
|---|---|
| 1. Accounts and sign-in | A seller and two buyers, Ana and Luis, register and sign in |
| 2. Publish the auction | The seller publishes an auction that closes in 75 seconds; the buyers find it |
| 3. Bidding | Ana bids, Luis outbids her and repeats his bid with the same `Idempotency-Key`: it counts once |
| 4. Closing, winner and payment | The server closes the auction, Luis wins at his price, a late bid is rejected, and the payment result is read |

Import the file and run it from top to bottom with the same environments; no step is manual and it takes about 90 seconds. With payments off, as in the local stack without Stripe keys, the last step checks that nobody was charged. Every run creates three users and one auction: do not run it against PROD without the team's agreement. With Newman: `npx newman run docs/api/postman/full-flow.postman_collection.json --environment docs/api/postman/local.postman_environment.json`.

The same flow for Insomnia is in [`docs/api/insomnia`](../insomnia/README.md).

## Stripe in test mode

`stripe-test-api.postman_collection.json` makes the same calls to Stripe as our API, one by one (GPW-237): create a customer, start a card registration (SetupIntent), confirm it with a test card, read it, and charge the saved card. It goes straight to `api.stripe.com`, so it needs no local stack, and CI does not run it.

1. Import the file and open the **Variables** of the collection.
2. Write your own test key (`sk_test_...`, from the Stripe Dashboard in test mode) in the **Current value** of `stripeSecretKey`. Leave the initial value empty: the current one stays on your computer.
3. Run the five requests in order. The objects appear in the Stripe test dashboard.

A key that is empty or does not start with `sk_test_` stops the run before anything is sent. No request contains a card number: `pm_card_visa` is the name of Stripe's test card.

## Team workspace

Each member keeps the collection in a Postman workspace with the same name, **Live Auctions (Grupo 2)**, on their own account. The free Postman plan cannot invite people to a workspace, so every member imports the files from this repository, and the repository stays the source of truth.

1. In Postman: **Workspaces → Create Workspace**, name `Live Auctions (Grupo 2)`, type **Internal**, **Blank workspace**.
2. Inside it, **Import** (Ctrl+O) and paste these links one by one. No download is needed, because the repository is public:
   - `https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/docs/api/postman/live-auctions.postman_collection.json`
   - `https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/docs/api/postman/full-flow.postman_collection.json`
   - `https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/docs/api/postman/local.postman_environment.json`
   - `https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/docs/api/postman/qa.postman_environment.json`
3. Check that the workspace shows the collections **Live Auctions API** (nine folders, 54 requests) and **Live Auctions - Full flow** (four folders), and the environments **Live Auctions local** and **Live Auctions QA**.
4. Leave the **Initial value** of `testPassword` empty. If you want a fixed password, write it only in **Current value**, which stays on your computer.
5. Run it as in the previous section. **Live Auctions QA** uses the course domain and does not depend on the AWS lab. Every run creates test users and auctions in QA; never point it at PROD.

The links point to `dev`, which always has the newest collection. To bring a change into your workspace, import the links again and replace the old items. To change the collection, follow [Keep it up to date](#keep-it-up-to-date); an edit that stays only in a workspace is never run by CI.

## Run it with Newman

From the repository root, with the API running:

```bash
npx newman run docs/api/postman/live-auctions.postman_collection.json \
  --environment docs/api/postman/local.postman_environment.json \
  --folder "1. Accounts" --folder "2. Catalog" --folder "3. Bidding" --folder "4. Closed auction" --folder "6. Payments webhook and health" --folder "7. Auction result over SOAP" --folder "8. Catalog over GraphQL"
```

Against QA, use `--environment docs/api/postman/qa.postman_environment.json`.

**Request limits in QA and PROD (GPW-226).** The API accepts 10 writes a minute from one address (sign-up, sign-in, publish and bid together) and answers `429 TOO_MANY_REQUESTS` with `Retry-After` after that. Both collections send more writes than that in a few seconds, so against QA add a delay of 6.5 s between requests: the *Delay* field of the Postman runner, or `--delay-request 6500` with Newman. That takes about 2 minutes for the full flow and 3 to 4 minutes for this collection. The local stack and CI have no limit.

## In CI

The workflow [`.github/workflows/api-integration.yml`](../../../.github/workflows/api-integration.yml) runs on every pull request that changes `apps/api`, this folder or the Compose files: it starts PostgreSQL and the API with Docker Compose, runs folders 1 to 4 and 6 to 8 with Newman and keeps the JUnit report as the artifact `newman-report`. A failing test fails the pull request.

## Keep it up to date

When the contract changes in `docs/api/openapi.yaml`, change the collection in the same pull request: edit it in Postman and export it as *Collection v2.1* over this file, or edit the JSON directly. Keep the request names in English and one test per checked rule. One request of each endpoint describes what it receives and returns and has a saved example, a real answer with the JWT removed: update both when the contract changes.
