# Business rules and the tests that prove them

Jira: GPW-236. Reviewed on 2026-12-24 against `dev` at `827f8fa`. The rules are the ones of the SRS, version 1.2 (GPW-27, Confluence).

**13 of the 20 rules are built, and each one has a test.** One more is built in part, one has nothing to test yet, and five are not built.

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
| BR-010 The winner pays the final price | `ChargeWinnerService` | `StripeWebhookIntegrationTest`, `ChargeWinnerServiceTest` | One dollar less |
| BR-015 Every account buys and sells | `UserService` | `UserServiceTest` | New accounts only buy |
| BR-016 Two bids at once are processed in order | Row lock in `AuctionJpaRepository` | `BiddingRulesIntegrationTest`, `BiddingPersistenceTest` | Lock removed |
| BR-018 No bids: no winner and no charge | `Auction.outcomeWhenClosed` | `AuctionClosingTest`, `ClosingServiceTest` | Outcome left pending |
| BR-021 The catalogue is public | `SecurityConfiguration` | `AuctionControllerTest` | Token asked for |

**Differences with the text of the SRS**

- **BR-007:** the description can be empty, and the API accepts one image address, not five photos.
- **BR-010:** every winner pays with the Stripe test card, not with their own card (GPW-237).

**BR-009 is protected twice.** The query asks for a closed auction and for its winning bid, and an open auction has no winning bid. Removing the first condition alone changes nothing, so no test can fail.

## Rules built in part or without a test

| Rule | State | Where it will be done |
|---|---|---|
| BR-001 Verified card to bid | In part: it asks for a session and the buyer role, not for the card | GPW-66 and GPW-237 |
| BR-014 Only the token of the card is stored | Nothing to test yet: the database has no card data | GPW-237 |

## Rules not built

| Rule | Task |
|---|---|
| BR-011 24 hours to solve a declined charge, then the next bidder | GPW-85, GPW-88 |
| BR-012 Penalty of 10 % for withdrawing | GPW-87 |
| BR-013 An account with an unpaid charge cannot bid | GPW-86 |
| BR-017 Edit or cancel before the first bid | GPW-67, GPW-68 |
| BR-019 Closed without a sale when the next bidder fails | GPW-89 |

BR-020 does not exist in the SRS.

## How it was checked

Each change of the table was made alone in a copy of `apps/api`, and the whole suite ran against PostgreSQL in Testcontainers. A rule counts as proven only if a test of that rule failed.

- **15 changes, one at a time, on the 201 tests of `dev`:** 12 were caught. The two of BR-007 were not, because no test asked for the category or the closing time. The one of BR-009 is explained above.
- **After the new tests:** the two of BR-007 are caught, and so is the one of BR-005. The suite has 203 tests, all passing.

**Coverage of the services** (JaCoCo). CI fails if the lines go under 70 %.

| Package | Lines | Branches |
|---|---|---|
| `auction.application` (bids, closing, publishing) | 97.0 % | 93.8 % |
| `payment.application` | 97.9 % | 83.3 % |

**The whole flow in the browser.** `apps/web/e2e/real-api.spec.ts` signs in, publishes, bids, is outbid and waits for the server to close the auction, against the real API. It passed on desktop and mobile sizes on 2026-12-24, on the local stack. It is not in CI yet: the web image of the pull requests uses sample data.

## Still to do in GPW-236

- [ ] Run the browser flow in CI, once the local stack uses the real API (pull request 234)
- [ ] k6 run on QA, on a date agreed with the team
- [ ] A row here for each rule that is built from now on, with its test
