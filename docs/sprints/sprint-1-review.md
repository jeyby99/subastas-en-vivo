# Sprint 1 review: what is delivered and what is pending

Evidence: branches, merged commits and open pull requests of this repository on 2026-11-25, plus the Jamstack review deck of 2026-11-23. Jira statuses were not readable when this file was written; check them before the review meeting and correct this table if they differ.

## Delivered (merged into `dev`)

| Jira | Work | Owner | Evidence |
|---|---|---|---|
| GPW-39 | Monorepo skeleton, PR checks workflow, `dev` / `test` / `main` branches | Jeyby | PR #1, #2, #3 (promoted to `main`) |
| GPW-8 | Local Strapi 5 CMS with two collections | Steven | PR #4, `apps/cms` |
| GPW-7 | Astro landing page reading Strapi at build time | Jhon | PR #5, `apps/landing` |
| GPW-12 | React Hook Form study and demo | | PR #6, `docs/training/react-hook-form` |
| GPW-13 | TanStack Query study and demo | | PR #7, `docs/training/tanstack-query` |
| GPW-35 | Wireframes | Jhon | PR #9 |
| GPW-36 | Mobile prototype | Jhon | PR #10 |
| GPW-50 | Figma design system and clickable prototypes | Jhon (reviewer Steven) | PR #13, `docs/design/figma` |
| GPW-9 (deck) | Jamstack review presentation | Team | Deck of 2026-11-23 |

## Done but not merged yet (open pull requests)

| Jira | Work | Owner | PR | Action |
|---|---|---|---|---|
| GPW-14 | Next.js vs React + Vite study | Jhon | #8 | Review and merge; input for GPW-34 |
| GPW-37 | Tablet prototype | Jhon | #11 | Review and merge |
| GPW-38 | Desktop prototype | Jhon | #12 | Review and merge (contains #11) |
| GPW-15 to GPW-19 | Backend study notes: STOMP demo, payment webhooks, database options, GraphQL vs REST, Selenium ETL | Steven | #14 | Review and merge |
| GPW-31 to GPW-33 | C4, UML and relational model diagrams | Steven | #15 | Review and merge; source for ADR-0002 |

## Delivered in this branch (`feature/GPW-34-web-prototype`)

| Jira | Work |
|---|---|
| GPW-34 | ADR-0001 (React + Vite vs Next.js) and ADR-0002 (bid concurrency), architecture overview in `docs/architecture` |
| GPW-34 | Functional prototype of `apps/web` on the chosen stack, following the Figma design (GPW-50) |
| GPW-34 | Sprint 1 review (this file) and Sprint 2 plan (`sprint-2-plan.md`) |

## Pending or to confirm in Jira

- GPW-34 was also reserved for the team meeting: confirm that the ADR is the agreed outcome.
- PR #13 asked to add the Figma link to the *UX-UI Design* page in Confluence. Confirm it is done.
- Requirements and use cases listed in `docs/README.md` are not in the repository yet.
- `apps/api` and `infra` are still placeholders (planned for Sprint 2).
