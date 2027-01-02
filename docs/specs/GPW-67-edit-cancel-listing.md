# GPW-67, GPW-68 — Edit or cancel a listing before the first bid

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Jhon Avila |
| Reviewer | Steven Morales (API) |
| Approved by (Product Owner) and date | Pending: Julián Guevara |
| Jira | GPW-67 (US-09), GPW-68 (US-10) |
| Requirements | FR-042, FR-043, BR-017, PO-03, UC-04 (A3, A4, A5) |

## Context

A seller who publishes a wrong price or a bad photo cannot correct it or withdraw it today: the auction stays until it closes. BR-017 allows both, but only before the first accepted bid, because after it a buyer has already accepted those conditions. The two stories share the rule, the lock and the page, so they share this spec. It is for after 1.2.0.

## Domain model (DDD)

- **Bounded context:** Bidding, and Catalog for the data of the item.
- **Aggregate and entities touched:** `Auction` and its item.
- **Invariants this task must protect:** number 5 of the [README](README.md): a listing can be edited or cancelled only before the first accepted bid. Also, only its seller can do it, and only while it is open on the server clock.
- **Domain events published:** `ListingEdited` and `AuctionCancelled`, after commit.
- **New terms:** *Cancelled*: an auction that its seller withdrew before any bid. It has no winner and no charge, and it is never opened again. It is a **status**, as FR-043 says, and not an outcome: `CLOSED_WITHOUT_SALE` is for an auction that ran until its closing time.

## Acceptance criteria

**Edit (GPW-67)**

1. **Given** my open auction without accepted bids, **when** I save valid changes, **then** the catalog and the detail show them, and the current price is the new starting price.
2. **Given** my auction with one or more accepted bids, **when** I try to edit it, **then** nothing changes and the message says that it already has bids.
3. **Given** an auction of another seller, **when** I try to edit it, **then** it is rejected and nothing changes.
4. **Given** invalid data, **when** I save, **then** I get the same errors as when I publish, next to the same fields. A closing time that I did not change is not checked again, so a title can be corrected in the last minute.

**Cancel (GPW-68)**

5. **Given** my open auction without accepted bids, **when** I confirm the cancellation, **then** its status is `CANCELLED` and it is no longer in the catalog or in the searches. I still see it in "Mis subastas" (criterion 11).
6. **Given** my auction with one or more accepted bids, **when** I try to cancel it, **then** nothing changes and the message says that it already has bids.
7. **Given** an auction of another seller, **when** I try to cancel it, **then** it is rejected and nothing changes.
8. **Given** a cancelled auction, **when** I send the cancellation again, **then** I get the same auction and nothing is done twice.

**Both**

9. **Given** a bid and a change that arrive at the same time, **when** both are processed, **then** the first one that takes the lock wins. If the bid is first, the change gets criterion 2 or 6. If the cancellation is first, the bid is rejected. There is never a cancelled auction with an accepted bid.
10. **Given** a buyer with the room open, **when** the seller edits or cancels, **then** the room shows the new data, or that the auction was cancelled, without a reload. A cancelled auction accepts no bids.
11. **Given** my auction without bids, **when** I open "Mis subastas" in "Mi cuenta", **then** I see "Editar" and "Cancelar subasta". With bids I do not see them. A cancelled auction stays in my list with the label "Cancelada" and without buttons, and nobody else sees it there. The cancellation asks for a confirmation that says it cannot be undone.

## Contract

| Interface | Change |
|---|---|
| `PUT /api/auctions/{id}` | New, role `SELLER`. Same body as `POST /api/auctions`, with all its fields: a photo that is not sent is removed. `200` with the auction |
| `POST /api/auctions/{id}/cancellation` | New, role `SELLER`, no body. `200` with the auction. It is not a `DELETE` because the auction stays in the database |
| Errors, in this order | `400 VALIDATION_ERROR` (edit only), `404 NOT_FOUND`, `403 FORBIDDEN` (not the seller), `409 AUCTION_CLOSED`, `409 AUCTION_HAS_BIDS` (new). The closing time needs the saved auction, so it is checked last |
| `AuctionStatus` | New value `CANCELLED` in OpenAPI and in the GraphQL query of one auction |
| `GET /api/auctions` and the GraphQL catalog | They never have the cancelled ones, and `CANCELLED` is not a valid filter for them |
| `GET /api/users/me/auctions` | New, role `SELLER`. My auctions in every status, also the cancelled ones, the newest first. Today "Mis subastas" filters the public catalog, which will not have them |
| `GET /api/auctions/{id}` | A cancelled auction still answers `200`, so a saved link explains what happened |
| `/topic/auctions/{id}/status` | A cancellation sends the `StatusEvent` of today. An edit sends a new type, `updated`, with `auctionId` and `version`, and the client reads the auction again |
| Request limits | The two operations count in the 10 writes a minute per host |
| Audit trail | New events `LISTING_EDITED` and `AUCTION_CANCELLED` |

## Plan

- **Migration, with the next free number** (V8 is taken by GPW-66): allow `CANCELLED` in the `CHECK` of `auctions.status`. No new column and no data change.
- **Domain:** `Auction.requireChangeableBy(sellerId, now)` holds the rule in one place, for the two operations. `NewAuction` already has the validation of the data.
- **Reading my auctions:** one query by seller, which takes the seller from the token and never from the address. It is not in the cache, because it belongs to one person.
- **Application:** two new use cases in `AuctionCommandService`. Each one takes the row lock that bids and the closing already use (ADR-0002), and publishes its event after commit.
- **Adapters that listen to the events:** clear the cached detail and lists (GPW-148), send the live message, write the audit trail, and update or remove the auction in the search by meaning (GPW-153).
- **Security:** the two routes in `SecurityConfiguration` and in the request limits. CORS allows only `GET`, `POST` and `OPTIONS` today, and the Android app needs `PUT`.
- **Web:** the form of "Vender" is used again with the data of the auction. The screens are drawn in Figma first. If the micro-frontend of GPW-145 is merged before, they go in `apps/seller`.

| Risk | How it is reduced |
|---|---|
| The apps of 1.2.0 do not know `CANCELLED` and would show a room as open | The catalog does not list it, and the API rejects any bid. The installed apps need the next version to show the right text |
| Going back to an older API after a cancellation: it cannot read `CANCELLED` | Write in the release notes that this release is corrected forward, or that the cancelled rows are checked before going back |
| CloudFront or Cloudflare could block `PUT` | Check both before the release to QA |
| A publication that is repeated with its `Idempotency-Key` after an edit | It gives back the auction as it is now; the fingerprint stays as it was published |

## Tasks

Each one is a pull request of about 400 lines or less.

- [ ] API: migration, rule in the domain, the two use cases, and their tests
- [ ] API: routes, security, CORS, limits, events, cache, audit and search; OpenAPI, GraphQL and Postman
- [ ] Figma: edit, confirm the cancellation, cancelled room; phone and computer, both modes
- [ ] API: the auctions of the seller
- [ ] Web: edit and cancel in "Mis subastas", the cancelled room, and the simulated API

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 4 | Edit each field, and each invalid value of publishing; an unchanged closing time in the last minute | Unit, integration |
| 2, 3, 6, 7 | With a bid, and with another seller: the error, and the row without changes | Unit, integration |
| 5 | The cancelled auction is not in the list, GraphQL or the search, with the cache on | Integration |
| 8 | Two cancellations: one event and one line in the audit trail | Integration |
| 9 | A bid and a cancellation at the same time, many times, against PostgreSQL | Integration |
| 10 | The room receives each message, and reads again after an edit | Unit, manual with two browsers |
| 11 | My list has my cancelled auction and none of another seller; without a token, `401` | Integration |
| 11 | The buttons with and without bids, the label "Cancelada", the confirmation, the keyboard, and 390 and 1280 px | Unit, manual |
| All | The closing job and the payments ignore a cancelled auction | Integration |

## Out of scope

- Changing or cancelling after the first bid, also for an administrator: the dashboard of GPW-161 only reads.
- Opening a cancelled auction again. The seller publishes a new one.
- More than one photo. PO-03 allows five, and the app has one today.
- A history of the earlier values of a listing. The audit trail says that it was edited, and when.

## Decisions of the Product Owner

Julián Guevara, 2027-01-02, in [#426](https://github.com/jeyby99/subastas-en-vivo/pull/426):

1. **All the fields can be edited** while there are no accepted bids.
2. **The seller still sees the cancelled auction** in "Mis subastas", with the label "Cancelada" and without buttons. It leaves the catalog and the searches.
3. **No reason is asked** to cancel.
4. The code starts after 1.2.0.
