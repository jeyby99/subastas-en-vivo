# Full flow, from sign-in to payment (BPMN 2.0)

The process that a seller and two buyers follow, with the endpoint, the WebSocket topic and the table of each step. It shows what runs on `dev` (`9003632`, 23 December 2026). Sheet 3 was checked again on 24 December (`827f8fa`), after the charge moved to its own threads (GPW-84). The step numbers follow the folders of the Postman collection [`full-flow.postman_collection.json`](../api/postman/full-flow.postman_collection.json) (GPW-220).

The target design of Sprint 1 is in [gpw-32-bid-uml.md](gpw-32-bid-uml.md). This document shows how much of it is built.

| Diagram | Editable source | Postman folders |
|---|---|---|
| Overview | [gpw-235-full-flow-0-overview.bpmn](gpw-235-full-flow-0-overview.bpmn) | 1 to 4 |
| Sheet 1, accounts, publishing and catalog | [gpw-235-full-flow-1-accounts-publish.bpmn](gpw-235-full-flow-1-accounts-publish.bpmn) | 1 and 2 |
| Sheet 2, the room and the bids | [gpw-235-full-flow-2-bidding.bpmn](gpw-235-full-flow-2-bidding.bpmn) | 3 |
| Sheet 3, closing and payment | [gpw-235-full-flow-3-closing-payment.bpmn](gpw-235-full-flow-3-closing-payment.bpmn) | 4 |

Open the `.bpmn` files with Camunda Modeler or [bpmn.io](https://demo.bpmn.io). After a change, export the SVG again with the same name.

## How to read it

- **Green** works today. **Amber** works in part. **Grey** is not built yet.
- The browser, the API and Stripe are separate pools, because they only talk through messages. A dashed line is a message: an HTTP request, its answer or a STOMP event.
- In the API pool, each request starts its own flow. The closing starts with a timer and the payment result starts with the Stripe webhook.
- Arrows inside a circle (Fix the sign-up, Bid again, Room) are links. The flow continues at the link with the same name.
- In sheet 1, the sign-up and sign-in requests repeat for each person.

## Overview

![Overview of the full flow](./gpw-235-full-flow-0-overview.svg)

## Sheet 1: accounts, publishing and catalog

![Accounts, publishing and catalog](./gpw-235-full-flow-1-accounts-publish.svg)

| Step | Call | Service | Tables | Rule and error code | Result | Postman request |
|---|---|---|---|---|---|---|
| 1.1 to 1.3 Sign up | `POST /api/auth/register` | `UserService` | | | | Register the seller; Register the first buyer, Ana; Register the second buyer, Luis |
| 1.4 Check data and email | | `UserService` | reads `users` | Required fields: 400 `VALIDATION_ERROR`. Unique email: 409 `EMAIL_TAKEN` | Refused or accepted | |
| 1.5 Save the user | | `UserService` | writes `users`, `user_roles` | Every user gets the buyer and seller roles | 201 and a session token | |
| 1.6 Send email and password | `POST /api/auth/login` | `UserService` | | | | Sign in as the seller; Sign in as Ana; Sign in as Luis |
| 1.7 Check the credentials | | `UserService` | reads `users`, `user_roles` | Wrong email or password: 401 `INVALID_CREDENTIALS`. Five failures for one email in 15 minutes: 429 `TOO_MANY_ATTEMPTS` | 200 and a session token | |
| 2.1 and 2.2 Send the auction | `POST /api/auctions` | `AuctionService` | | No token: 401 `UNAUTHORIZED` | | The seller publishes an auction |
| 2.3 Check the auction | | `AuctionService` | | Item, starting price and closing time: 400 `VALIDATION_ERROR` | Refused or accepted | |
| 2.4 Save the auction | | `AuctionService` | writes `items`, `auctions` | | 201, status `OPEN` | |
| 2.5 to 2.7 Look for an auction | `GET /api/auctions` | `AuctionService` | reads `auctions`, `items` | Public, no token needed | 200 and the list | The buyers find it in the catalog |

## Sheet 2: the room and the bids

![The room and the bids](./gpw-235-full-flow-2-bidding.svg)

| Step | Call or topic | Service | Tables | Rule and error code | Result | Postman request |
|---|---|---|---|---|---|---|
| 3.1 to 3.3 Open the room | `GET /api/auctions/{id}`, `GET /api/auctions/{id}/bids`, subscribe to `/topic/auctions/{id}/price`, `/bids` and `/status` on `/ws` | `AuctionService`, `BiddingService` | reads `auctions`, `items`, `bids` | Unknown auction: 404 `NOT_FOUND` | 200, price and history | Luis reads the price before bidding |
| 3.4 and 3.5 Send the bid | `POST /api/auctions/{id}/bids` with `Idempotency-Key` | `BiddingService` | | No key or a wrong amount: 400 `VALIDATION_ERROR`. No token: 401 `UNAUTHORIZED` | | Ana places the first bid; Luis outbids Ana |
| 3.6 Lock the auction | | `BiddingService` | locks the row of `auctions`, reads `bids` | Two bids at once wait for each other ([ADR-0002](../architecture/adr/0002-bid-concurrency.md)) | The rules see the current price | |
| 3.7 Save the bid and the new price | | `BiddingService` | writes `bids`, `auctions` | The previous leader goes to `OUTBID` | 201, bid `ACCEPTED`, version + 1 | The auction shows two bids and Luis in front |
| 3.8 Show price and outbid notice | STOMP `/topic/auctions/{id}/price` and `/bids` | `StompAuctionEvents` | | An event with an old version is ignored | New price without a reload | |

The rules run in this order (`Auction.requireAcceptsBid`):

| Decision | Business rule | Answer | Postman request |
|---|---|---|---|
| Same key used before? | A retry never creates a second bid | 200 and the first bid | Luis repeats the same bid (idempotency) |
| Still open? | No bids after the closing time of the server | 409 `AUCTION_CLOSED` | A late bid is rejected |
| Bidder is the seller? | A seller cannot bid on their own auction | 403 `SELLER_CANNOT_BID` | |
| At least the minimum? | The starting price for the first bid, then the current price plus the minimum raise (USD 5) | 409 `BID_TOO_LOW` with the minimum | |

The last two answers are tested in the other collection, `live-auctions.postman_collection.json`.

## Sheet 3: closing and payment

![Closing and payment](./gpw-235-full-flow-3-closing-payment.svg)

| Step | State | Call or topic | Service | Tables | Rule and error code | Result | Postman request |
|---|---|---|---|---|---|---|---|
| 4.1 Close the due auctions | Works | Timer, every second | `ClosingService` | reads and locks `auctions` | The server clock decides | `CLOSED`. No bids: `CLOSED_WITHOUT_SALE` | |
| 4.2 Set one winner | Works | | `ClosingService` | writes `auctions`, `bids` | The highest accepted bid wins | One bid `WON`, the others `LOST` | The bids are won and lost |
| 4.3 Show the winner | Works | STOMP `/topic/auctions/{id}/status` | `StompAuctionEvents` | | | Winner and final price on every open screen | The auction closes and Luis wins |
| 4.4 Save the payment attempt | In part | | `ChargeWinnerService` | writes `payment_attempts` | One first attempt per winning bid. The charge runs on its own threads, so the closing run never waits for Stripe. A retry every 15 s also saves the attempt of a winner who has none and whose auction closed between 30 seconds and 24 hours ago | `PENDING` | Payment result |
| 4.5 Ask Stripe for the charge | In part | Stripe PaymentIntent | `StripePaymentProvider` | writes `payment_attempts` | The same key on every retry. An attempt that did not reach Stripe is sent again every 15 s, once it is 30 seconds old | Waiting for the webhook | |
| 4.6 Check the signature | In part | `POST /api/webhooks/stripe` | `StripeSignatureVerifier` | | Not signed by Stripe: 400 `INVALID_SIGNATURE` | Nothing changes when refused | |
| 4.7 Save the event only once | In part | | `ConfirmPaymentService` | writes `provider_events` | A repeated event is answered with 200 and ignored. A payment event that cannot be read gets 500 and is not saved, so Stripe sends it again | | |
| 4.8 Save the payment result | In part | STOMP `/topic/auctions/{id}/status` | `ConfirmPaymentService` | writes `payment_attempts`, `auctions` | The amount and the currency must match | Paid: `SUCCEEDED` and `SOLD`. Declined: `FAILED`, and the outcome stays `PENDING` | |
| 4.9 Recover the declined charge | Not built | | | | 24 hours to pay, then the next bidder | | |

**Why the payment is amber.** The code runs only where the Stripe test keys are set. Without them, the auction closes and the outcome stays `PENDING`. A winner with a verified card pays with it. The others pay with the shared Stripe test card `pm_card_visa`, because bids do not ask for a card yet (US-08, GPW-66).

## Order of the Postman requests

The four folders follow the same order as the diagrams. Inside folder 3, Ana bids without opening the room first, because the collection already has the auction id. Luis follows the full path. The late bid of folder 4 goes back to a decision of sheet 2, on purpose.

| # | Request | Steps |
|---|---|---|
| 1 | Register the seller | 1.1 to 1.5 |
| 2 | Register the first buyer, Ana | 1.1 to 1.5 |
| 3 | Register the second buyer, Luis | 1.1 to 1.5 |
| 4 | Sign in as the seller | 1.6, 1.7 |
| 5 | Sign in as Ana | 1.6, 1.7 |
| 6 | Sign in as Luis | 1.6, 1.7 |
| 7 | The seller publishes an auction | 2.1 to 2.4 |
| 8 | The buyers find it in the catalog | 2.5 to 2.7 |
| 9 | Ana places the first bid | 3.4 to 3.7 |
| 10 | Luis reads the price before bidding | 3.1 to 3.3 |
| 11 | Luis outbids Ana | 3.4 to 3.7 |
| 12 | Luis repeats the same bid (idempotency) | 3.5, 3.6, "Same key used before?" |
| 13 | The auction shows two bids and Luis in front | 3.8, read with `GET` |
| 14 | The auction closes and Luis wins | 4.1 to 4.3 |
| 15 | The bids are won and lost | 4.2, read with `GET` |
| 16 | A late bid is rejected | 3.5, 3.6, "Still open?" |
| 17 | Payment result | 4.4 to 4.8 |

## Not built yet

| What | Where it belongs |
|---|---|
| Card verification before the first bid (US-08, GPW-66) | Before step 3.4 |
| Limit of 10 bids per minute for each user | Before step 3.6 |
| Emails to the winner, the seller and the outbid buyer | After steps 3.7, 4.2 and 4.8 |
| Recovery of a declined charge, withdrawal and next bidder (GPW-107) | Step 4.9 |
