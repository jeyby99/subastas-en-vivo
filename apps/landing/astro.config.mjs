// @ts-check
import { defineConfig } from 'astro/config';

// Static output: every page is turned into plain HTML at build time.
export default defineConfig({
  output: 'static',
  server: { host: '127.0.0.1', port: 4321 },
});
