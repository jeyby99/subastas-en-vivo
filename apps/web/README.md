# apps/web

Auction web app of Live Auctions: React 19 + Vite + TypeScript, mobile first, following the Figma design system (GPW-50). The stack is decided in [ADR-0001](../../docs/architecture/adr/0001-web-app-react-vite.md) (GPW-34).

> **Status: Sprint 1 functional prototype.** Every Figma buyer and seller screen works, but the backend is simulated in the browser. Data lives in `localStorage`; nothing is sent to a server. The real API arrives in Sprint 2.

## Run

Requires Node.js 22 or newer.

```powershell
cd apps/web
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:5173. Other commands:

| Command | What it does |
|---|---|
| `npm.cmd run build` | Type-check and build static files into `dist/` |
| `npm.cmd run preview` | Serve the built app on http://127.0.0.1:4173 |
| `npm.cmd test` | Unit tests of the bidding rules (Vitest) |
| `npm.cmd run typecheck` | TypeScript only |
| `npm.cmd run test:coverage` | Unit tests with a coverage report in `coverage/` |
| `npm.cmd run test:e2e` | E2E tests with Playwright (desktop and mobile) against `npm run preview`, or against `E2E_BASE_URL` |
| `npm.cmd run test:e2e -- real-api` | The whole flow, from sign-in to the closing, against the real API. Start the local stack, build with `VITE_API_MODE=http` and set `E2E_REAL_API=true` first; without it the test is skipped |

`npm run dev` and `npm run preview` send `/api` and `/ws` to the local API on http://127.0.0.1:8081, like Nginx does in the web image. Start it with `docker compose -f infra/compose.local.yml up --build -d` from the repository root, or point the proxy elsewhere with `DEV_API_PROXY_TARGET`. See [Run the full stack locally](../../README.md#run-the-full-stack-locally).

## Demo script (about 5 minutes)

Demo accounts (password `demo1234`, also offered as buttons on the sign-in screen):

| Account | Role in the demo |
|---|---|
| `comprador@demo.ec` | Buyer, "Jhon A." |
| `vendedora@demo.ec` | Ana M., seller of the vintage camera |

1. **Browse.** Open `/subastas`. Filter by category and search in the top bar. The vintage camera ends in about 5 minutes and shows "Termina pronto".
2. **Bid.** Sign in as the buyer, open the camera and bid $105. The panel shows "Vas ganando" and the history shows "Tú".
3. **Realtime.** Open the same auction in a **second tab**. Bid there (or press *Controles de demostración > Otro usuario puja*). The first tab updates at once and shows "Te superaron".
4. **Rules.** Try a bid below the minimum (form error), or sign in as the seller and open her own camera (bidding is blocked).
5. **Closing.** Wait for the countdown or press *Cerrar ahora*. The panel shows "¡Ganaste!" or the final price.
6. **Sell.** Go to *Vender*, add a photo from your computer, fill in the form and watch the buyer preview update. Publish, then open the new auction.
7. **Responsive.** Resize the window: the layout follows the Figma templates for mobile (390), tablet (834) and desktop (1440).

To start over, go to *Cuenta > Reiniciar datos de demostración*.

## Screens and routes

| Route | Screen (Figma) |
|---|---|
| `/subastas` | Live now: hero, category chips, auction cards (Row on mobile, Tile on tablet and desktop) |
| `/subastas/:id` | Auction room with the Bid Panel (open, pending, leading, outbid, won, closed) |
| `/ingresar` | Welcome back (Sign In Form) |
| `/crear-cuenta` | Sign up with the card block |
| `/vender` | Publish an item with buyer preview |
| `/vender/publicada/:id` | Your auction is live |
| `/cuenta` | My bids, my auctions, sign out, reset demo |
| `/como-funciona` | How it works |

## Code map

| Path | Role |
|---|---|
| `src/api/types.ts` | DTOs that mirror the planned REST and STOMP contract |
| `src/api/client.ts` | `AuctionApi`: the only interface the UI uses |
| `src/api/mock/engine.ts` | Bidding rules as pure functions (same rules as ADR-0002) |
| `src/api/mock/engine.test.ts` | Tests of those rules |
| `src/api/mock/mockApi.ts` | Persistence, locking and events that stand in for the server |
| `src/api/mock/seed.ts` | Sample auctions from the Figma file |
| `src/lib/queries.ts` | TanStack Query hooks and realtime cache updates |
| `src/lib/session.ts` | `useSession()`: token from the session store, signed-in user from TanStack Query |
| `src/stores/` | Zustand stores of browser-owned state: `session` (token), `ui` (theme) and `live` (the live session, in memory) |
| `src/components/` | Icon, Auction Card, Badge, Countdown, Nav Bar |
| `src/pages/` | One file per flow |
| `src/styles/tokens.css` | Figma variables: colors, spacing, radius, shadows, font. Components use only the semantic `--color-*` tokens, which have light and dark values (GPW-143); `tokens.test.ts` checks their contrast |
| `public/images/auctions/` | Sample item photos from Unsplash ([credits](public/images/auctions/CREDITS.md)) |
| `src/lib/image.ts` | Shrinks a seller's photo in the browser before it is stored |

## State: where each piece lives (GPW-135)

Each kind of state has one owner. Data that the server owns stays in TanStack Query; Zustand keeps only what the browser owns: its preferences, its token and its live session (GPW-231). No price, bid or result is copied into Zustand, so there is never a second copy to go stale.

| State | Owner | Why |
|---|---|---|
| Session token | Zustand `session` store, persisted in `localStorage` (`live-auctions.token`, raw) | The browser owns it after sign-in; it must survive a reload (ADR-0004). Other tabs follow a sign-in or sign-out |
| Signed-in user | TanStack Query `['me', token]` | Server data (`GET /api/auth/me`); sign-in seeds it with the user the API returns |
| Auctions, bids, results | TanStack Query (`src/lib/queries.ts`) | Server data. STOMP price, bid and status events patch these caches in place (`applyEvent`), with no extra `GET` |
| Theme preference | Zustand `ui` store, persisted (`live-auctions.ui`) | The browser owns it. `src/lib/theme.ts` mirrors it onto `<html data-theme>`; with no choice, CSS follows the system (GPW-143) |
| Live session: realtime connection, last event and its version per auction, bid on its way | Zustand `live` store, in memory (`src/stores/live.ts`) | Only this browser knows it. `useOnline()` and the room read it |
| Filters and search | URL (`?q=`, `?categoria=`) | Links can be shared and the Back button works |

Rule for new state: if the server can answer it, it is a query; if only this browser knows it, it is a store; if it should be shareable as a link, it is the URL.

### A bid on its way (GPW-231)

The room shows a bid as *Enviando* from the moment it is sent. It is not an accepted bid, so it does not change the price, the number of bids or the leader. It lives in the `live` store and not in the TanStack cache: undoing it there would mean going back to a copy taken before the bid, which would erase the events that arrived in between. The real bid has the same `Idempotency-Key`, so it is never drawn twice.

### The last catalogue (GPW-231)

`src/lib/catalogCache.ts` keeps the query `['auctions']` in `localStorage` (`live-auctions.catalog`), so the list is on screen, marked as old, when the API does not answer.

- Only that exact key: no rooms, bids, user, token or mutations. The fields about people (`sellerId`, `sellerName`, `leaderId`, `winner`, `winnerBidId`) are removed first.
- It is ignored after 24 hours, counted from the answer of the API, or when the version of the app changes.
- It is always asked again. *Mi cuenta* waits for that answer, because the copy does not say who sells or who leads.

### Forms and Devtools

Publishing, sign-in and register use `useSubmitOnce` (`src/lib/submitOnce.ts`): a mutation that sends one request for a double click, and fails at once without a connection instead of being sent later.

TanStack Query Devtools load only with `npm run dev`. Their inline styles are blocked by our Content-Security-Policy, so no build has them, QA included.

## Design mapping

| Figma | Code |
|---|---|
| Variables (Navy 900, Blue 600, Gold 500, Green 600, Coral 600, Slate) | `src/styles/tokens.css` |
| Button Primary / Gold / Secondary / Ghost | `.btn-primary`, `.btn-gold`, `.btn-secondary`, `.btn-ghost` |
| Badge Live / Ending soon / Leading / Closed | `.badge-live`, `.badge-ending`, `.badge-leading`, `.badge-closed` |
| Product Thumb | `ProductThumb` in `AuctionCard.tsx` |
| Auction Card Row / Tile | `AuctionCard` (Row below 768 px, Tile above) |
| Bid Panel | `BidPanel` in `pages/AuctionRoom.tsx` |
| Nav Bar Mobile Top + Tabs, Tablet, Desktop | `components/Layout.tsx` |

Interface text is in Spanish for Ecuadorian users; code and docs are in English.

## Known limits of the prototype

See *What the Sprint 1 prototype simulates* in [`docs/architecture`](../../docs/architecture/README.md#what-the-sprint-1-prototype-simulates). In short: no real server, no real payments, photos stay in the browser, demo-only authentication.
