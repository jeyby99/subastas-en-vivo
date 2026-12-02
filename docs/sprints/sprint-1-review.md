# Sprint 1 review: what is delivered and what is pending

Sprint *Sprint 1 - Jamstack consultation & planning foundations*, 2026-11-20 to 2026-11-26. Sources: Jira GPW statuses on 2026-11-25, merged and open pull requests of this repository, and the Jamstack review deck of 2026-11-23.

## Done in Jira (status *Listo*)

| Area | Jira | Owner | Evidence |
|---|---|---|---|
| Jamstack consultation | GPW-6 notes, GPW-24, GPW-25 studies | Julian | Confluence |
| | GPW-7 Astro landing page with CMS content | Jhon | PR #5, `apps/landing` |
| | GPW-8 Strapi CMS and content API | Steven | PR #4, `apps/cms` |
| | GPW-9 report, GPW-10 slides, GPW-11 Spanish defense | Joel | Deck of 2026-11-23 |
| Technology training | GPW-12 React Hook Form, GPW-13 TanStack Query | Jhon | PR #6, PR #7 |
| | GPW-15 to GPW-19 GraphQL, STOMP, webhooks, databases, Selenium ETL | Steven | PR #14 (open) |
| | GPW-20 to GPW-23 Docker, GitHub Actions, Playwright, n8n | Joel | Confluence |
| Requirements (E2) | GPW-27 FR/NFR, GPW-28 use cases, GPW-29 business flows, GPW-30 35 user stories (GPW-59 to GPW-93) | Julian | Confluence |
| UX/UI (E4) | GPW-35 wireframes, GPW-36 mobile, GPW-37 tablet, GPW-38 desktop, GPW-50 Figma design system | Jhon | PR #9, #10, #13 merged; #11, #12 open |
| Foundations (E5) | GPW-39 to GPW-43 repository, PR template, Jira-GitHub link, Confluence, role rotation | Joel | PR #1 to #3, Confluence |
| | GPW-45 to GPW-48 kickoff, stand-ups, Monday refinement, mid-sprint sync | Joel | Meetings |

## Still in progress in Jira

| Jira | Work | Owner | State in the repository |
|---|---|---|---|
| GPW-14 | Next.js and server components vs React + Vite | Jhon | Done in PR #8 (open); used by ADR-0001 |
| GPW-26 | Stripe and PayPal sandbox study | Julian | Not in the repository; needed before payments (Sprint 3) |
| GPW-31, GPW-32, GPW-33 | C4, UML and database model | Steven | Done in PR #15 (open) |
| GPW-34 | ADR: Next.js vs React + Vite | Steven | **Done in `feature/GPW-34-web-prototype`**, PR to `test` |
| GPW-44 | Thursday planning and design delivery package | Joel | |
| GPW-49 | Sprint 1 review and retrospective | Joel | This file is input for it |

## Delivered with GPW-34 (`feature/GPW-34-web-prototype`)

- ADR-0001 (React + Vite vs Next.js, covering the Astro landing page and the auction app) and ADR-0002 (bid concurrency) in `docs/architecture/adr`.
- Architecture overview: containers, REST and STOMP contracts, front-end structure.
- Functional prototype of `apps/web` on the chosen stack with the Figma design (GPW-50).
- This review and the Sprint 2 plan, created in Jira as sprint *Sprint 2 - Core API and live bidding* (GPW-94 to GPW-108).

## Open points

- Next bidder after a voluntary withdrawal: SRS FR-028 and GPW-29 section 8 disagree (raised by Julian in GPW-30). Tracked in GPW-107.
- PR #13 asked to add the Figma link to the *UX-UI Design* page in Confluence. Confirm it is done.
- Board 34 also has an empty future sprint called *GPW Sprint 1*; delete it or rename it in the planning meeting.
