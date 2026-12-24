// @ts-check
import { defineConfig } from 'astro/config';
import react from '@astrojs/react';
import sitemap from '@astrojs/sitemap';
import { AUCTIONS_API_URL } from './src/lib/auctions.ts';

// Static output: every page is plain HTML at build time. Only components hydrated with a client:*
// directive (the React islands) send JavaScript to the browser.
export default defineConfig({
  output: 'static',
  // Public URL of the deployed site, used for canonical URLs, Open Graph and the sitemap.
  // The hosting service sets SITE_URL; the fallback only serves local builds.
  site: process.env.SITE_URL ?? 'http://localhost:4321',
  // Lets Astro download and optimize the auction photos of our own site at build time.
  image: { remotePatterns: [{ hostname: new URL(AUCTIONS_API_URL).hostname }] },
  integrations: [react(), sitemap()],
  server: { host: '127.0.0.1', port: 4321 },
});
