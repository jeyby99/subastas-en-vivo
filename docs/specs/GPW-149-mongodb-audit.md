# GPW-149 — The story of each auction in MongoDB

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Julián Guevara |
| Reviewer | Steven Morales |
| Approved by and date | Steven Morales, 2026-12-28 ([#310](https://github.com/jeyby99/subastas-en-vivo/pull/310)), with two changes that are already here. The owner is the Product Owner of Sprint 5, so the reviewer approved this spec |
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
8. **Given** a declined payment whose 24 hours end (GPW-85), **then** the trail has `SALE_DECIDED` with `CLOSED_WITHOUT_SALE`. If that event was lost, `complete` is `false`.
9. **Given** a payment that is declined and charged again at once, **then** the trail has both attempts, each one with its own status.

## Contract

| Interface | Change |
|---|---|
| `GET /api/admin/auctions/{id}/audit` | New, in `docs/api/openapi.yaml`, with the security scheme of GPW-146. Answers `{ auctionId, complete, events: [{ type, at, version, detail }] }` |
| `type` | `AUCTION_PUBLISHED`, `BID_ACCEPTED`, `BID_REJECTED`, `AUCTION_CLOSED`, `PAYMENT_CHANGED`, and `SALE_DECIDED` with the outcome: `SOLD` or `CLOSED_WITHOUT_SALE` |
| Collection `audit_events` | One document per event, with an index on `auctionId`, `at`, `version` and `_id`, which is also the order of the answer. `version` is the one of the auction, and a rejected bid does not have it |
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
   - This matters for the close: today a payment change also calls `auctionClosed`, to send the status to the screens again. `AUCTION_CLOSED` has one `_id` per auction, so the second call adds nothing. Its time is `closesAt` and it does not have the outcome, so a late call cannot tell another story.
   - **The end of the sale is another event.** When `auctionClosed` brings an outcome that is not `PENDING`, the listener also adds `SALE_DECIDED`, with the outcome in its `_id`. It can be at the close (nobody bid), when the payment succeeds, or 24 hours after a declined payment (GPW-85).
   - The payment event comes from `PaymentNotifications`. Its `_id` has the bid, the number of the attempt and its status.
4. **Amounts are text.** JSON numbers can lose cents.
5. **Built after the commit, before the queue, and written by another thread.** The queue has room for 1,000 events. A slow MongoDB never makes a buyer wait. When it is stopped, the events are lost and the log says it. This is acceptable only because PostgreSQL has everything.
   - `paymentChanged` gives only the id of the auction, so the listener reads its payment attempts in PostgreSQL before the queue. If the other thread read them later, two quick changes would become one event, with the state of the second.
   - It adds one event for each attempt, not only for the last one: GPW-85 can decline an attempt and start the next one before the listener is called. The events that the trail already has stay as they are (decision 3).
   - If that read fails, the log says it and the payment is not affected.
6. **`complete`** compares the trail with PostgreSQL: the publication, the number of accepted bids, the close, each payment attempt that succeeded or was declined, and the outcome when it is not `PENDING`. It cannot say anything about rejected bids.
7. **The driver, not the Spring Boot starter.** The starter would add MongoDB to the health check, and a stopped copy would take the API out of the load balancer. #308 does the same for Valkey.
8. **Behind the staff door of GPW-146.** The trail joins people and money, so it does not go with the public routes.

## Plan

- **`AuctionEvents` gets several listeners.** Today one class sends the STOMP event, and GPW-148 (#308) wraps it to clear the cache. With a third one, wrapping becomes hard to follow. One small class will call them in a fixed order: cache, screens, audit. `PaymentNotifications` also gets a second listener. #297 (GPW-150) changes how the STOMP event goes out, but not the port. Read it again before writing this class.
- `auction/application/port/out/AuditTrail.java` (add and read), with the adapter `auction/adapter/out/audit`.
- `GetAuditTrailUseCase` and its service, which also reads the auction and its payment in PostgreSQL for `complete`.
- The route in the staff chain of GPW-146.
- **Risk:** the code depends on #308 and on the staff drafts of GPW-146 (#284 and the next ones). The first pull request needs only #308. The route is the last one.

**Order:** after GPW-148. Pull requests of at most 400 lines without the tests.

## Tasks

- [x] Call the listeners of `AuctionEvents` and `PaymentNotifications` in a fixed order
- [x] Port and MongoDB adapter, with the queue and the events built before it
- [x] MongoDB in the local stack
- [x] Use case and staff route
- [x] Rejected bids, with the record of GPW-80

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3 | A complete auction against PostgreSQL and MongoDB, with one close and its payment; the same event sent twice | Integration (Testcontainers) |
| 2 | A rejected bid in the trail | Integration |
| 4 | The container stopped and frozen: the time of a bid, the health check and the log | Integration, manual |
| 5 | A bid, a close and a payment with MongoDB stopped, one at a time, and then the trail | Integration |
| 6 | No token, a buyer, a staff account without `ADMIN` and one with it | Integration |
| 7 | The API without the variable | Integration |
| 8 | An auction without bids, one paid and one whose 24 hours ended: `SALE_DECIDED` once in each, and `complete` without it. The third one waits for the code of GPW-85 | Integration |
| 9 | Two payment changes with the queue stopped, and then the trail; one attempt declined and the next one created in the same call | Integration |
| Invariant 3 | A test looks for e-mails and names in the documents of a complete auction | Integration |

## Out of scope

- **MongoDB in QA and PROD.** The first version is local, like Keycloak. Amazon DocumentDB spends the credits that high availability needs, and MongoDB Atlas needs a new account outside AWS. The team decides it after the beta.
- A screen for the staff.
- Copying the auctions from before this task, or the events that were lost.
- A command that rebuilds a trail from PostgreSQL. It can come later.

## Decisions of the reviewer

Steven Morales, 2026-12-28, in the review of [#310](https://github.com/jeyby99/subastas-en-vivo/pull/310):

1. **`complete: false` is enough for the beta.** PostgreSQL has everything.
2. **The SQL queries of GPW-80 and this trail both stay.** The queries are the proof, and the trail is the easy way to read it.
3. **The listeners are called in a fixed order from one class:** cache, screens, audit.
