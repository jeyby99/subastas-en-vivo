# GPW-76 — Tell the buyer why a bid failed and help them bid again

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | To be named in the PR |
| Approved by (Product Owner) and date | Joel Paredes, 2026-12-16 |
| Jira | GPW-76 (US-18), epic GPW-53 |
| Requirements | FR-021, NFR-025, UC-03 |

## Context

The room already turns each contract error into Spanish text (`httpClient.ts`) and shows the minimum that
comes with `BID_TOO_LOW` (GPW-101). But the reason appears only in a toast that disappears after 5 seconds,
far from the amount field, and the buyer has to type the new minimum by hand. This task keeps the reason
next to the bid form until the buyer acts on it, and fills in the minimum so one click bids again. The
Android (Capacitor) and desktop (Electron) apps package the same web app, so they get the change too.

## Domain model (DDD)

- **Bounded context:** Bidding.
- **Aggregate and entities touched:** read only. The room shows the `Auction` aggregate as the server
  confirms it; a rejected bid never changes the shown `currentPrice`.
- **Invariants this task must protect:**
  - Only the server decides the price: the room never shows the amount of a rejected bid as the price.
  - The client decides by `code`, never by the server's English `message` (docs/api/openapi.yaml).
  - One bid attempt is one `Idempotency-Key` (GPW-101); this task does not change it.
- **Domain events published or consumed:** none new.
- **New terms:** none.

## Acceptance criteria

1. **Given** a bid is rejected or fails, **then** a message next to the bid form states the reason, stays
   until the buyer changes the amount or bids again, and the price shown is still the server's price.
2. **Given** the server answers `BID_TOO_LOW` with `params.minimum`, **then** the message shows that minimum,
   the amount field is set to it and gets the focus, so the buyer can bid again with one click.
3. **Given** a network failure or a server error (`5xx`, `INTERNAL_ERROR` or a body that is not a contract
   error), **then** the message is a plain Spanish sentence and never shows a status code, a path or a
   stack trace.

## Contract

No change to `docs/api/openapi.yaml`. The API already answers `INTERNAL_ERROR` with a generic message and no
stack trace (`ApiExceptionHandler`, covered by `ApiExceptionHandlerTest`).

| Interface | Change |
|---|---|
| Room bid panel | The reason of a failed bid moves from the toast to an alert under the amount field (`#bid-error`), linked to the field with `aria-describedby` |
| `bidErrorText(error)` | Moves to `src/lib/bidError.ts` so it can be tested on its own; returns the reason and, for `BID_TOO_LOW`, the minimum |

## Plan

- `apps/web/src/lib/bidError.ts`: `describeBidError(error)` returns `{ text, minimum }`. Contract errors use
  the Spanish text of their code; anything else uses one generic sentence.
- `apps/web/src/pages/AuctionRoom.tsx`: keep the last error in the panel, show it under the field with
  `role="alert"`, clear it when the amount changes or a new bid is sent; on `BID_TOO_LOW` set the field to
  the minimum and focus it. The success message stays a toast.
- No style change: the alert reuses `.field-error`.

## Tasks

- [ ] `describeBidError` with unit tests.
- [ ] Persistent alert, minimum in the field and focus in the bid panel.
- [ ] Room tests for the three criteria.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 | Room test: a rejected bid leaves the alert next to the form after 5 s and the price at the server value; changing the amount clears it | Unit (Vitest) |
| 2 | Room test: `BID_TOO_LOW` with `minimum: 260` shows $260, sets the field to 260 and focuses it | Unit (Vitest) |
| 3 | `describeBidError` tests: an `Error('POST /api/... failed with HTTP 500')` and a network failure give the generic sentence; API side already covered by `ApiExceptionHandlerTest` | Unit (Vitest, JUnit) |

## Out of scope

- Bid status and the outbid notification (GPW-77).
- Offline warning and reconnection (GPW-78).
