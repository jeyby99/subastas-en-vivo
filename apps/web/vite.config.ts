import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { loadEnv, type Plugin } from 'vite';
import { defineConfig } from 'vitest/config';
import { appContentSecurityPolicy, type BuildAddresses } from './src/csp';

// Local API started with infra/compose.local.yml (GPW-115). Set DEV_API_PROXY_TARGET to use another one.
// 127.0.0.1 and not "localhost": Docker publishes the API on IPv4 only.
const apiTarget = process.env.DEV_API_PROXY_TARGET ?? 'http://127.0.0.1:8081';

// Same paths as Nginx in the web image, so the app always calls its own origin.
// The Host header is kept (no changeOrigin), as Nginx does, so the API sees same-origin calls.
const proxy = {
  '/api': { target: apiTarget },
  '/ws': { target: apiTarget, ws: true },
};

/**
 * Adds the Content-Security-Policy as a <meta> tag to the built index.html, so the Android and desktop
 * apps, which have no Nginx in front, run with the same policy as the browser (ADR-0004).
 * Only on build: the dev server injects inline scripts for hot reload.
 */
function contentSecurityPolicy(addresses: BuildAddresses): Plugin {
  return {
    name: 'live-auctions-csp',
    apply: 'build',
    transformIndexHtml: () => [
      {
        tag: 'meta',
        attrs: { 'http-equiv': 'Content-Security-Policy', content: appContentSecurityPolicy(addresses) },
        injectTo: 'head-prepend',
      },
    ],
  };
}

/** The addresses this build was given (GPW-205). Each one is read again in src/api/index.ts. */
function buildAddresses(mode: string): BuildAddresses {
  const env = loadEnv(mode, process.cwd(), 'VITE_');
  return { app: env.VITE_API_BASE_URL, web: env.VITE_WEB_API_BASE_URL, ws: env.VITE_WS_BASE_URL };
}

export default defineConfig(({ mode }) => ({
  plugins: [react(), tailwindcss(), contentSecurityPolicy(buildAddresses(mode))],
  // Small fonts stay as files: the policy allows fonts from 'self' only, not data: (GPW-233).
  build: { assetsInlineLimit: (file) => (file.endsWith('.woff2') ? false : undefined) },
  // The photo codecs find their .wasm file next to their own code (GPW-155).
  worker: { format: 'es' },
  optimizeDeps: { exclude: ['@jsquash/jpeg', '@jsquash/png', '@jsquash/resize'] },
  server: { host: '127.0.0.1', port: 5173, proxy },
  preview: { host: '127.0.0.1', port: 4173, proxy },
  test: {
    environment: 'jsdom',
    // Playwright specs live in e2e/ and run in a real browser, not in Vitest.
    include: ['src/**/*.test.{ts,tsx}'],
    coverage: {
      provider: 'v8',
      include: ['src/**/*.{ts,tsx}'],
      exclude: ['src/**/*.test.{ts,tsx}'],
      reporter: ['text-summary', 'lcov'],
    },
  },
}));
