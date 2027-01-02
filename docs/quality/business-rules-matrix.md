# Business rules and the tests that prove them

Jira: GPW-236. Reviewed on 2026-12-24 against `dev` at `827f8fa`. BR-010 and BR-014 were reviewed again on 2026-12-27, with GPW-237. The rules are the ones of the SRS, version 1.2 (GPW-27, Confluence).

**14 of the 20 rules are built, and each one has a test.** Four more are built in part, and two are not built.

## Built rules

*Change that the tests caught* is a real check: the rule was broken in a copy of the API, one change at a time, and the whole suite ran again. See [How it was checked](#how-it-was-checked).

| Rule | Where the code applies it | Main test | Change that the tests caught |
|---|---|---|---|
| BR-002 The seller cannot bid on their own item | `Auction.requireAcceptsBid` | `BiddingRulesIntegrationTest`, `BidControllerTest` | Check removed |
| BR-003 First bid from the starting price, then at least $5 more | `Auction.minimumBid`, `NewAuction.MINIMUM_RAISE` | `AuctionBiddingTest`, `BiddingRulesIntegrationTest` | Raise of $1; first bid above the starting price; constant changed |
| BR-004 Bids only while the auction is open | `Auction.isOpenAt` | `BiddingRulesIntegrationTest` | Status ignored |
| BR-005 A bid counts only if the server confirms it | `BiddingService.place`, events after the commit | `RealtimeEventsTest.aClientCannotPublishAFakePrice` | Messages of the clients accepted |
| BR-006 The clock of the server closes the auction | `Auction.isOpenAt`, `ClosingService` | `BiddingRulesIntegrationTest`, `AuctionClosingIntegrationTest` | Closing time ignored |
| BR-007 Title, description, category, price and closing time | `NewAuction` | `NewAuctionTest` | Category and closing time optional (**new test**) |
| BR-008 One winner, the highest valid bid | `BiddingPersistenceAdapter.close` | `AuctionClosingIntegrationTest` | Every bid wins |
| BR-009 No charge while the auction is open | `JdbcPaymentStore.findWinningBid` | `StripeWebhookIntegrationTest.nobodyIsChargedWhileTheAuctionIsOpen` (**new test**) | None: it is protected twice, see below |
| BR-010 The winner pays the final price, with their own card | `ChargeWinnerService`, `JdbcPaymentCards.findCardInUse` | `StripeWebhookIntegrationTest`, `ChargeWinnerServiceTest` | One dollar less; always the shared test card; the oldest card instead of the one in use |
| BR-014 Only the token of the card is stored | `V4__payment_cards.sql`, Stripe's own fields in the browser | `CardRegistrationIntegrationTest.thePaymentTablesHaveNoPlaceForTheDataOfACard` | A column for the card number |
| BR-015 Every account buys and sells | `UserService` | `UserServiceTest` | New accounts only buy |
| BR-016 Two bids at once are processed in order | Row lock in `AuctionJpaRepository` | `BiddingRulesIntegrationTest`, `BiddingPersistenceTest`, `k6-bids-at-once.js` | Lock removed |
| BR-018 No bids: no winner and no charge | `Auction.outcomeWhenClosed` | `AuctionClosingTest`, `ClosingServiceTest` | Outcome left pending |
| BR-021 The catalogue is public | `SecurityConfiguration` | `AuctionControllerTest` | Token asked for |

**Differences with the text of the SRS**

- **BR-007:** the description can be empty, and the API accepts one image address, not five photos.
- **BR-010:** a winner without a verified card still pays with the shared Stripe test card. Since GPW-66 it can only happen with a bid placed before the rule, or without the publishable key.

**BR-009 is protected twice.** The query asks for a closed auction and for its winning bid, and an open auction has no winning bid. Removing the first condition alone changes nothing, so no test can fail.

## Main flows and the level where they are tested

| Flow | API: unit and integration | Browser |
|---|---|---|
| Register and sign in | `RegistrationTest`, `UserServiceTest`, `AuthControllerTest`, `SignInLimitPerClientTest` | `real-api.spec.ts` |
| Publish an auction | `NewAuctionTest`, `AuctionControllerTest` | `real-api.spec.ts` |
| Validations of a bid | `AuctionBiddingTest`, `BidControllerTest` | `auction-flow.spec.ts`, `real-api.spec.ts` |
| Outbid notice, without reloading | `RealtimeEventsTest` | `real-api.spec.ts` |
| Automatic closing and a single winner | `AuctionClosingIntegrationTest`, `ClosingServiceTest` | `real-api.spec.ts`, `closed-status.spec.ts` |
| Register a card | `RegisterCardServiceTest`, `VerifyCardServiceTest`, `CardRegistrationIntegrationTest` | `Card.test.tsx` (Vitest), without the page of Stripe |
| Charge, declined card and signed webhook | `ChargeWinnerServiceTest`, `StripePaymentProviderTest`, `StripeWebhookIntegrationTest` | `closed-status.spec.ts`, with sample data |
| Nothing counts twice: auction, bid, charge and Stripe event | `AuctionCommandServiceTest`, `AuctionControllerTest`, `BiddingRulesIntegrationTest`, `ConfirmPaymentServiceTest` | Retry of each bid in `k6-auctions.js` |
| The seller cannot bid | `BidControllerTest`, `BiddingRulesIntegrationTest` | `real-api.spec.ts` |
| Errors | `ApiExceptionHandlerTest`, `OpenApiContractTest` | `*.load.test.tsx` (Vitest) |

## Rules built in part

| Rule | State | Where it will be done |
|---|---|---|
| BR-001 Verified card to bid | In part: a bid needs a verified card where cards can be registered (`BiddingServiceTest`, `CardBeforeBidTest`, `CardRegistrationIntegrationTest`). Without the keys of Stripe, as in PROD today, it only asks for a session and the buyer role | When PROD gets payments |
| BR-011 24 hours to solve a declined charge, then the next bidder | In part: the 24 hours work (`PaymentRecoveryTest`, `StripeWebhookIntegrationTest`). When they end, the auction closes without a sale instead of charging the next bidder. The Product Owner accepted this exception on 2026-12-28 | GPW-88 |
| BR-013 An account with an unpaid charge cannot bid | In part: the block starts with the decline (`BiddingServiceTest`, `StripeWebhookIntegrationTest`), but it ends with the 24 hours, paid or not. The Product Owner accepted this exception on 2026-12-28 | GPW-88 |
| BR-019 Closed without a sale when the next bidder fails | In part: it closes when the first winner does not pay in 24 hours, because there is no next bidder yet | GPW-88 |

## Rules not built

| Rule | Task |
|---|---|
| BR-012 Penalty of 10 % for withdrawing | GPW-87 |
| BR-017 Edit or cancel before the first bid | GPW-67, GPW-68 |

BR-020 does not exist in the SRS.

## How it was checked

Each change of the table was made alone in a copy of `apps/api`, and the whole suite ran against PostgreSQL in Testcontainers. A rule counts as proven only if a test of that rule failed.

- **15 changes, one at a time, on the 201 tests of `dev`:** 12 were caught. The two of BR-007 were not, because no test asked for the category or the closing time. The one of BR-009 is explained above.
- **After the new tests:** the two of BR-007 are caught, and so is the one of BR-005. The suite has 203 tests, all passing.
- **With GPW-237 (2026-12-27):** 4 more changes, checked with the tests of payments, and all were caught: the three of BR-010 and BR-014 in the table, and a declined card treated as an error of the platform.

**Coverage of the services** (JaCoCo). CI fails if the lines go under 70 %.

| Package | Lines | Branches |
|---|---|---|
| `auction.application` (bids, closing, publishing) | 97.0 % | 93.8 % |
| `payment.application` (2026-12-27, with GPW-237) | 98.8 % | 91.9 % |

**The whole flow in the browser.** `apps/web/e2e/real-api.spec.ts` signs in, publishes, bids, is outbid and waits for the server to close the auction, against the real API. The job `browser-flow` of `api-integration.yml` runs it on desktop and mobile sizes.

**Load.** `apps/web/load/k6-auctions.js` has 20 readers, and 5 buyers bidding on the same auction for 40 seconds. At the end, the price, the number of bids and every raise must agree. CI runs it against the local stack.

| Run | Accepted bids | p95 of a bid | p95 of a read | Unexpected answers |
|---|---|---|---|---|
| Own computer, 2026-12-24 | 237, smallest raise $5 | 17 ms | 10 ms | 0 of 2,702 |
| QA `1.2.0-qa.750`, 2026-12-29 at 12:03, by Joel ([#309](https://github.com/jeyby99/subastas-en-vivo/pull/309#issuecomment-8193438300)) | 127, and 64 refused with `BID_TOO_LOW` | 163 ms | 173 ms | 0 of 1,967 |

The first run proves the rules under load, but not the speed: the client, the API and the database were on the same computer. The run on QA went from one computer to the CloudFront address. There, 95% of the bids took less than the second of NFR-005, and there was no `429`.

**The targets of the SRS (GPW-93).** `k6-live-room.js` has 50 people in 5 auctions. `volume.sql` adds 1,000 open auctions with 10 bids in each one, and `apps/web/e2e/volume.spec.ts` opens the list with the mobile network of Lighthouse (1.6 Mbps, 150 ms). CI repeats the second row in the pull requests that change the API or the web.

| Run | p95 of a bid (1 s) | p95 of a price on the screens (1 s) | List, first visit (3 s) | List, second visit (3 s) |
|---|---|---|---|---|
| Own computer, 10 minutes ([#343](https://github.com/jeyby99/subastas-en-vivo/pull/343)) | 13 ms | 13 ms | | |
| CI, 30 seconds with the 1,000 items and 10,000 bids, two runs on 2026-12-31 | 23 and 27 ms | 23 and 27 ms | 2.4 to 2.6 s | 1.4 to 1.6 s |

- **The list has little room left.** It sends and draws every auction at once, without pages. With more than about 1,000 auctions it needs them.
- **A slow first visit is repeated once**, in a new browser, because the computer of CI is shared. The test fails if both are over 3 seconds, and its text shows the two times.
- **The list depends on the compression** of Cloudflare and CloudFront, because our Nginx does not compress. Without it, the first visit takes 5.7 s.
- **These times are not of QA:** in both rows everything runs on one computer.

**1,000 bids at once (NFR-020).** `k6-bids-at-once.js` sends 1,000 bids to one auction without waiting for the answers: ten equal bids for each of 100 prices. The final price must be the highest bid that the API confirmed, and no two confirmed bids can have the same amount. CI runs it in the pull requests that change the API or the web.

| API, own computer, 2027-01-01 | Accepted bids | Final price | Result |
|---|---|---|---|
| The real one, 14 runs | 10 to 52, all different | The highest one, $505 | Passes: every other bid is refused with `BID_TOO_LOW`, and there are no errors |
| A copy without the row lock, 2 runs | 118 and 199, for 100 prices | $505 | Fails: there are repeated amounts, and a bid lower than the one before by $290 |

With so many bids in one queue, the last answer takes between 2 and 5 seconds. NFR-005 does not ask for one second here: its load is the 50 people of NFR-007.

**The targets of the SRS, with the results of this page:**

| Target | Result | State |
|---|---|---|
| NFR-005 A bid is confirmed in 1 s (p95) | 13 ms in 10 minutes, and 27 ms in CI | Met on one computer. Not measured on QA with 50 people |
| NFR-006 The price is on the screens in 1 s (p95) | 13 ms in 10 minutes, and 27 ms in CI | The same |
| NFR-007 50 people in 5 auctions for 10 minutes | No room lost its connection | The same |
| NFR-008 1 % of server errors or less | 0 of 2,661 requests | The same |
| NFR-009 The list in 3 s on a 4G network | 2.4 to 2.7 s in the first visit, with 1,000 open auctions | Met in CI, with little room left |
| NFR-020 1,000 bids at once | The price and the history agree | Met |
| NFR-027 NFR-005 and NFR-009 with 1,000 items and 10,000 bids | 27 ms and 2.7 s | Met in CI |
| NFR-032 Coverage of 70 %, and tests of the whole flow | 97.0 % and 98.8 % of the lines | Met. The browser tests run before each deployment to QA, not after it |

**Not measured yet:** the 10 minutes with 50 people on QA. Until that run, the first four targets stay as "pending measurement" in the SRS.

**To run it on QA** (only on a date agreed with the team, because it writes real rows):

```bash
k6 run -e BASE_URL=https://d3c4b42o70et93.cloudfront.net -e QA_APPROVED=yes apps/web/load/k6-auctions.js
```

That is the CloudFront address of QA, with the same API and database. The script refuses the course domain: it is behind the Cloudflare zone of the instructor, which all the groups share and which answers `429` after about 20 requests in less than 10 seconds (GPW-147).

Run it before GPW-226 reaches QA. After that, all the requests of one computer share one limit, so most of them get `429`, and the script counts them in `rate_limited`.

## Still to do in GPW-236

- [x] Run the browser flow and the load test in CI, against the real API
- [x] k6 run on QA, on a date agreed with the team: 2026-12-29
- [ ] A row here for each rule that is built from now on, with its test
