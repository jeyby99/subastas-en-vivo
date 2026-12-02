# Clickable prototype

React + Vite prototype of the Live Auctions screens. It is a design artifact for epic E4 (UX/UI), not the production app: data is sample data and the "server" is simulated in the browser.

| Task | What this folder provides |
|---|---|
| GPW-35 Wireframes | Screen structure and the gray wireframe look (`src/layout.css`, `src/wireframe.css`) |
| GPW-36 Mobile prototype | Visual design (`src/theme.css`); see [`../prototypes`](../prototypes/) |
| GPW-37 Tablet prototype | Tablet layout: `@media (min-width: 600px)` in `src/layout.css` |
| GPW-38 Desktop prototype | Desktop layout: `@media (min-width: 1024px)` in `src/layout.css` |

Add `?wf` before the `#` in the URL (http://127.0.0.1:5180/?wf#/auctions) to see the gray wireframe instead of the visual design.

## Run

```powershell
cd docs/design/prototype
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:5180. Other commands: `npm.cmd run build`, `npm.cmd run preview`, `npm.cmd run typecheck`.

## Screens and routes

| Route | Screen |
|---|---|
| `#/login` | Log in |
| `#/signup` | Sign up with the card block |
| `#/auctions` | Product list (default) |
| `#/auction/1` | Auction room and bid panel |
| `#/sell` | Publish an item |

## Code map

| File | Role |
|---|---|
| `src/router.ts` | Tiny hash router: reads `location.hash` and returns the current route |
| `src/data.ts` | Sample auctions and the +$5 rule |
| `src/components/Shell.tsx` | Top bar and bottom navigation |
| `src/screens/*.tsx` | One component per screen |
| `src/layout.css` | Structure and spacing, mobile first |
| `src/wireframe.css` | Low-fidelity gray look (loaded with `?wf`) |
| `src/theme.css` | Visual design: palette, surfaces, bid state colors |
| `src/main.tsx` | Loads `layout.css` plus either the theme or the wireframe look |
