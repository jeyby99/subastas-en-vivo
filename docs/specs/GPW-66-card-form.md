# GPW-66 — Card form: register and verify the buyer's card in the web app

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila |
| Reviewer | Julián Guevara |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-28 |
| Jira | GPW-66 (US-08) |
| Second part | Approved by Julián Guevara (Product Owner), 2027-01-02: see [The check before a bid](#second-part-the-check-before-a-bid-br-001) |
| Requirements | FR-029, FR-030, BR-001, BR-014, NFR-013 |

## Context

The API registers a buyer's card with Stripe since GPW-237, and the winner pays with it. The web app has no form, so nobody can register one. This task adds the screen. The contract and what the form needs are in [GPW-237](GPW-237-stripe-card.md).

The story is delivered in two parts. The first one is in the sections below. The second one has its own section at the end:

1. **The form.** It can be released at any time: nobody is forced to use it.
2. **The check before a bid (BR-001).** The API rejects the bid of a user without a verified card, and the shared test card disappears. It stops every current user, the Postman flow and the k6 tests until they have a card, so it needs its own pull request, after the form works in QA with real test keys.

## Domain model (DDD)

- **Bounded context:** Payments (the card) and Accounts (`cardVerified`).
- **Invariants this task must protect:**
  1. The number, the expiry date and the security code are typed in Stripe's frame. Our code cannot read them.
  2. The screen says "verified" only when `GET /api/auth/me` says so, never from the answer of Stripe to the browser.
  3. `clientSecret` stays in memory: not in the address, `localStorage`, logs or error reports.
- **Domain events published or consumed:** none.

## Acceptance criteria

1. **Given** a signed-in user, **when** they open `/cuenta/tarjeta`, **then** the card fields are Stripe's, loaded from `js.stripe.com` only on that screen.
2. **Given** a valid test card, **when** Stripe accepts it, **then** the screen says that it is waiting, and says "verified" when the API does. The account shows it without a reload.
3. **Given** a declined card, **then** the reason is shown and announced next to the button, and another card can be sent with the same registration.
4. **Given** that the confirmation does not arrive in 20 seconds, **then** the screen says so and offers to check again. It does not say that it failed, and it does not ask for the card again.
5. **Given** a user who already has a verified card, **when** they register another one, **then** the screen says that the new one replaces it when Stripe confirms it, because `cardVerified` was already `true` and cannot tell them apart.
6. **Given** `503 PAYMENTS_UNAVAILABLE`, or that Stripe.js does not load, **then** the screen explains it and offers to try again.
7. **Given** a double click on the button, **then** the card is sent once.
8. **Given** the consent that Stripe asks for, **then** a sentence next to the button says that the card is saved and charged if the user wins. Another one says that only test cards work.
9. **Given** phones, tablets and computers, in light and dark mode, **then** the screen passes the accessibility check, and Stripe's fields follow the theme.
10. **Given** the Content Security Policy, **then** its three copies allow only the addresses of Stripe listed in GPW-237, and a test compares them.

## Contract

| Interface | Change |
|---|---|
| Screen `/cuenta/tarjeta` | New. Opened from "Mi cuenta" |
| `AuctionApi.startCardRegistration(token)` | New. Calls `POST /api/payments/card-registrations` |
| `ErrorCode` in `types.ts` | Adds `PAYMENTS_UNAVAILABLE` |
| Content Security Policy | `script-src`, `frame-src` and `connect-src`, as in GPW-237, in `nginx.conf`, `csp.ts` and `security-headers.json` |
| Dependency | `@stripe/stripe-js`, the official loader. Stripe.js itself is not in our bundle, because Stripe does not allow it |

## Plan

1. `lib/stripe.ts` is the only file that knows Stripe.js. The screen can be tested with a fake one.
2. `pages/Card.tsx` starts the registration, shows the fields, confirms, and asks for the user every 2 seconds, 10 times.
3. `useSession` gains `refresh()`, which reads the user again and updates its copy in TanStack Query. A failure does not end the session.
4. The prototype (mock mode) has no Stripe: the screen says so.

**Risks**

- **CloudFront replaces the policy of Nginx.** QA needs the new policy in AWS, or the browser blocks Stripe.js there. The screen then shows criterion 6.
- **Android and Windows.** They load the app from `https://localhost` and `app://web`. Stripe.js has to be tried on both. If it does not work on one of them, the card can be registered in the browser with the same account.
- **Keys.** Without `STRIPE_PUBLISHABLE_KEY` and the event `setup_intent.succeeded`, the API answers `503` or the card is never verified. See GPW-237.

## Tasks

- [x] Spec
- [x] Screen, API call and `refresh()`
- [x] Content Security Policy in its three copies
- [x] Tests
- [ ] A test card registered in QA, with the browser, Android and Windows
- [x] Second part, code and tests: the check before a bid (BR-001)
- [ ] Second part approved, released after 1.2.0 and checked in QA

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Test cards of Stripe with the real API and test keys | Manual |
| 2–7 | The screen with a fake Stripe: accepted, declined, not confirmed by the bank (3D Secure), late, replaced, unavailable, double click | Unit |
| 8, 9 | Axe in both themes for the screen without payments (`real-api.spec.ts`) and in the prototype (`a11y.spec.ts`). The form itself, with its note, consent and button, needs test keys: axe by hand, and captures at 390 and 1280 px | E2E, manual |
| 10 | `csp.test.ts` compares the three copies | Unit |

## Out of scope

- Several cards per user, deleting a card, or showing its brand and last digits: the API does not keep them.
- The notice of a declined charge and the 24 hours to change the card (GPW-206).

## Second part: the check before a bid (BR-001)

It closes the criterion 4 of the story: *given I have no verified card, when I try to bid, then I am told to register a card.*

**Acceptance criteria**

1. **Given** a user without a verified card, **when** they bid, **then** the API answers `409 CARD_REQUIRED`, the price does not change, and the attempt is in `rejected_bids` (GPW-80).
2. **Given** that answer, **then** the room shows the reason and **Registrar tarjeta** in the place of the form. After Stripe verifies the card, the person can go back to the same auction and bid.
3. **Given** a bid that the auction refuses anyway (closed, own auction, too low), **then** that reason comes first. Nobody registers a card for nothing.
4. **Given** a bid accepted before this rule and sent again with its key, **then** the answer is the same bid.
5. **Given** an environment without the two keys of Stripe, **then** bids work as today. Nobody can register a card there, so the rule would stop every bid.

**Decisions of the Product Owner** (Julián Guevara, 2027-01-02: the three proposals are accepted)

| Decision | Answer | Why |
|---|---|---|
| Where the rule is on | Where a card can be registered: QA today. PROD only when it gets its keys | There is no new switch that someone can forget |
| The shared test card `pm_card_visa` | Stays for the winners who bid before the rule | An auction can be open on the day of the release. Without that card, its winner could not pay. A later pull request removes it |
| When it is released | After 1.2.0 | It changes the demo: each person of the audience has to register a test card before the first bid |

**What changes for the team**

- **Postman on QA:** each run creates a new buyer, who has no card. The requests that need an accepted bid fail there with `CARD_REQUIRED`; the [README of Postman](../api/postman/README.md) says which ones. On a computer and in CI there are no keys, so nothing changes.
- **Database:** `V8` only adds the reason `CARD_REQUIRED` to the check of `rejected_bids`. The previous version of the API works on it.
- **Old Android and Windows apps** do not know the code. They show a general error, and the card can be registered in "Mi cuenta".

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | `BiddingServiceTest`, `CardRegistrationIntegrationTest.aBidNeedsAVerifiedCard` with PostgreSQL | Unit, integration |
| 2 | `AuctionRoom.pending.test.tsx`, `Card.test.tsx` | Unit |
| 3, 4 | `BiddingServiceTest` | Unit |
| 5 | `CardBeforeBidTest`, and the k6 and Postman runs of CI, which have no keys | Unit, CI |
