# GPW-149 — The story of each auction in MongoDB

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Julián Guevara |
| Reviewer | Steven Morales |
| Approved by and date | Pending. The owner is the Product Owner of Sprint 5, so the reviewer approves this spec |
| Jira | GPW-149 (US-40), with GPW-80 (US-22) and GPW-90 (US-32) |
| Requirements | Instructor's requirement 11 (a document database); FR-037, FR-038 |

## Context

To explain an auction today, somebody has to join five tables of PostgreSQL. The instructor also asks for a document database. This task keeps the story of each auction in MongoDB, as a list of events in order, and gives it to the staff in one read-only route.

**It is a copy.** The record that counts is PostgreSQL: `bids`, `payment_attempts` and the `rejected_bids` of GPW-80 (#302). If both disagree, PostgreSQL is right.

## Domain model (DDD)

- **Bounded context:** Bidding and Payments, only to read their events.
- **Aggregate and entities touched:** none.
- **Invariants this task must protect:**
  1. MongoDB never delays, changes or stops a bid, a close or a charge.
  2. Nothing is written before the commit of the operation that it tells.
  3. The story has no card data, e-mail, display name or IP address. It has the ids of the users.
  4. No operation of the API changes or deletes an event.
- **Domain events consumed:** auction published, bid accepted and auction closed (`AuctionEvents`), payment changed (`PaymentNotifications`), and the rejected bid of GPW-80.
- **New term:** *Audit trail*: the events of one auction, in the order in which they happened.

## Acceptance criteria

1. **Given** an auction that is published, gets bids, closes and is charged, **then** its trail has one event for each of those moments, in order.
2. **Given** a rejected bid, **then** the trail has it with its amount and its reason (when the code of GPW-80 exists).
3. **Given** the same event twice, for example from two instances, **then** the trail has it once.
4. **Given** MongoDB stopped, **then** the API starts, bids and closes work with the same speed, `/actuator/health` answers `200`, and the log says that events were lost.
5. **Given** that events were lost, **then** the trail of that auction says `complete: false`.
6. **Given** a staff member with `ADMIN` in Keycloak, **when** they call `GET /api/admin/auctions/{id}/audit`, **then** they get the trail. Anyone else gets the same `401`, `403` or `404` as in the other staff route (GPW-146).
7. **Given** an environment without `APP_MONGODB_URI`, **then** everything works as today and the route answers `404`.

## Contract

| Interface | Change |
|---|---|
| `GET /api/admin/auctions/{id}/audit` | New, in `docs/api/openapi.yaml`, with the security scheme of GPW-146. Answers `{ auctionId, complete, events: [{ type, at, version, detail }] }` |
| `type` | `AUCTION_PUBLISHED`, `BID_ACCEPTED`, `BID_REJECTED`, `AUCTION_CLOSED`, `PAYMENT_CHANGED` |
| Collection `audit_events` | One document per event, with an index on `auctionId`, `at` and `version`, which is also the order of the answer. `version` is the one of the auction, and a rejected bid does not have it |
| `compose.yaml` | Service `mongo`, with its own volume. The API gets `APP_MONGODB_URI` |

One event of the collection:

```json
{
  "_id": "5c5bed78-…:BID_ACCEPTED:51ffc060-…",
  "auctionId": "5c5bed78-…",
  "type": "BID_ACCEPTED",
  "at": "2026-12-28T15:04:05.123Z",
  "version": 5,
  "detail": { "bidId": "51ffc060-…", "userId": "a0000000-…", "amount": "125.00" }
}
```

## Decisions

1. **Why documents.** Each type of event has other details: a bid has an amount, a close has a winner, a payment has a status. In a table that means many empty columns, or JSON inside PostgreSQL. A new type of event needs no migration here.
2. **One document per event, not one per auction.** A document per auction would grow with every bid, and MongoDB would write it again each time.
3. **The `_id` comes from the event, and the first one stays.** Writing it twice leaves one document. That is criterion 3, without a lock.
   - This matters for the close: today a payment change also calls `auctionClosed`, to send the status to the screens again. `AUCTION_CLOSED` has one `_id` per auction, so the second call adds nothing.
   - The payment event comes from `PaymentNotifications`, and its `_id` has the attempt and its status.
4. **Amounts are text.** JSON numbers can lose cents.
5. **Written after the commit, by another thread, with a queue of 1,000 events.** A slow MongoDB never makes a buyer wait. When it is stopped, the events are lost and the log says it. This is acceptable only because PostgreSQL has everything.
6. **`complete`** compares the trail with PostgreSQL: the publication, the number of accepted bids, the close and the last status of the payment. It cannot say anything about rejected bids.
7. **The driver, not the Spring Boot starter.** The starter would add MongoDB to the health check, and a stopped copy would take the API out of the load balancer. #308 does the same for Valkey.
8. **Behind the staff door of GPW-146.** The trail joins people and money, so it does not go with the public routes.

## Plan

- **`AuctionEvents` gets several listeners.** Today one class sends the STOMP event, and GPW-148 (#308) wraps it to clear the cache. With a third one, wrapping becomes hard to follow. One small class will call them in a fixed order: cache, screens, audit. `PaymentNotifications` also gets a second listener.
- `auction/application/port/out/AuditTrail.java` (add and read), with the adapter `auction/adapter/out/audit`.
- `GetAuditTrailUseCase` and its service, which also reads the auction and its payment in PostgreSQL for `complete`.
- The route in the staff chain of GPW-146.
- **Risk:** the code depends on #308 and on the staff drafts of GPW-146 (#284 and the next ones). The first pull request needs only #308. The route is the last one.

**Order:** after GPW-148. Pull requests of at most 400 lines without the tests.

## Tasks

- [ ] Call the listeners of `AuctionEvents` and `PaymentNotifications` in a fixed order
- [ ] Port and MongoDB adapter, with the queue
- [ ] MongoDB in the local stack
- [ ] Use case and staff route
- [ ] Rejected bids, when GPW-80 is in `dev`

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3 | A complete auction against PostgreSQL and MongoDB, with one close and its payment; the same event sent twice | Integration (Testcontainers) |
| 2 | A rejected bid in the trail | Integration |
| 4 | The container stopped and frozen: the time of a bid, the health check and the log | Integration, manual |
| 5 | A bid, a close and a payment with MongoDB stopped, one at a time, and then the trail | Integration |
| 6 | No token, a buyer, a staff account without `ADMIN` and one with it | Integration |
| 7 | The API without the variable | Integration |
| Invariant 3 | A test looks for e-mails and names in the documents of a complete auction | Integration |

## Out of scope

- **MongoDB in QA and PROD.** The first version is local, like Keycloak. Amazon DocumentDB spends the credits that high availability needs, and MongoDB Atlas needs a new account outside AWS. The team decides it after the beta.
- A screen for the staff.
- Copying the auctions from before this task, or the events that were lost.

## Open questions for the reviewer

1. Is `complete: false` enough for the beta, or do we need a command that rebuilds a trail from PostgreSQL? The proposal is that it is enough.
2. GPW-80 also has a page with SQL queries for the same questions. The proposal is to keep both: the queries are the proof, and the trail is the easy way to read it.
