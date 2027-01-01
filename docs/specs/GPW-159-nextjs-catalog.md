# GPW-159 — Public catalogue with Next.js

| Field | Value |
|---|---|
| Status | Draft |
| Owner | Julián Guevara |
| Reviewer | To be named by the Product Owner |
| Approved by (Product Owner) and date | |
| Jira | GPW-159 (US-50), epic GPW-144 |
| Requirements | Optional course requirement (SSR, SSG, ISR and CSR with Next.js), Research Task Unit 2 |

## Context

The web app builds its pages in the browser. On 2026-12-31, the HTML of `/subastas` in QA had no auctions, and `/robots.txt` and `/sitemap.xml` answered that same page. A search engine must run our JavaScript to see an auction, and a link shared in a chat has no title or price.

[ADR-0001](../architecture/adr/0001-web-app-react-vite.md) accepted this, until the product needs public auction pages that can be shared. This story adds them. The auction room stays in `apps/web`.

Speed is not the main gain: the catalogue already has 98 on mobile in [PageSpeed](../release/2026-12-29-pagespeed.md). It also has 100 in SEO, because that score does not check if the auctions are in the HTML.

## What we tried first

On 2026-12-31, a small app with Next.js 16.5.3, React 19.3.1 and Node 24.22.1 on Windows, with the policy that QA sends today, the 24 auctions of QA and 20 invented ones:

| Check | Result |
|---|---|
| App Router | **Does not work with our policy.** The browser blocks its inline scripts (8 in the list, 3 in the detail), and React never starts |
| Pages Router, normal build (Turbopack) | **The same**, with only one inline script |
| Pages Router, `next build --webpack` | **Works**, without inline scripts. The filters and the price answer |
| ISR after its time has passed | The next visitor still gets the old price. With `expireTime`, a page older than that limit is made again first |
| API stopped | The ISR page answers until `expireTime`. The SSR page answers `500` |
| Build without an API, as in our Dockerfile | Works if the list is made on the first visit (`fallback: 'blocking'`) |
| Memory | 86 MiB at rest, 168 MiB after 6,000 requests, 20 at a time |
| JavaScript, compressed | 110 KiB, without our design or STOMP. The main file of the web app has 135 KiB |

The price was updated with a request every 2 seconds. Not tried: STOMP in these pages, Linux and Docker, the real memory of QA, and nonces, which [turn ISR off](https://nextjs.org/docs/pages/guides/content-security-policy).

## Domain model (DDD)

- **Bounded context:** Catalog, only to read.
- **Invariants:** the API decides the price and the state. These pages never accept a bid: that happens only in the room.
- **Domain events:** the detail listens to the price and the status of one auction.

## Acceptance criteria

1. **Given** a browser without JavaScript, **when** it opens `/catalogo`, **then** the HTML has the open auctions with title, price and link, and the time of those prices.
2. **Given** the list, **when** a visitor picks a category or types a word, **then** it changes without a request, and the address keeps the filter.
3. **Given** `/catalogo/{id}`, **then** the HTML has the title, description, photo, closing time and the price of that moment, and the data for shared links. An unknown auction answers `404`.
4. **Given** an open detail, **when** somebody bids, **then** the new price appears within 2 seconds, and an older `version` never replaces a newer one. **Given** the list, **when** it opens, **then** the browser updates its prices with one request.
5. **Given** the API stopped, **then** the list shows its last prices for up to one hour, and the detail answers `503` with a button to try again. **Given** the catalogue stopped, **then** Nginx sends the visitor to the same page of the web app.
6. **Given** the new pages, **then** the Content-Security-Policy does not change, and the browser reports no violation.
7. **Given** the HTML of any page, **then** it has no name or id of a seller, a bidder or a winner.
8. **Given** PROD, **then** `robots.txt` and the sitemap list `/catalogo` and the open auctions. **Given** QA, **then** every page says `noindex`.
9. **Given** the Android and desktop apps, **then** their files do not change.
10. **Given** PageSpeed on mobile, **then** both pages have 90 or more in the four categories.

## Design

| Page | How | Why |
|---|---|---|
| `/catalogo` | ISR: 60 seconds, `expireTime` of 1 hour | It is the same for everybody, and one request a minute to the API serves all the visitors |
| Its filters and search | CSR | They depend on the visitor, and the data is already in the page |
| `/catalogo/{id}` | SSR, without cache | The price and the state must be the ones of the moment |
| The price of an open detail | CSR, over STOMP | The HTML cannot change after it is sent |
| `404` and error pages | SSG | They never change |
| Room, account and selling | `apps/web`, as today | They are live or private |

**Security.** The session token is in `localStorage` of this same origin, so accepting inline scripts here would weaken the whole app ([ADR-0004](../architecture/adr/0004-session-token-storage.md)). So we use the Pages Router with webpack, and a test fails if a build has an inline script. The Pages Router was also [not affected](https://nextjs.org/blog/CVE-2025-66478) by the critical flaw of Server Components of 2025.

**Beside the web app and the landing**

- A new app, `apps/catalog`, and Nginx sends it everything under `/catalogo`, on the same origin. Its button "Entrar a la sala" opens `/subastas/{id}`.
- **One catalogue in the code:** the card, the formats, the result texts, the tokens and the STOMP client go to `packages/web-core`, the package of [GPW-145](GPW-145-seller-microfrontend.md). The story that is built first creates it.
- **One catalogue for search engines:** Nginx adds `X-Robots-Tag: noindex` to `apps/web`. Its SEO score goes down, and from then on we measure `/catalogo`.
- `/subastas` stays, because the Android and desktop apps carry it inside. `apps/web` has no link to `/catalogo`, which does not exist in them.
- The landing keeps its six auctions, and its button opens `/catalogo`.

**Where it runs**

| Option | Cost | Decision |
|---|---|---|
| One more container in the Beanstalk bundle, limit 256 MiB | USD 0. The limits go from 832 to 1,088 MiB, of 2 GiB | **Chosen**, off by default |
| Its own `t3.small` | About USD 0.65 a day for each environment | Only if the memory is not enough |
| Vercel or Cloudflare | Free plans, not tried | Another account and domain, and the API would count all the visitors as one |
| Static export | USD 0 | It has no SSR or ISR |

## Plan

- **No change in the API.** It counts 100 reads a minute for each address (GPW-226), so the server of Next.js passes the address of the visitor in `X-Forwarded-For`.
- **Photos** use a normal `<img>`, only from our own site, as the policy asks.
- **`CATALOG_INDEXABLE`** is `false` by default, and only PROD sets it. Nginx takes `/robots.txt` from the catalogue.
- **An ADR** with the next free number keeps ADR-0001 for the room.
- **Indexing** is measured with the HTML without JavaScript and the preview of a shared link. In PROD, Google Search Console says which pages are indexed. That takes days and does not depend on us, so it is not a criterion.

**Risks**

| Risk | What reduces it |
|---|---|
| QA has less free memory than we think | Read its real use before part 5, and measure the container on Linux. Above 80 % in use, we stop and decide again |
| Cloudflare may block search engines: it answers `403` to PageSpeed on the course domains | Ask the instructor before PROD. We measure at the CloudFront address, where part 6 adds the path |
| Next.js removes the webpack build | The version is fixed, and the test of inline scripts stops the update |
| With two instances, the API sees the address of Cloudflare, and each instance has its own copy of the list | GPW-200 must solve the address first. The copies differ by a minute, until the browser updates them |

## Tasks

| Part | Work | Hours |
|---|---|---|
| 1 | ADR, and the shared package without changes on screen | 5 |
| 2 | The list: ISR, filters and its update in the browser | 5 |
| 3 | The detail: SSR, errors, data for shared links and the price over STOMP | 7 |
| 4 | `robots.txt`, sitemap and `noindex` | 2 |
| 5 | Image, Nginx, bundle, local stack and CI jobs | 6 |
| 6 | CloudFront, measures in QA, the button of the landing and the documents | 3 |

28 hours in total. Each part is one pull request or more, with at most 400 lines.

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 3, 7 | Read the HTML with `curl`, and look for the auction and for every personal field | Integration |
| 2, 4 | Filter the list, and bid from another session. An event with an older `version` changes nothing | E2E, unit |
| 5 | Stop the API, and then the catalogue | Integration |
| 6 | The browser tests that fail on a violation, and a count of inline scripts in the build | E2E, CI |
| 8 | The answers with `CATALOG_INDEXABLE` on and off | Integration |
| 9 | Look for `/catalogo` in the files of the APK and the Windows app, and open both | CI, manual |
| 10 | PageSpeed, with the report in `docs/release` | Manual |

## Out of scope

- Bidding, signing in or publishing from the new pages.
- Moving `apps/web` or the landing to Next.js.
- The App Router and Server Components.

## Questions for the Product Owner

1. **When?** We propose after the beta that closes on 2027-01-04, as GPW-145, GPW-160 and GPW-161. If the course asks for it before, parts 2 and 3 only, on our computers.
2. **Do you accept `/catalogo` beside `/subastas`?** We propose that `/` still opens the web app, so nobody who installed it sees a change.
3. **Is only PROD indexed?** We propose yes, because QA has test auctions. A closed auction keeps its page, leaves the sitemap and says `noindex`.
4. **Can these pages show only the city of the seller, and not the name?** We propose yes, because a search engine keeps what it reads.
5. **Is a version without Server Components enough for the course?** The story asks for SSR, SSG/ISR and CSR, and they are all here.
