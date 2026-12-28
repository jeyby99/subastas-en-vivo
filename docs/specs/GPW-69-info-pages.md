# GPW-69 — Informational pages about the platform

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Joel Paredes |
| Reviewer | To be assigned |
| Approved by (Product Owner) and date | |
| Jira | GPW-69 (story US-11), epic GPW-57 |
| Requirements | FR-049, PO-11, OBJ-06 |

## Context

A visitor wants to learn the rules before registering. Today the landing page (`apps/landing`) is one page and does not explain them.

The story was written when the landing page read its texts from Strapi. That changed, and it affects the four criteria:

- Since GPW-212 the texts are files of the repository, and since GPW-224 the auctions come from our API. The landing page does not read `apps/cms` any more.
- `apps/cms` runs only on a developer's computer, with SQLite. It has no public address.
- Cloudflare Pages builds and publishes the landing page on each commit of `dev` (GPW-213). GitHub Actions only checks it.

## Domain model (DDD)

Not applicable: editorial content, no auction data. **New term:** *info page* (one informational page: a title, a summary and its sections).

## Acceptance criteria

The number in brackets is the criterion of the story in Jira.

**Part (a): pages, links and tests**

1. (2) **Given** the landing page, **when** a visitor opens `/info/`, **then** they see the list of info pages, and each one opens at `/info/<slug>/` with its own title and description.
2. (2) **Given** any info page, **then** a button opens the auction app, and the visitor can reach every page with the keyboard only.
3. (4) **Given** a CMS address in `CMS_URL`, **when** the site is built, **then** the pages are the ones published in Strapi, in the order of `position`, and their texts are never read as HTML.
4. (3) **Given** a build without a CMS, or with one that does not answer, **then** the build finishes with the sample pages of the repository.
5. **Given** a rule written in a sample page, **then** the product already applies it today.

**Part (b): Strapi on PostgreSQL**

6. (4) **Given** the settings of a PostgreSQL database, **when** Strapi starts, **then** it keeps its content there. Without them it uses SQLite, as today.
7. (4) **Given** a public address of the CMS, **then** the build can read the published pages, and only the team can edit them.

**Part (c): rebuild when something is published**

8. (1) **Given** a page published, changed or unpublished in Strapi, **then** the landing page is rebuilt and shows it with no manual step.
9. (3) **Given** a CMS that is down, **when** a visitor opens a page that was already published, **then** it is still there, also if a new build starts at that moment.

## Contract

| Interface | Change | Part |
|---|---|---|
| Strapi collection `info-page` | `slug`, `title`, `summary`, `position`, and `sections` (repeatable: `heading`, `body` in plain text) | a |
| `GET /api/info-pages?populate=sections` | New, public, read only, published entries only | a |
| `/info/` and `/info/<slug>/` in the landing page | New, with a link in the header and in the footer | a |
| `CMS_URL`, read when the landing page is built | New, optional. Empty: sample pages | a |
| Database settings of Strapi | New, with environment variables | b |
| Webhook in Strapi and deploy hook in Cloudflare Pages | New | c |

## Plan

**(a) Pages.** Astro reads Strapi once, while it builds, like the auctions of GPW-224: the visitor never calls the CMS. The three sample pages (how an auction works, bidding rules, common questions) are one file that both Astro and the first start of Strapi read, so there are no two copies. This part needs nothing from other people.

**(b) PostgreSQL.** `apps/cms/config/database.js` chooses PostgreSQL or SQLite from the environment, and the `pg` package is added. The code is small; the server is the real work. It needs from people:

- **A place to run.** Strapi asks for at least 2 GB of memory. The QA server has 2 GB in total and already runs three containers, so the CMS does not fit there. One more `t3.small` costs about USD 0.65 a day (GPW-196), and the plan of GPW-199 leaves a margin of only about USD 34 in the AWS credits.
- **Secrets**, created by the owner of the server: the password of the database and the keys of Strapi. They never go in the repository.
- **An administrator** of the CMS and its backups (GPW-92 covers only the database of the auctions).

**(c) Rebuild.** Strapi can call a web address when something is published. There are two ways:

| Option | For | Against |
|---|---|---|
| **Deploy hook of Cloudflare Pages** (recommended) | Strapi calls it directly, and Cloudflare already builds the site. No extra cost: the free plan has 500 builds a month | Its address works without a password, so it is a secret |
| GitHub Actions (`repository_dispatch`) | The run is visible in GitHub | GitHub asks for a body that the webhook of Strapi does not send, so it needs a program in the middle, and a GitHub token and a Cloudflare token |

It needs (b) first, because Cloudflare must reach the CMS to read the pages. The owner of the Cloudflare project creates the hook, writes its address in Strapi and sets `CMS_URL`.

**Risk in (c).** Criterion 4 is right while there is no public CMS. With one, a build during a failure would replace the published pages with the samples. So part (c) changes it: if `CMS_URL` is set and does not answer, the build fails, and Cloudflare keeps the last version online.

## Tasks

- [ ] (a) Collection in Strapi, pages in Astro, links and tests, in two pull requests
- [ ] (b) PostgreSQL in `apps/cms`, after question 2
- [ ] (c) Deploy hook, webhook and the change of criterion 4, after (b)

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 to 4 | The site is built with a small pretend CMS, and then with one that fails; the test reads the HTML | Integration, in CI |
| 5 | The pull request lists the source of each rule; the reviewer checks it | Manual |
| 6 | Strapi starts with a temporary PostgreSQL and serves the sample pages | Integration |
| 7 to 9 | Publish a page, wait for the build, stop the CMS, build again | Manual |

## Out of scope

- The other texts of the landing page, and the auctions: they are not CMS content.
- Spanish version, search and images in the info pages.

## Open questions for the Product Owner

1. **Is part (a) enough for the beta that closes on 2027-01-04?** It covers criterion 2 of the story, but not 1, and 3 and 4 only in part. Recommendation: yes. Deliver (a), and keep GPW-69 open with (b) and (c) for the next sprint.
2. **Do we pay for a server for the CMS?** Recommendation: not before the high availability tests, because both use the same AWS credits. The team can show (b) and (c) in a demo with a temporary server.
3. **Can (c) use the deploy hook of Cloudflare instead of GitHub Actions?** Recommendation: yes. The story asks for an automatic rebuild and does not say with which tool.
4. **Do the pages explain rules that are approved but not built yet?** Examples: a verified card to bid (BR-001), 24 hours to solve a declined charge (BR-011) and the 10 % penalty (BR-012). Recommendation: no. Each task that builds one updates the page (GPW-66 is the first).
5. **The app already has a short page, "Cómo funciona", in Spanish.** Do we keep both? Recommendation: yes for the beta. The app helps people who are already inside, and `/info/` is for visitors and search engines.
