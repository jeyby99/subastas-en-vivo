# Time to recover the room from a lost connection, 2026-12-27

GPW-78, criterion 2: the room reconnects within 10 seconds of the network and shows the current price.

**Result: 1.9 to 3.9 seconds in QA, six times out of six.**

## How it was measured

- QA through its domain, `https://grupo2qa.programacionwebuce.net`, with the version of `test` at commit `7f252ef`.
- Chromium without a window, 390 x 844, on a computer. No sign-in and no change in the data.
- The room of a closed auction, because QA had no open one. The notice and the reload are the same in both.
- The live channel was closed and could not open again for 5 to 7 seconds. In the first group the browser was also offline.
- The time goes from the return of the network to the message "Conexión recuperada. El precio está actualizado.", which the room shows only after the reload succeeds.

| Drop | Time 1 | Time 2 | Time 3 |
|---|---|---|---|
| The browser is offline and the live channel closes | 1.9 s | 3.9 s | 2.4 s |
| Only the live channel closes | 1.9 s | 3.9 s | 2.4 s |

The notice "Sin conexión" appeared in less than 0.1 s, because the closed channel was told to the page at once.

## What it means

The client tries again every 3 seconds, so the wait depends on the moment when the network returns. The rest, less than 1 second, is the new connection and the reload.

## Not measured

- A phone that loses its signal without closing the channel. The version measured does not detect that drop with heartbeats, because its server sends none. They are in `dev` (GPW-200) and reach QA with pull request #274. Measure again then.
- PROD, which is out of the scope of the spec.

## Update of 2 January 2027: bids during the drop

**Result: 1.4 to 3.0 seconds, sixteen times out of sixteen.** In every one, the room came back with the last price and the three bids.

- The local stack (API of `dev` at commit `5d2a200`, PostgreSQL and Valkey) and the build of the web app, in Edge. Eight times at the desktop size and eight at the size of a phone.
- A buyer leads with $50 and loses the network. Another person bids $60 and $70. Then the network returns.
- During the drop, the room says "Sin conexión", keeps $50 and does not let the buyer bid.
- The time goes from the return of the network to the button "Pujar $75", which only works after the reload succeeds. Then the buyer bids $75 and the other person sees it without a reload.

It is now an automatic test, `apps/web/e2e/real-api.spec.ts`, and `api-integration.yml` runs it against the real API.

**Found, not fixed:** the notices "Conexión recuperada" and "Te superaron" share one place, so the last one replaces the other. The bid panel always keeps "Te superaron con $70", so the buyer does not lose that information.
