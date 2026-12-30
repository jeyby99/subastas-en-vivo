# Mock server and mock data

A server that answers like [`docs/api/openapi.yaml`](../../docs/api/openapi.yaml), without the API or the database, and one set of invented data for it and for the local database. Jira: GPW-234. Spec: [`GPW-234-mock-server.md`](../../docs/specs/GPW-234-mock-server.md).

## Use it

From the root of the repository, with Docker running:

```bash
docker compose up mock --wait                               # start: http://localhost:4010
docker compose exec mock node /mock/check.mjs               # check every answer against the contract
docker compose rm --stop --force mock                       # stop
```

Change the port with `MOCK_PORT`. In Postman, import `docs/api/postman/mock.postman_environment.json` and choose **Live Auctions mock**.

## Choose the answer

Without anything else, the server gives the first success of the operation. It answers `401` without a token and `400` with an invalid body. Any text works as a token. For another answer, send the `Prefer` header:

| Header | Answer |
|---|---|
| `Prefer: code=409, example=auctionClosed` | An error of the contract |
| `Prefer: example=sold` | One auction or its bids: `open`, `openNoBids`, `sold`, `paymentPending`, `paymentDeclined`, `closedWithoutSale` |
| `Prefer: example=open` | In the list: `all`, `open`, `closed`, `empty` |
| `Prefer: example=pendingPayment` | `GET /api/auth/me` of a user whose charge was declined. Their bid: `Prefer: code=409, example=paymentPending` |
| `Prefer: code=201` | An accepted bid. Without it, `POST /bids` answers `200`, the one of a retry |

```bash
curl -H "Prefer: example=sold" http://localhost:4010/api/auctions/any-id
```

**It has no memory.** A bid does not change the price, the list ignores the filters, and there are no STOMP events. To test a flow, use the local stack.

**A warning in its log is expected:** `paymentStatus must be equal to one of the allowed values`. The contract allows `null` there, but Prism reads `nullable` next to `allOf` more strictly. The answer is sent as it is.

## Load the same data in the local database

With the local stack running (`docker compose up --build -d`) and Node 22 or later:

```bash
node infra/mock/seed-local-db.mjs
```

It creates four users, with the password `demo1234`, and six auctions: two open and four closed. Each run adds six new auctions and deletes nothing. `--print` only shows the SQL, and `--project=<name>` is for a stack started with `docker compose -p <name>`.

**Never in QA or PROD.** The script has no address or password to change. It stops before writing if Docker points to another computer, if the local database is not running, or if its password is not the public one of `compose.yaml`.

## Change the data or the contract

- **Contract:** edit `openapi.yaml` and start the server again. There is no copy to update.
- **Data:** edit `mock-data.json`. It has only what cannot be worked out. The price, the leader, the winner and the outcome come from the bids, and a bid that breaks a rule stops the start.
- Run the check. It also runs in CI, and it fails if the data no longer fits the contract.

| File | What it does |
|---|---|
| `mock-data.json` | Users, auctions, bids and payments |
| `mock-data.mjs` | Turns them into the shapes of the contract |
| `build-contract.mjs` | Adds them to the contract as examples, when the container starts |
| `check.mjs` | Calls every status and example, and validates the bodies |
| `seed-local-db.mjs` | Loads them in the local database |
