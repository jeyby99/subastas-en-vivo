# GPW-<n> — <Task title>

<!-- Copy this file to docs/specs/GPW-<n>-<short-name>.md. Fill in what applies, delete the hints and empty sections. Keep it to one or two pages. See README.md for the flow. -->

| Field | Value |
|---|---|
| Status | Draft / Approved / Done |
| Owner | |
| Reviewer | |
| Approved by (Product Owner) and date | |
| Jira | GPW-<n>, story GPW-<n> |
| Requirements | FR-…, NFR-…, BR-…, PO-… |

## Context

<!-- Why this task exists and what problem it solves, in two to four sentences. Link the story and any ADR or diagram it depends on. -->

## Domain model (DDD)

- **Bounded context:** Accounts / Catalog / Bidding / Payments / Realtime
- **Aggregate and entities touched:** <!-- for example, the Auction aggregate and its Bid entities -->
- **Invariants this task must protect:** <!-- the business rules that must always hold, in the words of the ubiquitous language -->
- **Domain events published or consumed:** <!-- for example, BidAccepted after commit -->
- **New terms:** <!-- any word not yet in the ubiquitous language of README.md; add it there too -->

## Acceptance criteria

<!-- Numbered, one behaviour each, testable. -->

1. **Given** …, **when** …, **then** ….
2. **Given** …, **when** …, **then** ….

## Contract

<!-- What other parts of the system see: endpoints, request and response bodies, error codes, STOMP topics, screens or commands. Reference docs/api/openapi.yaml instead of copying it, and list only what this task adds or changes. -->

| Interface | Change |
|---|---|
| | |

## Plan

<!-- How it will be built: files and layers to touch, database migrations, configuration, risks and how to reduce them. -->

## Tasks

- [ ] …
- [ ] …

## Test plan

| Criterion | How it is verified | Type (unit, integration, E2E, manual) |
|---|---|---|
| 1 | | |
| 2 | | |

## Out of scope

- …

## Open questions for the Product Owner

- …
