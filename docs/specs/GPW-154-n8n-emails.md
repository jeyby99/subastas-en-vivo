# GPW-154 — Send the result of an auction by e-mail with n8n

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Julián Guevara |
| Reviewer | Joel Paredes |
| Approved by and date | Pending. The owner is the Product Owner of Sprint 5, so the reviewer approves this spec |
| Jira | GPW-154 (US-45) |
| Requirements | Instructor's requirement 20 (n8n) |

## Context

When an auction closes, only the people with the screen open know the result. This task sends one e-mail to the seller and one to the provisional winner. The instructor asks for a workflow in n8n, so the API tells n8n that the auction closed, and the workflow writes and sends the e-mails.

**No e-mail leaves the computer in this version.** The platform does not verify the addresses of its users, so a real message could reach a stranger. The workflow sends to Mailpit, a mailbox for tests that shows every message in the browser.

## Domain model (DDD)

- **Bounded context:** Bidding. n8n is outside the domain: it has no rules, and it never changes an auction.
- **Aggregate and entities touched:** none.
- **Invariants this task must protect:**
  1. n8n never delays or stops a close, a charge or a live event.
  2. Nobody gets the same e-mail twice.
  3. The e-mail does not say that the item is sold or paid. At the close, the winner is provisional, and the charge can still be declined.
  4. E-mails and names are never written in the log of the API or in the repository.
- **Domain events consumed:** the close of an auction, after its commit.

## Acceptance criteria

1. **Given** an auction that closes with bids, **then** Mailpit has two messages: one for the seller, with the final price, and one for the provisional winner.
2. **Given** an auction that closes without bids, **then** Mailpit has one message, for the seller.
3. **Given** the same call twice, or a payment that changes after the close, **then** no other message is sent.
4. **Given** n8n stopped, **then** the API starts, the auction closes and is charged as always, and the log has one warning with the id of the auction.
5. **Given** a call without the right token, **then** n8n answers `403` and nothing is sent.
6. **Given** `docker compose --profile automation up`, **then** the workflow is imported and working, without any step in the editor.
7. **Given** a workflow that ran, **then** n8n shows the run, its steps and its result.
8. **Given** an environment without `APP_N8N_WEBHOOK_URL`, **then** everything works as today.

## Contract

The API sends `POST` to the address in `APP_N8N_WEBHOOK_URL`, with the token in the header `X-Webhook-Token`:

```json
{
  "event": "AUCTION_CLOSED",
  "auctionId": "5c5bed78-9778-4738-ab6b-f8cc72ee5c26",
  "title": "Vintage camera",
  "outcome": "WITH_WINNER",
  "closedAt": "2026-12-28T15:04:05Z",
  "finalPrice": "125.00",
  "seller": { "name": "Ana P.", "email": "ana@example.com" },
  "winner": { "name": "Carlos R.", "email": "carlos@example.com" }
}
```

`event` leaves room for the e-mail of a declined charge (GPW-85, criterion 2), which can use the same workflow when that task has code. `outcome` is `WITH_WINNER` or `WITHOUT_BIDS`, the same words as in GPW-157. Without bids, `finalPrice` and `winner` are `null`.

| Interface | Change |
|---|---|
| REST, STOMP and database | None |
| `APP_N8N_WEBHOOK_URL`, `APP_N8N_WEBHOOK_TOKEN` | New, empty by default. Without the address, the API calls nobody. With the address and no token, the API does not start |
| `compose.yaml` | Services `n8n` and `mailpit` in the profile `automation`. Their pages open only from the same computer |
| `infra/n8n/auction-closed.json` | The exported workflow, without credentials or saved data |

## Decisions

1. **`ClosingService` gives the notice, not `AuctionEvents`.** Today a payment change calls `auctionClosed` again, to update the screens. A listener there would send the e-mails a second time.
2. **One output port for the notices of a close, shared with GPW-157.** The gRPC service writes a notice in its log, and n8n sends the e-mail. The task that starts first adds the port, and the other one adds its adapter.
3. **The addresses go in the call.** The other option is a route where n8n asks for them, which is one more door to protect. The call stays inside the network of Compose, and n8n deletes the data of its runs after 7 days.
4. **Three attempts in the background:** at once, after 10 seconds and after 60. Each one waits 2 seconds at most. If the API stops in between, that notice is lost. A table of pending notices would solve it, and it is not worth it while the e-mails are not real.
5. **n8n answers before it sends, and removes what it already saw.** A slow mail server does not make the API try again. If two attempts arrive, the workflow keeps the first one of each `event` and `auctionId`, with its own *Remove Duplicates* step.
6. **Plain text, in Spanish as the web app, with a fixed subject.** The title and the names are written by users. In plain text they cannot add links or images that look like ours.

## Plan

- `infra/n8n/`: the workflow and a start script. It writes the two credentials from the environment, imports them and the workflow, publishes it and starts n8n.
- API: the output port, called by `ClosingService` after the commit, and its adapter in a thread of its own.
- `infra/README.md`: how to see it in the demo.
- **Risk:** import and publication without the editor. It is the first thing to try, because criterion 6 depends on it.

**Order:** after GPW-149. It does not need its code.

## Tasks

- [ ] n8n and Mailpit in the local stack, with the workflow
- [ ] Port and adapter in the API
- [ ] Page of the demo, with a real run

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2 | An auction that closes calls a fake server with the right body | Integration |
| 1, 2, 3, 5, 6 | A script starts the profile, calls the webhook and reads the messages with the API of Mailpit | Script test |
| 3 | A payment that changes does not call the fake server again | Integration |
| 4 | No server, and one that answers late: the auction closes and is charged, with one warning without e-mails | Integration |
| 7 | The run in the page of n8n | Manual |
| 8 | The API without the variables, and with the address but no token | Integration |
| Invariant 4 | A test fails if the exported workflow has a token, saved data or an address | Script test |

## Out of scope

- Real e-mails, and the verification of addresses.
- n8n in QA and PROD. The instances have little memory, and it would need its own access control.
- The e-mail of a declined charge. It is a criterion of GPW-85 (#301), and it is added to this workflow after that code.
- E-mails for a payment that worked or for a lost bid.

## Open questions for the reviewer

1. Is Mailpit enough for the beta? I propose yes: requirement 20 asks for n8n, and real messages need verified addresses first.
2. Is the profile `automation` right, as Keycloak uses `staff`? The normal `docker compose up` stays light.
