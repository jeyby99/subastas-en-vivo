import { defineCollection } from 'astro:content';
import { glob } from 'astro/loaders';
import { z } from 'astro/zod';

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

export const collections = { features, team, technologies };
