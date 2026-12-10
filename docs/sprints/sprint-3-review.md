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

## Story acceptance

Legend: **Met**; **Partial** (only some criteria); **Not met**; *Shown at the review* (to confirm in QA).

| Story | Proposed result | Criteria met | Criteria not met or to confirm |
|---|---|---|---|
| GPW-81 US-23 Automatic closing (GPW-130) | **Met**, if the demo confirms AC1 | AC2: the server clock decides; a bid after `closesAt` answers `409 AUCTION_CLOSED` and is not stored (`aBidAfterTheCloseIsRejectedAndNotSaved`, Postman *Bid after the closing time*). AC3: the scheduler runs every second (`app.closing.interval`, `ClosingScheduler`), so after a restart every expired auction closes on its first run, well inside 60 s. AC4: `closes_at` is stored in PostgreSQL. | AC1 *Shown at the review*: an auction closes with no client connected (Postman folder *4. Closed auction* waits 61 s and finds it `CLOSED`). |
| GPW-82 US-24 Single winner (GPW-131) | **Met** | AC1: the leading bid becomes `WON` and every other bid `LOST` (`theLeadingBidWinsEveryOtherBidLosesAndThePaymentIsStillPending`). AC2: with no bids the auction closes as `CLOSED_WITHOUT_SALE` and nobody is charged (`anAuctionWithoutBidsClosesWithoutASale`, `anAuctionWithoutBidsChargesNobody`). AC3: `winner_bid_id` and the final price are stored and the payment attempt starts at closing (GPW-133). | None. |
| GPW-83 US-25 Closed status and final price (GPW-134) | **Met**, if the demo confirms AC1 | AC2: the room and the list show *Cerrada*, the final price and the winner's display name when opened later (`theListShowsTheWinnerAndTheFinalPriceOfClosedAuctions`). AC3: no e-mail or push notification is sent on closing. | AC1 *Shown at the review*: two open rooms change to the closed state without reloading (Playwright `closed-status.spec.ts` passes in CI). |
| GPW-84 US-26 Automatic charge (GPW-133) | **Partial (4 of 5)** | AC1: nothing is charged while the auction is open; the attempt is created only when it closes. AC2: a PaymentIntent in Stripe test mode for the stored final price (`closingChargesOnlyTheWinnerForTheStoredFinalPrice`); the API refuses to start with a key that is not `sk_test_…`. AC3: a signed `payment_intent.succeeded` marks the payment `SUCCEEDED` and the auction `SOLD`, once even if delivered twice. AC5: only the provider's test token (`pm_card_visa`) is used; no card number reaches the platform. | AC4: a failed charge is stored as `FAILED` and the auction stays `PENDING`, but the declined-charge process (recovery window, next eligible bidder) is not built; it was moved out of Sprint 3 in the spec. To confirm at the review: that QA has `STRIPE_SECRET_KEY` and `STRIPE_WEBHOOK_SECRET` set; without them auctions close but no charge is attempted. |
| GPW-59 US-01 Delivery pipeline | **Met (4 of 4)** once AC2 is switched on; AC3 changed and AC4 moved by the Product Owner on 2026-12-10 | AC1: every pull request runs the Maven build and tests, the Postman/Newman integration run and SonarCloud, and reports on the PR. AC3 (changed to the team's branch model `dev` → `test` → `main`): a merge to `test` builds the image and deploys QA with Docker Compose (`infra/compose.qa.yml`), as with `v1.0.0-qa.258`. AC5: PROD deploys only from `main`, through the `production` environment, after the instructor approves the pull request; there are no manual deployments. | AC2: `dev` has no required approval yet (`test` and `main` need one); Joel, as repository admin, was asked to turn it on. AC4 (a failed security scan stops PROD) moved to GPW-168 for Sprint 4: today `publish-image` does not depend on SonarCloud. |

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
