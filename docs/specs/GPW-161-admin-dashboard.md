# GPW-161 — Dashboard for the administrator

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Jhon Avila (UX/UI + Frontend) |
| Reviewer | Steven Morales and Joel Paredes |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-30 |
| Jira | GPW-161 (US-52), epic GPW-144 |
| Requirements | Requirement 3 (roles); Implementation Task (dashboard, search, filters, pagination) |
| Depends on | [GPW-146](GPW-146-keycloak-staff.md): the staff sign-in with Keycloak |

## Context

Staff can already read every auction with `GET /api/admin/auctions`, but only from Postman. This task gives them a page with figures, charts and lists, with search, filters and pages.

The staff sign-in runs only on our computers: Keycloak does not fit in the server of QA, and there the staff routes answer `404`. So this dashboard is also shown on our computers in this version.

## Domain model (DDD)

- **Bounded context:** Accounts (who staff are), and Bidding and Payments (what they read).
- **Invariants this task must protect:**
  1. The dashboard only reads. It has no button that changes an auction, a bid, a payment or an account.
  2. The session of the staff and the one of a buyer or a seller never mix: neither token works on the other side.
  3. No answer has a password hash, a token, or an identifier of Stripe.
- **Domain events:** none.

## Acceptance criteria

1. **Given** a staff member with `ADMIN`, **when** they open `/administracion` and sign in with Keycloak, **then** they see the totals: auctions by result, accepted and rejected bids, payments by state and the amount collected.
2. **Given** the same page, **then** two charts show the bids of the last 7 days and the payments by state. Each chart also has its figures in a table, so nobody needs to see colors to read it.
3. **Given** the list of auctions, **when** they search by title, filter by state or change the page, **then** the API returns only that part and the total, and the address of the page keeps the search.
4. **Given** the list of users, **then** they can search by name or e-mail and change the page. Each row has the name, e-mail, roles, date, and number of auctions and bids.
5. **Given** a person without a staff session, **when** they open `/administracion`, **then** they see only the button to sign in. **Given** a Keycloak account without `ADMIN`, **then** they see a message that says so.
6. **Given** the JWT of a buyer or a seller, **then** every new route answers `401`, and without Keycloak, `404`.
7. **Given** a build without the address of Keycloak (QA, PROD, Android and Windows), **then** the page does not exist and nothing links to it.
8. **Given** the page on a phone, a tablet and a computer, in light and dark mode, **then** it passes the accessibility check.

## Contract

| Interface | Change |
|---|---|
| `GET /api/admin/summary` | New. Totals, and the bids of each of the last 7 days in the time of Ecuador |
| `GET /api/admin/auctions` | New optional parameters `search`, `status` and `paymentStatus`. New header `X-Total-Count`. The body does not change |
| `GET /api/admin/users` | New. Parameters `search` and `page`; pages of 50 and `X-Total-Count` |
| Errors | The ones of `/api/admin/auctions` |
| `VITE_STAFF_ISSUER` | New, empty by default. Address of the Keycloak realm for the web build |
| Realm `live-auctions` | The client `live-auctions-staff` accepts the return address and the origin of the local web app |

The total goes in a header and not in the body, so the route of GPW-146 and its Postman request keep working.

## Plan

1. **API.** Input ports `SummarizeForStaffUseCase` and `ListUsersForStaffUseCase`, and the filters of the current one. Only read queries with parameters, never text joined to the SQL. No migration.
2. **Sign-in in the web.** Authorization code with PKCE, with `oidc-client-ts`. The token is kept in memory and not in `localStorage`. After a reload, the page goes to Keycloak with a normal redirect, and Keycloak remembers the session. It does not use the silent sign-in in a hidden frame, because by default Keycloak does not let another origin show its pages in a frame. This is tried first. The staff do not need the reason that made us use `localStorage` for buyers, which is the Android and Windows apps.
3. **Page.** Its code is a separate file, so buyers do not download it. The charts are made with our own HTML and CSS: two bar charts do not justify another library.
4. **How it is shown.** `docker compose --profile staff up` for the API and Keycloak, and `npm run dev` for the web.

**Risks**

| Risk | What reduces it |
|---|---|
| The policy of the web app blocks the requests to Keycloak, which is on another port | The first version runs with the development server, which has no policy. If one day it goes to QA, the policy must name the address of Keycloak |
| The list of users shows the e-mail of everybody | Only with `ADMIN`, only to read, and never in the log of the API. Decision 2 |
| The search of users by e-mail goes in the address of the request, and the access log of Nginx would keep it | On our computers it is acceptable. Before QA or PROD, the search must leave the address or the log must not keep it |
| Many bids make the totals slow | They read the primary, which is enough for a page on our computers: only the three public queries use the replica (GPW-227). Measure with the data of the load test |

## Tasks

| Part | Work | Hours |
|---|---|---|
| 1 | API: totals, filters and users, with the contract and the tests | 6 |
| 2 | Design in Figma: phone, tablet and computer | 2 |
| 3 | Web: sign-in, totals and charts | 5 |
| 4 | Web: lists with search, filters and pages, and the tests | 5 |

Each part is one pull request or more, with at most 400 lines.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3, 4 | Known data in PostgreSQL, and each filter alone and together | Integration |
| 3 | A search with `%`, `_` and quotes finds that text and nothing else | Integration |
| 2, 5, 8 | The page with sample answers, at 390, 834 and 1440 px, in both modes, with axe | Unit, E2E |
| 6 | One request for each kind of token, as in `StaffSecurityTest` | Integration |
| 7 | Search the files of the QA build for the address and the name of the page | CI |
| 1 to 5 | The whole path with the real Keycloak | Manual, with evidence |

## Out of scope

- Changing data: closing or hiding an auction, refunds, and blocking accounts.
- The dashboard in QA and PROD.
- The audit trail of one auction, which has its own route (GPW-149).
- Exporting to Excel or PDF.

## Decisions of the Product Owner

Julián Guevara, 2026-12-30, in the review of [#354](https://github.com/jeyby99/subastas-en-vivo/pull/354):

1. **All of it is built after the beta** that closes on 2027-01-04. If the course asks for it before, we decide again.
2. **`ADMIN` may see the e-mail of every user,** with test accounts and only on our computers. If the dashboard goes to QA or PROD one day, we decide again.
3. **Jhon builds part 1,** and Steven reviews it.
