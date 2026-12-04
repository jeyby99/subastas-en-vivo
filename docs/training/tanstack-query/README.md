# TanStack Query

Study notes for Jira task **GPW-13** (Sprint 1, epic E1 Technology training). Owner: Jhon. Reviewer: Steven.

## What it is

[TanStack Query](https://tanstack.com/query/latest) (formerly React Query) is a library for **server state** in React: data that lives on the backend and that the frontend only borrows, such as the list of auctions or the current price of an item. It fetches that data, caches it, keeps it fresh and tells the UI when it is loading, refreshing or failing.

## What problem it solves

There are two kinds of state in a frontend:

| Client state | Server state |
|---|---|
| Belongs to the browser: an open menu, a selected tab, a form draft | Belongs to the server: auctions, bids, the user profile |
| Always up to date | Can become **stale** the moment someone else changes it |
| `useState`, `useReducer`, context | Needs fetching, caching, refreshing and error handling |

Doing server state by hand with `useEffect` + `useState` means writing loading flags, error flags, retries, cancelation, deduplication of identical requests and "refetch after a change" again and again. TanStack Query does all of that with two hooks.

## How it works

1. **`QueryClient`** holds one cache for the whole app. `QueryClientProvider` makes it available to every component.
2. **Query keys** name each piece of data in the cache, for example `['auctions']` for the list and `['auctions', 2]` for auction 2. Two components that use the same key share one request and one cached result.
3. **`useQuery({ queryKey, queryFn })`** returns `data`, `isPending` (first load), `isFetching` (any request in flight, including background refreshes), `isError` and `error`.
4. **Stale-while-revalidate.** Cached data is shown at once; if it is older than `staleTime`, TanStack Query fetches again in the background and swaps in the new data. Defaults: `staleTime` 0, unused data is removed after `gcTime` (5 minutes), queries refetch on window focus and on reconnect, and failed queries retry 3 times.
5. **`useMutation({ mutationFn })`** sends changes (POST, PUT, DELETE) and exposes `isPending`, `isError`, `isSuccess` and `data`.
6. **Invalidation.** After a mutation, `queryClient.invalidateQueries({ queryKey: ['auctions'] })` marks every query that starts with that key as stale, and the visible ones refetch. `setQueryData` writes a known result straight into the cache.
7. **`refetchInterval`** polls on a timer. **Devtools** show every query, its key, its state and its data.

## Syntax

```tsx
const queryClient = new QueryClient({ defaultOptions: { queries: { staleTime: 3000 } } });

<QueryClientProvider client={queryClient}>
  <App />
</QueryClientProvider>;

// Read
const { data, isPending, isError, error, isFetching } = useQuery({
  queryKey: ['auctions'],
  queryFn: fetchAuctions,
});

// Write
const queryClient = useQueryClient();
const placeBid = useMutation({
  mutationFn: (amount: number) => api.placeBid(auctionId, amount),
  onSuccess: (updated) => queryClient.setQueryData(['auctions', auctionId], updated),
  onSettled: () => queryClient.invalidateQueries({ queryKey: ['auctions'] }),
});

placeBid.mutate(105);
```

## Where it fits in Live Auctions

| Screen | Use |
|---|---|
| **Product list** | `useQuery(['auctions'])`: cached, so going back from an auction is instant |
| **Auction room** | `useQuery(['auctions', id])` for the first load of the item, its price and its bid history |
| **Place a bid** | `useMutation` + `isPending` to block double bids; `onSettled` invalidates so a rejected bid (someone was faster) shows the new price at once |
| **My bids / profile** | Cached queries that refresh on focus |

**It does not replace WebSocket.** The live price in the room must arrive through WebSocket (STOMP), as in the architecture slide. The best combination is: TanStack Query loads the initial data and owns the cache, and each WebSocket message updates that cache with `setQueryData(['auctions', id], ...)`. The screen then has one source of truth whether the data came from HTTP or from the socket. Polling with `refetchInterval`, as in the demo, is only a fallback if the socket drops.

## Demo

[`demo/`](demo/) is a Vite + React + TypeScript app with a fake in-memory server (`src/fakeApi.ts`). On that server, "another bidder" raises a random auction every 6 seconds.

```powershell
cd docs/training/tanstack-query/demo
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:5174 and try:

1. Wait a few seconds: a price in the list goes up without any click. The list polls every 4 seconds and the badge says "refreshing…" during each request.
2. Open an auction and click **Bid**: the button shows "Sending…", then "Bid accepted", and the list shows the new price right away (invalidation).
3. Open another auction and come back: the first one appears at once from the cache, then refreshes in the background.
4. Open the Devtools (flower icon, bottom right) to see the `['auctions']` and `['auctions', id]` entries and their state.

The code that matters is in `src/queries.ts` (keys, queries, mutation) and `src/main.tsx` (the `QueryClient`).

## Pros and cons

| Pros | Cons |
|---|---|
| Removes most loading, error and caching code | Another concept to learn: keys, stale time, invalidation |
| Deduplicates requests and shares data between components | Wrong `staleTime` choices cause too many or too few requests |
| Background refresh, retries and focus refetch for free | Not for client state; that still lives in `useState` or context |
| Devtools make the cache visible | Real-time data still needs WebSocket |

## Sources

- Overview: https://tanstack.com/query/latest/docs/framework/react/overview
- Important defaults: https://tanstack.com/query/latest/docs/framework/react/guides/important-defaults
- Query keys: https://tanstack.com/query/latest/docs/framework/react/guides/query-keys
- Mutations: https://tanstack.com/query/latest/docs/framework/react/guides/mutations
- Query invalidation: https://tanstack.com/query/latest/docs/framework/react/guides/query-invalidation
- Updates from mutation responses (`setQueryData`): https://tanstack.com/query/latest/docs/framework/react/guides/updates-from-mutation-responses
- Devtools: https://tanstack.com/query/latest/docs/framework/react/devtools
