# Sprint 3 review: story acceptance

Sprint *Sprint 3 - Closing, awarding and delivery*, 2026-12-05 to 2026-12-10. Prepared by the Product Owner for GPW-129.

Sources, checked on 2026-12-10:
- the code on the `test` branch at `2e367ee`, deployed to QA as release `v1.0.0-qa.258` on 2026-12-09 (job *Deploy QA*, green);
- the CI/CD run of that commit: Maven tests, Postman/Newman integration run, Playwright, k6 and SonarCloud, all green;
- the approved specs in `docs/specs/` (GPW-130/131, GPW-133, GPW-134);
- Jira GPW statuses.

**Status of this document: proposal.** The result of each story is confirmed at the review with the instructor, after the demo in QA. The QA server (AWS Academy lab) was off when this was written, so the criteria marked *Shown at the review* still have to be seen in QA. A story moves to *Listo* in Jira only once it is accepted.

## Summary

Sprint goal: an auction closes by itself at its closing time, the single winner and the final price are recorded and shown on every screen, and the winner is charged in Stripe test mode.

The four stories are built and tested in CI, and their code is in QA. Three can be accepted once the demo confirms them in QA. US-26 (charge) is partial by design: the declined-charge process (recovery window, next bidder) was left out of Sprint 3.

Eight Sprint 2 stories owned by Jhon Avila were carried over to Sprint 3 with all their subtasks done (US-02, US-03, US-04, US-07, US-14, US-15, US-16, US-17). They are reviewed in their own table below: two can be accepted, the other six are partial because some of their criteria were never built or measured.

## Story acceptance

Legend: **Met**; **Partial** (only some criteria); **Not met**; *Shown at the review* (to confirm in QA).

| Story | Proposed result | Criteria met | Criteria not met or to confirm |
|---|---|---|---|
| GPW-81 US-23 Automatic closing (GPW-130) | **Met**, if the demo confirms AC1 | AC2: the server clock decides; a bid after `closesAt` answers `409 AUCTION_CLOSED` and is not stored (`aBidAfterTheCloseIsRejectedAndNotSaved`, Postman *Bid after the closing time*). AC3: the scheduler runs every second (`app.closing.interval`, `ClosingScheduler`), so after a restart every expired auction closes on its first run, well inside 60 s. AC4: `closes_at` is stored in PostgreSQL. | AC1 *Shown at the review*: an auction closes with no client connected (Postman folder *4. Closed auction* waits 61 s and finds it `CLOSED`). |
| GPW-82 US-24 Single winner (GPW-131) | **Met** | AC1: the leading bid becomes `WON` and every other bid `LOST` (`theLeadingBidWinsEveryOtherBidLosesAndThePaymentIsStillPending`). AC2: with no bids the auction closes as `CLOSED_WITHOUT_SALE` and nobody is charged (`anAuctionWithoutBidsClosesWithoutASale`, `anAuctionWithoutBidsChargesNobody`). AC3: `winner_bid_id` and the final price are stored and the payment attempt starts at closing (GPW-133). | None. |
| GPW-83 US-25 Closed status and final price (GPW-134) | **Met**, if the demo confirms AC1 | AC2: the room and the list show *Cerrada*, the final price and the winner's display name when opened later (`theListShowsTheWinnerAndTheFinalPriceOfClosedAuctions`). AC3: no e-mail or push notification is sent on closing. | AC1 *Shown at the review*: two open rooms change to the closed state without reloading (Playwright `closed-status.spec.ts` passes in CI). |
| GPW-84 US-26 Automatic charge (GPW-133) | **Partial (4 of 5)** | AC1: nothing is charged while the auction is open; the attempt is created only when it closes. AC2: a PaymentIntent in Stripe test mode for the stored final price (`closingChargesOnlyTheWinnerForTheStoredFinalPrice`); the API refuses to start with a key that is not `sk_test_…`. AC3: a signed `payment_intent.succeeded` marks the payment `SUCCEEDED` and the auction `SOLD`, once even if delivered twice. AC5: only the provider's test token (`pm_card_visa`) is used; no card number reaches the platform. | AC4: a failed charge is stored as `FAILED` and the auction stays `PENDING`, but the declined-charge process (recovery window, next eligible bidder) is not built; it was moved out of Sprint 3 in the spec. To confirm at the review: that QA has `STRIPE_SECRET_KEY` and `STRIPE_WEBHOOK_SECRET` set; without them auctions close but no charge is attempted. |
| GPW-59 US-01 Delivery pipeline | **Met (4 of 4)** once AC2 is switched on; AC3 changed and AC4 moved by the Product Owner on 2026-12-10 | AC1: every pull request runs the Maven build and tests, the Postman/Newman integration run and SonarCloud, and reports on the PR. AC3 (changed to the team's branch model `dev` → `test` → `main`): a merge to `test` builds the image and deploys QA with Docker Compose (`infra/compose.qa.yml`), as with `v1.0.0-qa.258`. AC5: PROD deploys only from `main`, through the `production` environment, after the instructor approves the pull request; there are no manual deployments. | AC2: `dev` has no required approval yet (`test` and `main` need one); Joel, as repository admin, was asked to turn it on. AC4 (a failed security scan stops PROD) moved to GPW-168 for Sprint 4: today `publish-image` does not depend on SonarCloud. |

## Sprint 2 stories carried over to Sprint 3

These stories come from Sprint 2. Their subtasks (GPW-95 to GPW-99, GPW-105) are done and the code runs in QA. Each criterion was checked against the code and tests on `dev` at `ab47c45`. The evidence offered for the demo is the Postman collection (57 of 57 tests) and a bid seen in two browser windows on the CloudFront web app.

Note on the Postman evidence: the 57-of-57 run attached to GPW-164 was made against the local stack on 2026-12-10, because QA was off at the time; the same collection also passes in CI (Newman). A run against QA, if the lab is on, is better evidence for the review.

| Story | Proposed result | Criteria met | Criteria not met or to confirm |
|---|---|---|---|
| GPW-60 US-02 Create an account | **Met** | AC1: registration creates the account and returns a session (`registersAndUsesTheTokenToReadTheCurrentUser`). AC2: an e-mail already in use is rejected, whatever its case (`rejectsAnEmailThatIsAlreadyRegistered`, `rejectsAnEmailThatIsAlreadyTakenWhateverItsCase`). AC3: the error names the invalid field (`namesTheInvalidFieldOfARegistration`). AC4: every new account gets BUYER and SELLER, and only a BCrypt hash is stored (`registersABuyerAndSellerWithAHashedPasswordAndSignsThemIn`, `storesABcryptHashAndNeverThePassword`). | None. |
| GPW-61 US-03 Sign in and stay signed in | **Partial (2 of 4)** | AC1: correct credentials return a JWT and the user (`signsInWithTheRightPasswordOnly`), but no refresh token. AC2: a wrong password and an unknown e-mail get the same error (`answersTheSameErrorForAWrongPasswordAndForAnUnknownEmail`). | AC3 and AC4: there is no refresh token, so an expired session cannot be renewed without the password. The access token lasts 2 hours (`JwtTokenIssuer.LIFETIME`), not the proposed 15 minutes. The Product Owner decides whether to accept the 2-hour session for the MVP or move refresh tokens to Sprint 4. |
| GPW-62 US-04 Validate the token on every request | **Met**, if the demo confirms AC2 | AC1 and AC3: publishing without a token answers `401` and creates nothing (`publishingWithoutATokenAnswersUnauthorized`); bidding needs a token (`needsATokenAndTheBuyerRole`). AC4: one account can bid and publish (BUYER and SELLER on every new account). Error responses go through `ApiExceptionHandler` and carry no stack trace. | AC2 *Shown at the review*: a request with an expired or altered token answers `401`. Note: an `ADMIN` role exists in the code but is never given automatically; the story says the MVP has no administrator role. |
| GPW-65 US-07 Publish an item for auction | **Partial (2 of 3)** | AC1: a signed-in seller publishes and the auction is open at once (`publishesAnAuctionForTheSellerInTheToken`). AC3: missing fields, a price below 1.00 and a closing time less than a minute away are rejected with the field name (`NewAuction`, `rejectsAnAuctionThatClosesInLessThanAMinute`). | AC2: an auction takes one optional image URL (`imageUrl`), not up to 5 uploaded images, and there is no sixth-image check. |
| GPW-72 US-14 Place a bid | **Met**, if the demo confirms AC1 | AC2 and AC3: a first bid equal to the starting price is accepted, and a bid below the current price plus 5 is rejected with the minimum (`theFirstBidMayEqualTheStartingPrice`, `laterBidsMustBeatTheCurrentPriceByTheMinimumRaise`, `aLowBidTellsTheMinimum`). AC4: the bid and the new price are saved in one transaction under a row lock (GPW-97, GPW-105). | AC1 *Shown at the review*: the bid shows as pending until the server confirms it. The 1-second and 2-click targets are marked "pending measurement" in the story and were not measured. |
| GPW-73 US-15 Reject ineligible bids | **Partial (3 of 4)** | AC1: a bid after the closing time or on a closed auction is rejected and not saved (`aBidAfterTheClosingTimeIsRejectedAndNotSaved`, `aBidOnAClosedAuctionIsRejectedEvenBeforeItsClosingTime`). AC2: the seller cannot bid on their own auction (`theSellerCannotBidOnTheirOwnAuction`). AC4: only a bid saved by the server counts toward the price and the winner. | AC3: there is no card verification (US-08 is not built), so a user without a verified card can bid. |
| GPW-74 US-16 Simultaneous bids in order | **Partial (3 of 4)** | AC1 to AC3: 20 parallel bids on four price levels accept at most one per level, and a bid that waited for the lock is checked again against the new price (`tenParallelBidsOfTheSameAmountAcceptExactlyOne`, `twentyParallelBidsOnFourPriceLevelsAcceptAtMostOnePerLevel`, GPW-105). | AC4: the test runs 20 concurrent bids, not 1,000. |
| GPW-75 US-17 New price on every screen | **Partial (1 of 4)**, if the demo confirms AC1 | AC1: two open tabs receive the new price over STOMP after the commit (`twoOpenTabsReceiveTheNewPriceAndTheBidAfterCommit`); a client cannot publish a fake price (`aClientCannotPublishAFakePrice`). | AC1 *Shown at the review*: the bid in two CloudFront windows; the mobile and desktop apps are not covered by a test. AC2 and AC3: the 1-second and 50-user targets were not measured (the k6 test only loads the web pages). AC4: the API keeps no Redis cache; the current price is always read from PostgreSQL, so the Redis failure case does not apply. The Product Owner decides whether to drop this criterion. |

## What else Sprint 3 delivered

| Jira | Work |
|---|---|
| GPW-132, GPW-167 | Swagger UI with JWT authorization (QA), and in PROD behind its own login |
| GPW-135 | Client state with Zustand and server state with TanStack Query, refreshed by STOMP events |
| GPW-136 | Postman collection and Newman run in CI (57 tests) |
| GPW-138 | QA web app on S3 + CloudFront over HTTPS |
| GPW-141 | Design principles and architecture documentation |
| GPW-142 | Sentry error monitoring for the web app and the API |
| GPW-143 | Persistent dark mode and WCAG 2.2 AA check |
| GPW-120 | Sprint 2 security controls with their tests (OWASP A01, A04, A05, A07, A09) |

## Moved to Sprint 4 (proposal for the Product Owner)

- The declined-charge process of US-26 AC4 and the stories that depend on it (US-27 to US-31): recovery window, next eligible bidder, withdrawal with penalty.
- GPW-127: alert on spikes of failed sign-ins (structured logs, CloudWatch, alarm).
- GPW-168 (US-01b, split from US-01 AC4): the SonarCloud quality gate stops the PROD deployment.

## Decisions at the review

To be filled in at the review: the final result of each story, who confirmed it in QA, and any change to the proposals above.

## Final result after the QA release checklist

Checked by Steven (Product Owner of Sprint 3) on 2026-12-17 in QA, version `v1.1.0-qa.371` (`test` @ `1d3dfd3`), during the release checklist of GPW-175. The full evidence is in [docs/release/2026-12-17-qa.md](../release/2026-12-17-qa.md). Acceptances that need the instructor's approval of the pull request `test` → `main` stay pending until that approval exists.

| Story | Final result | Evidence in QA |
|---|---|---|
| GPW-59 US-01 Delivery pipeline | **Met (4 of 4)**; AC5 pending the instructor's approval of `test` → `main` | AC2 is on: `dev` requires one approval, and pull requests without it are blocked. The CI/CD run of `1d3dfd3` is green and deployed QA. |
| GPW-60 US-02 Create an account | **Met** | Two new accounts were created from the QA web app and got BUYER and SELLER. |
| GPW-62 US-04 Validate the token on every request | **Met** | AC2: a token with `exp` in the past answers `401 UNAUTHORIZED`. |
| GPW-72 US-14 Place a bid | **Met** | AC1: the form shows "Enviando tu puja…" until the server confirms the bid, about 170 ms later. The 1-second and 2-click targets stay unmeasured. |
| GPW-81 US-23 Automatic closing | **Met** | AC1: auctions created from Postman, with no web client, were closed by the server at their closing time. |
| GPW-82 US-24 Single winner | **Met** | Auction "QA 371 checklist camera" closed with one winner and its final price. |
| GPW-83 US-25 Closed status and final price | **Met** | AC1: an open room changed to closed and then sold without reloading. The case with two rooms is covered by Playwright in CI. |
| GPW-84 US-26 Automatic charge | **Partial (4 of 5)** | QA has the Stripe test keys: the winner was charged and the auction ended `SOLD` with payment `SUCCEEDED`. AC4 (declined-charge process) stays out, as agreed. |
