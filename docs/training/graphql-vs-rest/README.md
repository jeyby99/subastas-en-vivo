# GPW 15 GraphQL and REST

REST maps HTTP operations to resources, for example GET /api/auctions/42 and POST /api/auctions/42/bids. GraphQL exposes a typed schema. Clients select fields, the server validates the operation, and resolvers supply field values. Writes use mutations and GraphQL also defines subscriptions.

A read dashboard could request an auction, its item and three recent bids in one GraphQL operation. Compare that workflow against one tailored REST endpoint before adding a GraphQL layer. REST keeps the current bid contract and has familiar URL-based HTTP caching. GraphQL suits views with varied projections but requires authorization per resolver, batching to limit N+1 database calls and operation cost limits. Keep bid transactions in the service regardless of transport.

Example: `query AuctionCard($id: ID!) { auction(id: $id) { id currentPrice item { title } } }`

Sources: [GraphQL queries](https://graphql.org/learn/queries/) and [HTTP semantics](https://www.rfc-editor.org/rfc/rfc9110).
