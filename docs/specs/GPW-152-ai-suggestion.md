# GPW-152 — Suggest the title and the description of an item from its photo

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Steven Morales (API) |
| With | Jhon Ávila (publish form) |
| Reviewer | Joel Paredes |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-28 ([#305](https://github.com/jeyby99/subastas-en-vivo/pull/305)) |
| Jira | GPW-152 (US-43) |
| Requirements | Course requirement 19 (LLM or VLM); Research Task, unit 5 |

## Context

The seller writes the title and the description by hand. The form already prepares a photo of 1,200 px at most (GPW-155), although the API cannot save it yet. That photo is enough to ask a vision model for a first text, which the seller corrects.

## Domain model (DDD)

- **Bounded context:** Catalog.
- **Aggregate and entities touched:** none. A suggestion is a text in the form; it is not saved.
- **Invariants this task must protect:**
  1. Nothing is published without the seller: the suggestion only fills the form.
  2. The key of the provider never reaches the browser or the repository.
  3. Publishing works when the provider fails or is not configured.
  4. The team can never receive an unexpected bill.

## Acceptance criteria

1. **Given** a photo in the form, **when** the seller chooses "Sugerir con IA", **then** the title and the description are filled in Spanish, with a note that says that the text comes from an AI and must be reviewed.
2. **Given** a field that the seller already wrote, **then** the suggestion does not replace it.
3. **Given** no photo, **then** the button is disabled.
4. **Given** that the provider fails, takes more than 15 seconds or is not configured, **then** the form says so, keeps its data, and the item can be published.
5. **Given** a user who is not a seller, or nobody signed in, **then** the API answers `403` or `401`, and the provider is not called.
6. **Given** a file that is not a JPEG, or one larger than 700 KB, **then** the API answers `400`, and the provider is not called.
7. **Given** that the limit of the day was reached, **then** the API answers `429` until the next day.
8. **Given** any request, **then** the log has its result and its duration, and never the photo, the text or the key.
9. **Given** a photo that contains text with instructions, **then** the answer is still only a title and a description, shown as plain text.

## Contract

| Interface | Change |
|---|---|
| `POST /api/auctions/suggestion` (sellers) | New. Body: the JPEG, `image/jpeg`. Answer `200`: `{ "title": "...", "description": "..." }`, with the lengths that publishing accepts |
| Errors | `400 VALIDATION_ERROR`, `401`, `403`, `429 TOO_MANY_REQUESTS`, and the new `503 SUGGESTION_UNAVAILABLE` |
| `APP_AI_API_KEY`, `APP_AI_MODEL` | New, empty by default. Without them the answer is `503` |
| `APP_AI_DAILY_LIMIT` | New, 100 by default |
| Database | None |

## Decisions

**Google Gemini, with a Flash-Lite model.** It reads images, answers in a fixed JSON shape, and has a free tier, so the project can show the feature without a credit card. The provider is behind an output port, so changing it means one new adapter. The name of the model is a setting, because models are replaced often.

**The free tier uses the content to improve the products of Google.** Its price page says so, and the paid tier does not. So the form tells the seller, before the click, that the photo is sent to Google. The demo uses photos of the team, without people.

**The API calls the provider, not the browser.** A key in the web app can be copied by anyone.

**One limit for the whole platform and the day.** The limit of GPW-226 stops one person, not many. The count is in memory, so it starts again with the API, and each instance has its own. That is enough while the tier is free, because Google rejects what is over its quota. It must move to Valkey before a card is added.

## Cost

| Tier | Price | 100 suggestions a day |
|---|---|---|
| Free | USD 0 | USD 0 |
| Paid, Flash-Lite model | USD 0.30 per million input tokens and USD 2.50 per million output tokens | About USD 0.10, with about 1,500 tokens in and 200 out for each photo |

Prices read on 2026-12-28 at `ai.google.dev/gemini-api/docs/pricing`. The tokens are an estimate: the first real call gives the exact number, and this table is corrected with it.

## Plan

1. API: the use case, the port, the adapter with the HTTP client that Stripe already uses, the daily limit, and the contract.
2. Web: the button, the notice, and the states of loading and error. The demo mode answers with a fixed text.
3. The key goes to QA by hand, as the one of Stripe. Joel does it.

**Risks**

- The model can be wrong about the brand or the condition. The note asks the seller to review, and the prompt asks for only what the photo shows.
- The Content-Security-Policy does not change, because the browser only calls our API.

## Tasks

- [x] Contract and API with a fake provider
- [x] Adapter of the provider
- [ ] Button in the form
- [ ] Key in QA, one real call, and the real cost

## Notes of the implementation

- GPW-153 was built first, so the count of the day is the one it agreed: a suggestion, a search and a question add one each, and one person can use 20 of the 100. `APP_AI_DAILY_LIMIT` and `APP_AI_DAILY_LIMIT_PER_USER` are the same variables. Criterion 7 is also true for the limit of one person.
- The suggestion is also one of the 10 writes that a host can send in one minute (GPW-226).
- The assistant sends its call again after a `503` of Google. The suggestion does not, because both calls could take more than 15 seconds: the seller can choose the button again.
- The adapter is next to the ones of the assistant, and uses the same class for the calls to Gemini. It needs the key and the model, but not the vector database.
- The first bytes of the file decide whether it is a JPEG, not the type that the client writes.
- A suggestion without a title cannot be used, so it answers `503`. One without a description can: publishing accepts it.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 2, 3, 4 | The form with a fake answer, a filled field, no photo and an error | Web |
| 4, 5, 6, 7 | The endpoint with a fake provider: roles, wrong files, late answer and limit | Integration |
| 8 | The log of a request that works and one that fails | Integration |
| 9 | An answer with HTML or with other fields is cut to a title and a description | Unit |
| 1, 9 | Three real photos in QA, one of them with instructions written on it | Manual |

## Out of scope

- The category, the price and the search by photo.
- Saving the photo in the API.

## Decisions of the Product Owner

Julián Guevara, 2026-12-28, in the review of [#305](https://github.com/jeyby99/subastas-en-vivo/pull/305):

1. **The free tier is accepted,** with the notice before the click and with photos of the team, without people. If real sellers use it one day, it is decided again.
2. **It is built after the beta.** GPW-153 covers the language model of requirement 19. If GPW-153 has not started by 2027-01-02, this story can cover it.
