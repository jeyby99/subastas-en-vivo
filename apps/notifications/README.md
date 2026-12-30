# Notification service (gRPC)

A small server that gets one call when an auction closes and writes the notices for the seller and the winner in its log. Jira: GPW-157. Spec: [`GPW-157-grpc-notifications.md`](../../docs/specs/GPW-157-grpc-notifications.md).

**It sends nothing to anybody.** The e-mails belong only to the n8n workflow of GPW-154. This service shows an internal call over gRPC: a Java client and a Node server that share one contract, [`notifications.proto`](../api/src/main/proto/notifications.proto).

## See it in the local stack

```bash
docker compose up --build -d
docker compose logs -f notifications
```

Publish an auction at http://localhost:8080 with one hour or less, place a bid from another account and wait for the close. The log shows one line for the seller and one for the winner. Without bids there is one line, for the seller.

The API finds the service at `APP_NOTIFICATIONS_ADDRESS` (`compose.yaml`). It waits one second at most, in its own threads, and does not try again. If the service is stopped, the auction closes and is charged as always, and the log of the API has one warning:

```bash
docker compose stop notifications      # then close another auction, and: docker compose logs api
```

## Run it alone

With Node 22.23.4 or later:

```bash
cd apps/notifications
npm ci
npm test
npm start          # port 50051; PORT changes it
```

Each notice is one line of JSON, with ids and never names or e-mails:

```json
{"auctionId":"a1","to":"ana","role":"SELLER","text":"\"Vintage camera\" closed at 125.50"}
```

## Call it by hand

In Postman, create a **gRPC** request to `localhost:50051`, import `notifications.proto`, and choose `Notifications / AuctionClosed`:

```json
{
  "auction_id": "a1",
  "title": "Vintage camera",
  "outcome": "OUTCOME_WITH_WINNER",
  "seller_id": "ana",
  "winner_id": "sara",
  "final_price": "125.50"
}
```

| Call | Answer |
|---|---|
| With a winner | `notices: 2` |
| `OUTCOME_WITHOUT_BIDS` | `notices: 1`, for the seller |
| The same auction again | `notices: 0`, and nothing in the log |
| Without `auction_id` or `outcome` | `INVALID_ARGUMENT` |

## Limits

- **It remembers the announced auctions in memory.** A restart forgets them. That is enough while the API calls once per auction and never repeats a call.
- **The connection has no TLS.** It is only for the private network of Docker Compose. QA and PROD do not have this service.
