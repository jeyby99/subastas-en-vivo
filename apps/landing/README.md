# apps/landing

Landing page of Live Auctions, built with **Astro** for the instructor's Astro group task (GPW-210 to GPW-213). The first version (GPW-7) read its content from the Strapi CMS in [`apps/cms`](../cms/); since GPW-212 the content lives in Markdown content collections, and since GPW-224 the featured auctions come from the Live Auctions API at build time. The informational pages under `/info/` can come from Strapi again (GPW-69). The site deploys as plain static files with no server or CMS running.

**Public address:** https://live-auctions.pages.dev

## Run locally

You need Node.js 22.23 or later (the team uses Node 24).

```powershell
cd apps/landing
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:4321.

| Command | What it does |
|---|---|
| `npm.cmd run build` | Generates the static site in `dist/` |
| `npm.cmd run preview` | Serves the generated `dist/` folder |
| `npm.cmd run check` | Type-checks the `.astro`, `.ts` and `.tsx` files |
| `npm.cmd test` | Tests how the page reads the auctions API, and builds the site twice to check the HTML of the info pages |

The public address goes in the `SITE_URL` environment variable of the hosting service. Astro uses it for the canonical URL, the Open Graph tags, `sitemap-index.xml` and `robots.txt`. Without it a build uses `http://localhost:4321`.

`AUCTIONS_API_URL` (optional) is the address of the Live Auctions API that the build reads. The default is the QA environment, `https://grupo2qa.programacionwebuce.net`. The endpoint is public, so no token is needed.

`CMS_URL` (optional) is the address of the Strapi CMS with the informational pages, for example `http://127.0.0.1:1337`. Without it, as in Cloudflare Pages today, the build uses the sample pages.

## Informational pages

`/info/` lists the pages and `/info/<slug>/` shows each one (GPW-69, [spec](../../docs/specs/GPW-69-info-pages.md)). To see an edit of the CMS, start [`apps/cms`](../cms/), publish the page there and build again:

```powershell
$env:CMS_URL = 'http://127.0.0.1:1337'
npm.cmd run build
```

If the CMS does not answer, has no published pages or sends a wrong one, the build still finishes and uses `src/content/info-pages.json`. Strapi loads the same file the first time it starts. The texts are plain: HTML from the CMS is shown as text.

A rule may be in these pages only if the product already applies it. When a task changes a rule, change the page too.

## Deployment

The site is on **Cloudflare Pages**, connected to this GitHub repository. Each commit on `dev` starts a build and publishes the result, so nobody uploads files by hand.

| Setting | Value |
|---|---|
| Production branch | `dev` |
| Framework preset | Astro |
| Build command | `npm run build` |
| Build output directory | `dist` |
| Root directory | `apps/landing` |
| `SITE_URL` | `https://live-auctions.pages.dev` |
| `NODE_VERSION` | `22.23.4` |

To create the project again:

1. In Cloudflare, open **Workers & Pages**, create a **Pages** project and choose **Import an existing Git repository**.
2. Connect GitHub. The owner of the repository installs the *Cloudflare Workers and Pages* app and gives it access to `subastas-en-vivo` only.
3. Select the repository, enter the settings of the table and choose **Save and Deploy**.

Before that, the workflow [`landing.yml`](../../.github/workflows/landing.yml) installs, checks, tests and builds the page in every pull request that changes it. If you change `NODE_VERSION`, change it there too.

The build needs no token. If a build fails, the last published version stays online. New auctions appear in the next build: push a commit, or choose **Retry deployment** in Cloudflare.

## Lighthouse

Results of the public address on 22 December 2026, from [PageSpeed Insights](https://pagespeed.web.dev/analysis/https-live-auctions-pages-dev/avhwei53tr4cztai5xw2v4?hl=en&form_factor=mobile) (Lighthouse 13.9.0):

| Device | Performance | Accessibility | Best practices | SEO |
|---|---|---|---|---|
| Mobile | 100 | 100 | 100 | 100 |
| Desktop | 100 | 100 | 100 | 100 |

Run on our own computer, headless Chrome gave 75 in mobile performance, because it draws the page with the processor instead of the graphics card. With `--disable-gpu` it gave 100, like PageSpeed Insights.

## Project structure

```
apps/landing/
├── astro.config.mjs        Static output, site URL, React and sitemap integrations
├── public/                 Files copied as they are: og-image.png (1200 × 630)
└── src/
    ├── content.config.ts   The content collections, their loaders and their schemas
    ├── assets/             Screenshots of the app
    ├── content/
    │   ├── info-pages.json Sample informational pages, also loaded by apps/cms
    │   ├── auctions/       Sample auctions, shown when the API has none to show
    │   ├── benefits/       One file per benefit, for buyers or for sellers
    │   ├── features/       One Markdown file per feature
    │   ├── sections/       Texts of the about, problem and value proposition sections
    │   ├── team/           One file per member: name, role, GitHub user
    │   └── technologies/   One file per technology and its layer
    ├── components/         Astro components and React islands (DemoAuction.tsx, AuctionExplorer.tsx)
    ├── lib/                auctions.ts: reads the auctions API; infoPages.ts: reads the CMS; links.ts: public addresses
    ├── layouts/            BaseLayout.astro: <head>, SEO and Open Graph, global styles; InfoLayout.astro: info pages
    └── pages/              index.astro (/), info/ (/info/ and its pages) and robots.txt.ts (/robots.txt)
```

## Components

| Component | Props | Slot | Used in |
|---|---|---|---|
| `Header.astro` | None | No | Logo, name and menu |
| `Hero.astro` | `title`, `lead` | Buttons | First screen, with two screenshots |
| `Section.astro` | `id`, `title`, `intro`, `tone`, `stacked` | Content of the section | Every section below the hero |
| `Card.astro` | `title` | Text and links | Features and team |
| `ButtonLink.astro` | `href`, `variant` | Label | Hero and call to action |
| `Screenshot.astro` | `image`, `alt`, `sizes`, `caption`, `eager` | No | Hero and demo |
| `Demo.astro` | None | No | Two screenshots and the `DemoAuction` island |
| `FeaturedAuctions.astro` | None | No | Auctions and the `AuctionExplorer` island |
| `Footer.astro` | None | No | Project data, links and contact |

The colors and the font are the ones of the auction app (`apps/web/src/styles/tokens.css`). The screenshots show the web app in Spanish with its sample data (`VITE_API_MODE=mock`).

## Jamstack

| Part | In this page |
|---|---|
| **J**avaScript | Two React islands, downloaded only when they scroll into view |
| **A**PI | `GET /api/auctions` of Live Auctions, read once while the site builds |
| **M**arkup | HTML that Astro generates before anyone visits the page |

`src/lib/auctions.ts` reads the API and keeps up to six auctions, the newest first, whose photo is served by our own site. Sellers type the photo address, so other hosts are skipped. If the API does not answer, or has no auction with a photo, the build still finishes and the page shows the samples of `src/content/auctions/`. The visitor's browser never calls the API, so the published page keeps working when the API is down. New auctions appear in the next build.

## React and Astro together

`FeaturedAuctions.astro` runs at build time: it reads the auctions and converts the photos to WebP. It passes the result as props to `AuctionExplorer.tsx`, a React component that filters them by category in the browser:

```astro
<AuctionExplorer client:visible auctions={auctions} />
```

Astro does the work that is the same for every visitor, and React only what depends on what the visitor clicks.

## How it works

- **Static generation (SSG).** `astro build` runs the frontmatter of every page once and writes plain HTML. The browser gets no framework code for the static parts.
- **Content collections.** `src/content.config.ts` defines `sections`, `benefits`, `features`, `team`, `technologies` and `sampleAuctions` with a `glob` loader, and `liveAuctions` with a loader that calls the API. Each one has a Zod schema. A missing or wrong field fails the build. `index.astro` reads them with `getCollection` and sorts them by `order`.
- **React island.** `DemoAuction.tsx` is a React component with a countdown and a "place bid" button. The page renders it to HTML at build time and hydrates it with **`client:visible`**: its JavaScript (React and the component) is downloaded only when the demo scrolls into view, because it sits below the fold and nobody needs it before seeing it. `client:load` would send React with the first paint; `client:idle` would download it even if nobody scrolls. It is a demo: it calls no server and charges nothing.
- **SEO.** `BaseLayout.astro` sets the title, description, canonical URL, Open Graph and Twitter card tags, with absolute URLs built from `site`. `@astrojs/sitemap` writes `sitemap-index.xml`; `robots.txt` is generated from the same `site`.

Check that only the islands send JavaScript: after `npm.cmd run build`, the `.js` files in `dist/_astro/` are the islands, React and its runtime, and the browser downloads none of them until an island is visible.

## Photo credits

The photos of the sample auctions come from [Unsplash](https://unsplash.com), under the [Unsplash License](https://unsplash.com/license). The source of each one is in the [credits of the web app](../web/public/images/auctions/CREDITS.md).

## References

- Astro. (n.d.). *Islands architecture*. https://docs.astro.build/en/concepts/islands/
- Astro. (n.d.). *Content collections*. https://docs.astro.build/en/guides/content-collections/
- Astro. (n.d.). *@astrojs/react*. https://docs.astro.build/en/guides/integrations-guide/react/
- Astro. (n.d.). *@astrojs/sitemap*. https://docs.astro.build/en/guides/integrations-guide/sitemap/
