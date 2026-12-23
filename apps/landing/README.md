# apps/landing

Landing page of Live Auctions, built with **Astro** for the instructor's Astro group task (GPW-210 to GPW-213). The first version (GPW-7) read its content from the Strapi CMS in [`apps/cms`](../cms/); since GPW-212 the content lives in Markdown content collections, so the site builds and deploys as plain static files with no server or CMS running. `apps/cms` stays in the repository.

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

The public address goes in the `SITE_URL` environment variable of the hosting service (for example `https://live-auctions.pages.dev`). Astro uses it for the canonical URL, the Open Graph tags, `sitemap-index.xml` and `robots.txt`. Without it a build uses `http://localhost:4321`.

## Project structure

```
apps/landing/
├── astro.config.mjs        Static output, site URL, React and sitemap integrations
├── public/                 Files copied as they are: og-image.png (1200 × 630)
└── src/
    ├── content.config.ts   The three content collections and their schemas
    ├── content/
    │   ├── features/       One Markdown file per feature
    │   ├── team/           One file per member: name, role, GitHub user
    │   └── technologies/   One file per technology and its layer
    ├── components/         Astro components and React islands (DemoAuction.tsx)
    ├── layouts/            BaseLayout.astro: <head>, SEO and Open Graph, global styles
    └── pages/              index.astro (/) and robots.txt.ts (/robots.txt)
```

## How it works

- **Static generation (SSG).** `astro build` runs the frontmatter of every page once and writes plain HTML. The browser gets no framework code for the static parts.
- **Content collections.** `src/content.config.ts` defines `features`, `team` and `technologies` with a `glob` loader and a Zod schema. A missing or wrong field fails the build. `index.astro` reads them with `getCollection` and sorts them by `order`.
- **React island.** `DemoAuction.tsx` is a React component with a countdown and a "place bid" button. The page renders it to HTML at build time and hydrates it with **`client:visible`**: its JavaScript (React and the component) is downloaded only when the demo scrolls into view, because it sits below the fold and nobody needs it before seeing it. `client:load` would send React with the first paint; `client:idle` would download it even if nobody scrolls. It is a demo: it calls no server and charges nothing.
- **SEO.** `BaseLayout.astro` sets the title, description, canonical URL, Open Graph and Twitter card tags, with absolute URLs built from `site`. `@astrojs/sitemap` writes `sitemap-index.xml`; `robots.txt` is generated from the same `site`.

Check that only the island sends JavaScript: after `npm.cmd run build`, the files in `dist/_astro/` are the island, React and the island runtime, and `dist/index.html` loads none of them until the demo is visible.

## References

- Astro. (n.d.). *Islands architecture*. https://docs.astro.build/en/concepts/islands/
- Astro. (n.d.). *Content collections*. https://docs.astro.build/en/guides/content-collections/
- Astro. (n.d.). *@astrojs/react*. https://docs.astro.build/en/guides/integrations-guide/react/
- Astro. (n.d.). *@astrojs/sitemap*. https://docs.astro.build/en/guides/integrations-guide/sitemap/
