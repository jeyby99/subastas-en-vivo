import { defineCollection } from 'astro:content';
import { glob } from 'astro/loaders';
import { z } from 'astro/zod';
import samplePages from './content/info-pages.json';
import { AUCTIONS_API_URL, fetchShowcase } from './lib/auctions';
import { CMS_URL, fetchInfoPages } from './lib/infoPages';

// Content collections: each Markdown file in src/content/<collection>/ is one entry. The schema checks
// the frontmatter at build time, so a missing or misspelled field fails the build instead of the page.

const features = defineCollection({
  loader: glob({ pattern: '*.md', base: './src/content/features' }),
  schema: z.object({
    title: z.string(),
    order: z.number().int(),
  }),
});

const team = defineCollection({
  loader: glob({ pattern: '*.md', base: './src/content/team' }),
  schema: z.object({
    name: z.string(),
    role: z.string(),
    github: z.string(),
    order: z.number().int(),
  }),
});

const technologies = defineCollection({
  loader: glob({ pattern: '*.md', base: './src/content/technologies' }),
  schema: z.object({
    name: z.string(),
    layer: z.enum(['Frontend', 'Backend', 'Mobile and desktop', 'Infrastructure']),
    order: z.number().int(),
  }),
});

const sections = defineCollection({
  loader: glob({ pattern: '*.md', base: './src/content/sections' }),
  schema: z.object({ title: z.string() }),
});

const benefits = defineCollection({
  loader: glob({ pattern: '*.md', base: './src/content/benefits' }),
  schema: z.object({
    title: z.string(),
    audience: z.enum(['Buyers', 'Sellers']),
    order: z.number().int(),
  }),
});

const auctionFields = { title: z.string(), category: z.string(), startingPrice: z.number() };

// The "API" of Jamstack: these entries come from the Live Auctions API at build time. If it does not
// answer, the collection stays empty, the build continues and the page shows `sampleAuctions`.
const liveAuctions = defineCollection({
  loader: {
    name: 'live-auctions-api',
    async load({ store, parseData, logger }) {
      store.clear();
      try {
        for (const { id, ...auction } of await fetchShowcase(AUCTIONS_API_URL)) {
          store.set({ id, data: await parseData({ id, data: auction }) });
        }
        logger.info(`${store.keys().length} auctions read from ${AUCTIONS_API_URL}`);
      } catch (error) {
        store.clear();
        logger.warn(`Using the sample auctions: ${error instanceof Error ? error.message : error}`);
      }
    },
  },
  schema: z.object({ ...auctionFields, imageUrl: z.url() }),
});

const sampleAuctions = defineCollection({
  loader: glob({ pattern: '*.md', base: './src/content/auctions' }),
  schema: ({ image }) => z.object({ ...auctionFields, photo: image() }),
});

// The informational pages of Strapi (GPW-69). Like the auctions, a CMS that does not answer, or answers
// with a wrong page, does not stop the build: the site shows the sample pages.
const infoPages = defineCollection({
  loader: {
    name: 'info-pages-cms',
    async load({ store, parseData, logger }) {
      const fill = async (pages: Record<string, unknown>[]) => {
        store.clear();
        for (const page of pages) {
          const id = String(page.slug);
          store.set({ id, data: await parseData({ id, data: page }) });
        }
      };
      if (!CMS_URL) return fill(samplePages);
      try {
        await fill(await fetchInfoPages(CMS_URL));
        logger.info(`${store.keys().length} info pages read from ${CMS_URL}`);
      } catch (error) {
        logger.warn(`Using the sample info pages: ${error instanceof Error ? error.message : error}`);
        await fill(samplePages);
      }
    },
  },
  schema: z.object({
    slug: z.string().regex(/^[a-z0-9-]+$/),
    title: z.string(),
    summary: z.string(),
    position: z.number().int(),
    sections: z.array(z.object({ heading: z.string(), body: z.string() })).min(1),
  }),
});

export const collections = { sections, benefits, features, team, technologies, liveAuctions, sampleAuctions, infoPages };
