# Next.js and server components vs React + Vite

Study notes for Jira task **GPW-14** (Sprint 1, epic E1 Technology training). Owner: Jhon. Reviewer: Steven.
These notes are input for the architecture decision record **GPW-34** (epic E3). They describe the options; the decision itself belongs to the ADR.

## The two options in one sentence

- **React + Vite**: a single-page application (SPA). Vite is the build tool; React renders everything **in the browser**; routing is a library such as React Router. The output is static files (HTML, JS, CSS).
- **Next.js**: a React **framework** with file-based routing that can render on the **server** (at build time or on every request) as well as in the browser. Its App Router is built on **React Server Components**. It needs a Node.js server to use those server features.

## Key concepts

### Routing

| | React + Vite | Next.js (App Router) |
|---|---|---|
| How routes are defined | In code, with a router library (`<Route path="/auctions/:id">`) | By folders: `app/auctions/[id]/page.tsx` becomes `/auctions/:id` |
| Layouts | Shared components you nest yourself | `layout.tsx` files, nested automatically per folder |
| Loading and error screens | Written by hand | `loading.tsx` and `error.tsx` per route |

### Rendering strategies

| Strategy | Where HTML is produced | When | Typical use |
|---|---|---|---|
| **CSR** (client-side rendering) | Browser | After the JS bundle loads | Vite SPA; screens behind a login |
| **SSG** (static generation) | Build server | Once, at build time | Marketing pages, docs |
| **SSR** (server-side rendering) | Node server | On every request | Pages that must be fresh and indexable |
| **ISR** (incremental static regeneration) | Node server | At build time, then regenerated after a time | Catalogs that change every few minutes |

A Vite SPA does CSR only (SSR is possible but you must build it yourself). Next.js supports all four and lets each route choose.

### Server Components vs Client Components

In the Next.js App Router every component is a **Server Component** by default:

- It runs only on the server, can read data directly (call an API or a database), and sends **HTML plus a serialized result** to the browser, not its JavaScript code.
- It cannot use state, effects or browser APIs (`useState`, `useEffect`, `window`, event handlers).

A file that starts with `'use client'` declares **Client Components**: normal React components that hydrate in the browser and can be interactive. Server Components can render Client Components and pass them props.

```tsx
// app/auctions/[id]/page.tsx: Server Component (default)
export default async function AuctionPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const auction = await fetch(`${process.env.API_URL}/api/auctions/${id}`).then((r) => r.json());
  return (
    <main>
      <h1>{auction.title}</h1>
      <LiveBidPanel auctionId={id} initialPrice={auction.currentPrice} />
    </main>
  );
}

// app/auctions/[id]/LiveBidPanel.tsx: Client Component
'use client';
export function LiveBidPanel({ auctionId, initialPrice }: { auctionId: string; initialPrice: number }) {
  const [price, setPrice] = useState(initialPrice);
  // subscribe to the WebSocket topic for this auction, update price, send bids...
}
```

The same screen in React + Vite is a single client component that fetches the auction after it loads (for example with TanStack Query, see GPW-13) and then subscribes to the WebSocket.

## Comparison for Live Auctions

| Criterion | React + Vite | Next.js |
|---|---|---|
| **Auction room** (real-time, WebSocket, interactive) | Natural fit: everything runs in the browser | Must be a Client Component anyway; server rendering only helps the first paint |
| **Screens behind login** (bids, profile, seller panel) | Natural fit; SEO is not needed there | Works, but server rendering adds little behind a login |
| **Public, indexable pages** | Weak: search engines receive an almost empty HTML | Strong: SSR/SSG produce full HTML |
| **Who serves those public pages today** | The Astro landing page (GPW-7) already covers SEO and marketing content | Would overlap with the Astro landing page |
| **Backend** | Talks straight to the Spring Boot API (REST + STOMP) | Adds a Node.js server between the browser and Spring Boot (a BFF layer) |
| **Hosting and cost** | Static files behind the existing Nginx gateway: $0, no extra process | Needs a Node.js process (or loses server features with `output: 'export'`): more memory on the free EC2 instance |
| **PWA (mobile and desktop install)** | Mature plugin (`vite-plugin-pwa`) generates the service worker | Manifest is built in; the service worker needs extra setup |
| **Developer experience** | Very fast dev server and builds; fewer concepts | More concepts: server vs client boundaries, caching rules, server actions |
| **Learning curve for the team** | Lower; the team already knows plain React | Higher in a three-sprint project |

## What I would bring to the ADR (GPW-34)

Recommendation, as input only:

1. Build **`apps/web` with React + Vite** as a PWA. The core of the product (auction room, bids, seller panel) is interactive, real-time and behind a login, which is where a SPA is strongest. It deploys as static files behind the existing Nginx gateway at no cost, and it calls Spring Boot directly.
2. Keep **SEO and marketing content in Astro** (`apps/landing`), which already renders static HTML.
3. **Revisit Next.js** only if the team later needs public, indexable pages for each auction (for example, shared links that should show a rich preview) and cannot generate them with Astro.

Risks of this choice: the first load of the SPA shows a loading state while the JS downloads (mitigated by code splitting per route and the PWA cache), and public auction pages would not be indexed.

## Sources

- Next.js docs, App Router: https://nextjs.org/docs/app
- Next.js, Server and Client Components: https://nextjs.org/docs/app/getting-started/server-and-client-components
- Next.js, layouts and pages (file-based routing): https://nextjs.org/docs/app/getting-started/layouts-and-pages
- Next.js, static exports and their limits: https://nextjs.org/docs/app/guides/static-exports
- React docs, Server Components: https://react.dev/reference/rsc/server-components
- React docs, `'use client'`: https://react.dev/reference/rsc/use-client
- Vite guide, why Vite: https://vite.dev/guide/why
- Vite guide, server-side rendering: https://vite.dev/guide/ssr
- React Router: https://reactrouter.com/
- Vite PWA plugin: https://vite-pwa-org.netlify.app/
