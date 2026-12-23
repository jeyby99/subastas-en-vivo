# apps/landing

Landing page of Live Auctions, built with **Astro** for the instructor's Astro group task (GPW-210 to GPW-213). The first version (GPW-7) read its content from the Strapi CMS in [`apps/cms`](../cms/); since GPW-212 the content lives in Markdown content collections, and since GPW-224 the featured auctions come from the Live Auctions API at build time. The site deploys as plain static files with no server or CMS running. `apps/cms` stays in the repository.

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
| `npm.cmd test` | Tests how the page reads the auctions API |

The public address goes in the `SITE_URL` environment variable of the hosting service (for example `https://live-auctions.pages.dev`). Astro uses it for the canonical URL, the Open Graph tags, `sitemap-index.xml` and `robots.txt`. Without it a build uses `http://localhost:4321`.

`AUCTIONS_API_URL` (optional) is the address of the Live Auctions API that the build reads. The default is the QA environment. The endpoint is public, so no token is needed.

## Project structure

```
apps/landing/
├── astro.config.mjs        Static output, site URL, React and sitemap integrations
├── public/                 Files copied as they are: og-image.png (1200 × 630)
└── src/
    ├── content.config.ts   The content collections, their loaders and their schemas
    ├── assets/             Screenshots of the app
    ├── content/
    │   ├── auctions/       Sample auctions, shown when the API has none to show
    │   ├── benefits/       One file per benefit, for buyers or for sellers
    │   ├── features/       One Markdown file per feature
    │   ├── sections/       Texts of the about, problem and value proposition sections
    │   ├── team/           One file per member: name, role, GitHub user
    │   └── technologies/   One file per technology and its layer
    ├── components/         Astro components and React islands (DemoAuction.tsx, AuctionExplorer.tsx)
    ├── lib/                auctions.ts: reads the auctions API; links.ts: public addresses
    ├── layouts/            BaseLayout.astro: <head>, SEO and Open Graph, global styles
    └── pages/              index.astro (/) and robots.txt.ts (/robots.txt)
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
