# GPW 15 GraphQL and REST

REST maps HTTP operations to resources, for example GET /api/auctions/42 and POST /api/auctions/42/bids. GraphQL exposes a typed schema. Clients select fields, the server validates the operation, and resolvers supply field values. Writes use mutations and GraphQL also defines subscriptions.

A read dashboard could request an auction, its item and three recent bids in one GraphQL operation. Compare that workflow against one tailored REST endpoint before adding a GraphQL layer. REST keeps the current bid contract and has familiar URL-based HTTP caching. GraphQL suits views with varied projections but requires authorization per resolver, batching to limit N+1 database calls and operation cost limits. Keep bid transactions in the service regardless of transport.

Example: `query AuctionCard($id: ID!) { auction(id: $id) { id currentPrice item { title } } }`

## Our own endpoint: the same page in REST and in GraphQL

Since GPW-156 the API also answers the catalog in GraphQL, only to read. "Mi cuenta" uses it, because the page needs something that no REST endpoint gives: the auctions where the person placed a bid. The table compares the page before and after the change. The numbers are from the local stack on 31/12/2026, with 102 auctions, 100 of them with 120 bids. Each time is the median of four visits with the browser.

| | REST | GraphQL |
|---|---|---|
| Requests for the bids | 102, one for each auction | 1 |
| Data for the bids | 3.2 MB: the complete history of every auction | 5.7 KB: the identifiers, and one bid of this person |
| Time to load the bids | 412 ms | 92 ms |
| Queries to the database for the bids | One for each auction that is not in the cache | One for all |
| Limit of 100 reads in a minute (GPW-226) | One visit passes it, and the page shows an error | One visit is one read |
| List of auctions for the cards | 98 KB, all the fields | 15 KB, five fields |
| Contract | [`openapi.yaml`](../../api/openapi.yaml), written by hand. A test compares it with the controllers | [`catalog.graphqls`](../../../apps/api/src/main/resources/graphql/catalog.graphqls). A test compares it with the code |
| Unknown auction | HTTP `404`, code `NOT_FOUND` | HTTP `200`, code `NOT_FOUND` inside `errors` |

What building it taught us:

- **GraphQL does not solve N+1 alone.** It moves it from the browser to the server. Without a batch, the API would make one query to the database for each auction.
- **One request can be very expensive.** The limit of requests is not enough. Our first version let one query ask for 4 MB. With the memory of QA and 20 of them at the same time, the other reads waited up to 25 seconds. Each query now has a maximum cost, and the largest answer is about 1 MB.
- **The error status says nothing.** A failure of the server is also HTTP `200`. Our alarm looks at the status, so it needed its own count for GraphQL.
- **A REST endpoint could do it too.** `GET /api/me/bids` would be simpler for this page alone. GraphQL is worth its cost when several screens need different fields of the same data.

**Conclusion:** REST stays as the API of our apps, and every write stays in it. GraphQL is useful for the screens that join data of several auctions.

**Try it:** the Postman collection has the folder *8. Catalog over GraphQL*, and the [README of the API](../../../apps/api/README.md) has one example with `curl`.

Sources: [GraphQL queries](https://graphql.org/learn/queries/) and [HTTP semantics](https://www.rfc-editor.org/rfc/rfc9110).
