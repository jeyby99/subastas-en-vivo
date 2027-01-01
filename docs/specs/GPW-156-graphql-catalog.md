# GPW-156 — Read the catalog with GraphQL, asking only for the fields of each screen

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Julián Guevara |
| Reviewer | Steven Morales. Jhon Avila for the change in "Mi cuenta" |
| Approved by and date | Steven Morales, 2027-01-01 ([#377](https://github.com/jeyby99/subastas-en-vivo/pull/377)). The owner is the Product Owner of Sprint 5, so the reviewer approves this spec |
| Jira | GPW-156 (US-47) |
| Requirements | Research Task, unit 3; Implementation Task (GraphQL module); the study of GPW-15 |

## Context

The course asks for a read-only GraphQL endpoint, used by one screen. The study [GraphQL vs REST](../training/graphql-vs-rest/README.md) says that it helps when a screen needs data from several REST calls. The room of an auction needs two. "Mi cuenta" needs many more.

That page shows the auctions where the person placed a bid. No REST endpoint gives that, so it reads the list and then the complete bid history of **each** auction, one request at a time. QA has 24 auctions today, so opening the page needs 25 requests. It grows with the catalog: with 100 auctions, one visit passes the limit of 100 reads in a minute (GPW-226), and the page shows an error.

With GraphQL those histories become one request that asks only for what the page uses.

## Domain model (DDD)

- **Bounded context:** Catalog and Bidding, only the query side (ADR-0007). The endpoint is a new inbound adapter, next to the REST one.
- **Aggregate and entities touched:** the `Auction` aggregate and its `Bid` entities, only to read them.
- **Invariants this task must protect:**
  1. GraphQL and REST never give different data: they use the same query side, with its cache and replica (GPW-148, GPW-227).
  2. GraphQL changes nothing: the schema has no mutations.
  3. GraphQL gives nothing that REST keeps private.
  4. One request never costs much more than one REST read.
- **Domain events published or consumed:** none.
- **New terms:** none.

## Acceptance criteria

**The endpoint**

1. **Given** `POST /api/graphql`, **when** anyone asks for `auctions` or for `auction(id)`, with or without their `bids`, **then** the answer has only the fields of the query. `auctions` takes the same filters as REST: `status`, `category` and `q`.
2. **Given** the same auction read by REST and by GraphQL, **then** every field that both have is equal.
3. **Given** a list with its bids, **then** the API makes one query for the bids of all the auctions, not one for each auction.
4. **Given** `bids(bidderId, first)`, **then** the answer has the newest bids first, at most `first` for each auction, and only the ones of that person when `bidderId` is present.

**Errors**

5. **Given** an identifier that no auction has, or that is not a UUID, **then** `auction` is `null` with an error of code `NOT_FOUND`, as in REST.
6. **Given** a `first` outside 1 to 100, a `bidderId` that is not a UUID or a `q` of more than 100 characters, **then** the error has the code `VALIDATION_ERROR` and names the field.
7. **Given** a mutation, or a query for a field that is not in the schema, such as `idempotencyKey`, **then** it is rejected and no use case runs.
8. **Given** an unexpected error, **then** the answer has the code `INTERNAL_ERROR` without details, the error is in the log, and the alarm of failures (GPW-91) counts it once.

**Limits**

9. **Given** a query with a cost over 100, more than 1,000 tokens or more than 10,000 characters, **then** it is rejected and no use case runs.
10. **Given** more than 100 reads in a minute from one host, REST and GraphQL together, **then** the next one gets `429`, where the request limits are on (GPW-226).

**The screen and the tests**

11. **Given** a catalog with any number of auctions, **when** a person opens "Mi cuenta", **then** the page asks for the bids with one request, and shows the same texts and auctions as today.
12. **Given** that this request fails, **then** "Mis subastas" still shows, and "Mis pujas" shows today's error with its retry button.
13. **Given** the Postman collection, **then** it checks both queries, `NOT_FOUND` and an expensive query, also in CI.
14. **Given** the study of GPW-15, **then** it compares both styles with numbers measured in this project: requests, bytes and time.

## Contract

`apps/api/src/main/resources/graphql/catalog.graphqls` is the only source. If the code and the schema do not agree, a test fails.

```graphql
type Query {
  "The auctions that match the filters, the soonest closing first."
  auctions(status: AuctionStatus, category: Category, q: String): [Auction!]!
  auction(id: ID!): Auction
}

type Auction {
  id: ID!
  title: String!
  # ... the other public fields of REST, except watchers
  seller: Seller!
  winner: Winner
  "Newest first. bidderId leaves only the bids of one person."
  bids(bidderId: ID, first: Int! = 20): [Bid!]!
}

type Bid { id: ID! bidderId: ID! bidderName: String! amount: Float! status: BidStatus! createdAt: String! }
```

| Interface | Change |
|---|---|
| `POST /api/graphql` | New, public. `GET` is not accepted |
| Errors | `errors[].extensions` has `code` and `params`, with the codes of REST. A query that is wrong itself has only the `classification` of the standard |
| `AuctionQueries` and its use case | One new query: the bids of several auctions |
| REST, STOMP and database | None. `ix_bids_auction_created_at` already serves the new query |

The query of "Mi cuenta":

```graphql
query AuctionsWithABidOf($userId: ID!) { auctions { id bids(bidderId: $userId, first: 1) { id } } }
```

## Decisions

I checked the behaviour of the library in a small project outside the repository, with the version that our Spring Boot brings (Spring for GraphQL 2.1.1, GraphQL Java 26.2).

**"Mi cuenta", not a new demo page.** It is a real problem that GraphQL solves, and nobody has to maintain a page that the users never see. Its design does not change. The list of auctions stays in REST, because the live events update that copy.

**Under `/api/`.** Nginx, CloudFront and the API Gateway already send `/api/*` to the API, so nothing changes in AWS.

**Two fields of REST stay out.** `watchers` is always 0. `idempotencyKey` is a detail of the person who placed the bid, and no screen uses it.

**The cost of a query has a limit.** The request limit counts requests, but one GraphQL request can ask for the same thing many times, each time with another name (an alias). Each `auctions` or `auction` costs 40, each `bids` 10 and any other field 1. An alias costs 20 more. All the fields of the list with its 20 newest bids fit in 100, and two lists do not. Without the price of the alias, a query with 60 names for `description` got 12 MB for 100 auctions.

**In the list, each bid also has a price.** The API reads them for every auction, so `bids(first: 30)` in the list costs 30, not 10. For one auction it is always 10, and the 100 bids fit. I added this after a test with 100 auctions and the memory that the API has in QA (512 MB). Without this price, one query got 4 MB, and with 20 of them at the same time the other reads waited up to 25 seconds. Now the largest one gets about 1 MB, and they wait less than 1 second.

**The length of the text also has a limit.** The library does not count `__typename` in the cost. With its default limits, a query could repeat it thousands of times for each auction. With 1,000 tokens, the most that this trick got for 100 auctions was 550 KB. The standard introspection query fits.

**A failure counts in the alarm, although it is HTTP `200`.** GraphQL answers `200` when a query fails inside. The alarm of GPW-91 looks only at HTTP `5xx`, so it would never see a failure of GraphQL. It is the opposite of SOAP, where wrong requests were counted as failures (GPW-158).

**The bids of several auctions are not saved in the cache.** They depend on the person and on `first`, so each person would fill the memory. The query follows the rule of the searches with text: the replica, or the primary database just after a change.

**The schema can be read in every environment, without GraphiQL.** The repository is public, so hiding the schema protects nothing. The GraphiQL page of Spring loads its code from another site and is only for development. Postman does the same work.

**No new library in the web.** One query does not need Apollo. The client that the app already has sends it.

## Plan

1. `AuctionQueries`: the bids of several auctions, in the primary database, the replica and the class of the cache. A new input port for it.
2. The schema and `auction/adapter/in/graphql`: the two queries, the bids in one batch, the errors and the limits.
3. The public route in `SecurityConfiguration`, the read limit and the meter of the alarm.
4. Web: the new call in the HTTP client and in the demo client, and "Mi cuenta".
5. Postman, the comparison in the study and `as-built.md`.

**Risks**

- **Two `bids` in one query.** The library groups by key. If the key is only the auction, two `bids` with other arguments get the same answer. The key needs the auction, `bidderId` and `first`. It has its own test.
- **The primary and the replica must answer the same.** Both run the same SQL (`LatestBidsSql`), and `ReplicaAuctionQueriesTest` compares their answers.
- **The mock server (GPW-234) follows `openapi.yaml`, so it has no GraphQL.** With it, "Mis pujas" shows its error. The demo mode and the local stack work.
- **The web and the API are deployed one after the other.** For those minutes, a new page with an older API shows the error of "Mis pujas" and its retry button.
- **`bidderId` is public, and GraphQL makes it easier to use.** The bid history of REST already shows it, and [`owasp.md`](../security/owasp.md) has it as an open risk (A01). In REST, finding the auctions where one person placed a bid takes the list and the history of each auction. With `bids(bidderId: ...)`, anyone who knows that identifier gets them with one request. When that risk is closed, this argument has to change too: for example, "Mi cuenta" can use the person of the token, without sending an identifier.
- **Conflicts with #371.** Both add a public route, a read limit, a rule of the alarm and a Postman folder. This branch takes `dev` again after that merge.

## Tasks

- [x] The bids of several auctions, with the comparison between the two databases
- [x] Schema, queries and errors
- [x] Limits, public route and alarm
- [x] "Mi cuenta" with one request
- [x] Postman, study and architecture document

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 4 to 7 | HTTP calls to the real port, with PostgreSQL in Docker. Criterion 2 reads the same auctions by REST | Integration |
| 3 | Counts the SQL statements with 2 and with 20 auctions | Integration |
| 8 | A use case that fails: the answer, the log and the number that the alarm reads | Integration |
| 9 | The largest useful query passes. Two lists, too many bids in the list, a repeated `description`, 1,000 repeated names and a long text do not | Integration |
| 10 | `RequestLimitFilterTest` | Unit |
| 11, 12 | Vitest: one request with 2 and with 20 auctions, the same texts, and the failure. Then the real page in the local stack, on phone and desktop sizes | Unit and manual |
| 13 | Newman against the local stack, and in CI | API test |
| 14 | A script that opens the page both ways and measures it in the local stack | Manual |

## Out of scope

- Mutations and subscriptions. The bids stay in REST, and the live events in STOMP.
- The other screens, and the removal of any REST endpoint.
- Pages of results for `auctions`. REST does not have them either.
- Private data and the queries of the staff.

## Open questions

- **For Jhon:** is it fine that "Mi cuenta" gets its bids from GraphQL? Only the source of the data changes, not the design.
