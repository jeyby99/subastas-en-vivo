# apps/landing

Informational landing page for Live Auctions, built with **Astro** (Jamstack). Its content comes from the Strapi CMS in [`apps/cms`](../cms/) (GPW-8). Jira task: **GPW-7**.

## Run locally

You need Node.js 22.23 or later (the team uses Node 24) and two terminals. Start the CMS first, because the landing page reads from it.

**Terminal 1: CMS**

```powershell
cd apps/cms
npm.cmd ci
npm.cmd run setup
npm.cmd run develop
```

Wait for `Strapi started successfully`. The CMS answers on http://127.0.0.1:1337.

**Terminal 2: landing page**

```powershell
cd apps/landing
copy .env.example .env
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:4321.

Other commands:

| Command | What it does |
|---|---|
| `npm.cmd run build` | Generates the static site in `dist/` (the CMS must be running) |
| `npm.cmd run preview` | Serves the generated `dist/` folder |
| `npm.cmd run check` | Type-checks the `.astro` and `.ts` files |

## How the content reaches the page

```
Strapi (apps/cms)  --JSON over HTTP-->  Astro build (apps/landing)  --HTML-->  browser
```

1. Editors write and publish entries in the Strapi admin.
2. When Astro builds the page, `src/lib/cms.ts` calls the public REST endpoints:
   - `GET /api/landing-sections?sort=position:asc`
   - `GET /api/featured-auctions?sort=position:asc`
3. Astro turns the JSON into plain HTML. The browser receives a static page with **no JavaScript**, and it never talks to the CMS.

In `astro dev` the page is rendered on every request, so a published change shows up after a reload. For the static build, run `npm.cmd run build` again after publishing.

## Code tour

| File | Role |
|---|---|
| `src/lib/cms.ts` | Fetches a Strapi collection, checks the HTTP status and returns the `data` array with TypeScript types |
| `src/pages/index.astro` | The page. The frontmatter (between `---`) loads both collections in parallel; the template renders them |
| `src/layouts/BaseLayout.astro` | HTML shell (`<head>`, metadata) and global colors; pages fill it through `<slot />` |
| `src/env.d.ts` | Declares the `CMS_URL` variable for TypeScript |
| `astro.config.mjs` | Static output and the dev server address |
| `.env.example` | `CMS_URL`, the CMS base URL. Copy it to `.env` |

Astro syntax used here:

- **Frontmatter** (`---` block): server-side JavaScript/TypeScript. It runs at build time, so API calls stay out of the browser.
- **`{expression}`** in the template prints a value, for example `{hero.title}`.
- **`{list.map((item) => (<li>...</li>))}`** renders one element per entry.
- **`{condition && (<section>...</section>)}`** renders a block only when the condition is true.
- **`<style>`** in a `.astro` file is scoped to that component; `<style is:global>` applies to the whole page.

## Errors

If the CMS is not running, the build stops with a clear message: `The CMS is not reachable at http://127.0.0.1:1337`. Start `apps/cms` and run the command again.

## References

- Astro data fetching: https://docs.astro.build/en/guides/data-fetching/
- Astro environment variables: https://docs.astro.build/en/guides/environment-variables/
- Strapi 5 REST API: https://docs.strapi.io/cms/api/rest
