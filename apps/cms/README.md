# Jamstack CMS demo

GPW-8 uses a local Strapi 5 instance to serve editorial content for the Astro landing page. It keeps the content in SQLite or, on a server, in PostgreSQL (GPW-69).

## Run locally

Use Node.js 24 and npm. From the project directory, run:

```powershell
cd apps/cms
npm.cmd ci
npm.cmd run setup
npm.cmd run develop
```

Open http://127.0.0.1:1337/admin to create a local administrator and edit content. The first startup populates the sample content in SQLite.

## Use PostgreSQL

Strapi uses PostgreSQL when `DATABASE_HOST` is set, and SQLite without it. If one of the required settings is missing, it stops and says which one.

| Variable | Required | Default |
| --- | --- | --- |
| `DATABASE_HOST` | Yes | Empty: SQLite |
| `DATABASE_NAME`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | Yes | |
| `DATABASE_PORT` | No | `5432` |
| `DATABASE_SSL` | No | `false`. With `true`, the certificate of the server must be valid. With any other value, Strapi stops |

- **The password never goes in the repository.** On your computer, write these lines in `apps/cms/.env`, which Git ignores. On a server, its owner sets them.
- **Use a database only for the CMS**, not the one of the auctions: Strapi creates and changes its own tables.
- **With Amazon RDS, Node needs its certificates.** Node does not trust them by default, so `DATABASE_SSL=true` alone is rejected. Download the [RDS certificate bundle](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/UsingWithRDS.SSL.html) to the server, and start Strapi with `NODE_EXTRA_CA_CERTS=<path of the .pem file>`. Set it in the system or the service, not in `.env`: Node reads it before Strapi does.
- **The content of SQLite does not move.** The first start on an empty PostgreSQL writes the sample content again. There is no production content to move yet.
- The workflow `cms.yml` starts Strapi twice with a temporary PostgreSQL, and checks that the sample pages are in its tables only once.

There is no server for the CMS yet: the Product Owner left it for the next sprint ([spec](../../docs/specs/GPW-69-info-pages.md), decision 2).

## Content model

| Collection | Fields | REST endpoint |
| --- | --- | --- |
| Landing sections | `title`, `body`, `position` | `GET /api/landing-sections?sort=position:asc` |
| Featured auctions | `title`, `summary`, `position` | `GET /api/featured-auctions?sort=position:asc` |
| Info pages | `title`, `slug`, `summary`, `position`, `sections` (`heading` and `body`, plain text) | `GET /api/info-pages?sort=position:asc&populate=sections` |

Only published entries are returned by the public list endpoints. Edit and publish entries in the Strapi admin. Featured auctions are editorial previews for the demo.

The landing page reads only the info pages (GPW-69): see [its README](../landing/README.md#informational-pages). Their sample content is `apps/landing/src/content/info-pages.json`, so Strapi needs that folder next to it when it starts.

## Read the content from Astro

Set `CMS_URL=http://127.0.0.1:1337` in the Astro project's local `.env`. In an Astro page, fetch the content in the frontmatter:

```astro
---
const cmsUrl = import.meta.env.CMS_URL || 'http://127.0.0.1:1337'

async function readCollection(collection) {
  const url = new URL(`/api/${collection}?sort=position:asc`, cmsUrl)
  const response = await fetch(url)
  if (!response.ok) {
    throw new Error(`Could not load ${collection}: HTTP ${response.status}`)
  }
  const { data } = await response.json()
  return data
}

const [sections, auctions] = await Promise.all([
  readCollection('landing-sections'),
  readCollection('featured-auctions'),
])
---

{sections.map(({ title, body }) => <section><h2>{title}</h2><p>{body}</p></section>)}
<section>
  <h2>Featured auctions</h2>
  {auctions.map(({ title, summary }) => <article><h3>{title}</h3><p>{summary}</p></article>)}
</section>
```

Strapi stores the published content in its database and exposes it as JSON. Astro reads the JSON during development or the static build and renders it into HTML. Publish an edit in Strapi, then rebuild the static Astro site to see it in the generated output.

Reference: [Strapi 5 REST API](https://docs.strapi.io/cms/api/rest).
