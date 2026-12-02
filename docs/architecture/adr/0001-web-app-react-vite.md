# ADR-0001: Build the auction web app with React + Vite, not Next.js

- **Jira:** GPW-34 (epic E3 Architecture)
- **Status:** Proposed. Waiting for team review in the PR to `test`.
- **Date:** 2026-11-25
- **Inputs:** GPW-14 study notes (`docs/training/nextjs-vs-vite`, PR #8), GPW-12 React Hook Form, GPW-13 TanStack Query, GPW-7 Astro landing, GPW-8 Strapi CMS, GPW-50 Figma design system, the Jamstack review deck of 2026-11-23.

## Context

Live Auctions has two kinds of pages:

1. **Public content**: landing page, rules, FAQ, terms. It changes now and then and must be indexable. The team already builds it with **Astro + Strapi** as a Jamstack site (GPW-7, GPW-8).
2. **The auction app**: list of live auctions, auction room, bidding, publishing an item, account. It is interactive, changes every second, and most of it sits behind a login. Prices arrive over WebSocket (STOMP) from the Spring Boot API.

`apps/web` is the second kind. We had to choose between a single-page app built with **React + Vite** and a server-rendered app built with **Next.js** (App Router, React Server Components).

Constraints:

- Three sprints, a four-person team that already knows plain React.
- Free hosting: one small server behind Nginx, no budget for a Node.js process per environment.
- Installable on phones, tablets and desktops (PWA).
- The server, not the browser, decides prices, order of bids and closing (ADR-0002).

## Options

| Criterion | React + Vite (SPA) | Next.js (App Router) |
|---|---|---|
| Auction room (realtime, WebSocket) | Natural fit: runs in the browser | Must be a Client Component anyway |
| Screens behind login | Natural fit; SEO not needed | Server rendering adds little |
| Public, indexable pages | Weak | Strong, but Astro already covers them |
| Backend calls | Browser talks to Spring Boot directly | Adds a Node.js layer (BFF) in between |
| Hosting | Static files behind Nginx, $0 | Needs a Node.js server or loses server features |
| PWA | `vite-plugin-pwa` is mature | Service worker needs extra setup |
| Learning curve | Low | Server/client boundaries, caching rules, server actions |

## Decision

1. **`apps/web` is a React 19 + Vite + TypeScript single-page app**, installable as a PWA, served as static files by Nginx.
2. Libraries, chosen from the Sprint 1 training:
   - **React Router** for routes.
   - **TanStack Query** (GPW-13) for server state and caching.
   - **React Hook Form** (GPW-12) for forms and validation.
   - **@stomp/stompjs** for realtime (added in Sprint 2 with the backend).
3. **Public content stays in Astro** (`apps/landing`) fed by Strapi. The two apps link to each other; they do not share a runtime.
4. **The UI follows the Figma design system** (GPW-50): tokens become CSS variables in `apps/web/src/styles/tokens.css`, components follow the Atomic Design levels of the Figma file.
5. **The UI depends on one interface, `AuctionApi`** (`apps/web/src/api/client.ts`). Sprint 1 uses an in-browser mock of the API; Sprint 2 adds the REST + STOMP adapter for Spring Boot. Screens do not change when the adapter changes.

## Consequences

Positive:

- Zero extra hosting cost and one less server process.
- The interactive core (room, bids) uses the simplest model for realtime UIs.
- The same interface lets the front end and the back end advance in parallel during Sprint 2.

Negative and mitigations:

- First load shows a loading state while JavaScript downloads. Mitigation: code splitting per route and the PWA cache.
- Individual auction pages are not indexed by search engines. Mitigation: featured auctions are published on the Astro landing page.
- **Revisit** this decision if the product needs public, shareable auction pages with rich previews that Astro cannot generate.

## Validation

The Sprint 1 prototype in `apps/web` implements the Figma buyer and seller flows on this stack (see `apps/web/README.md`).
