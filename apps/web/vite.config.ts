import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// Local API started with infra/compose.local.yml (GPW-115). Set DEV_API_PROXY_TARGET to use another one.
// 127.0.0.1 and not "localhost": Docker publishes the API on IPv4 only.
const apiTarget = process.env.DEV_API_PROXY_TARGET ?? 'http://127.0.0.1:8081';

// Same paths as Nginx in the web image, so the app always calls its own origin.
// The Host header is kept (no changeOrigin), as Nginx does, so the API sees same-origin calls.
const proxy = {
  '/api': { target: apiTarget },
  '/ws': { target: apiTarget, ws: true },
};

export default defineConfig({
  plugins: [react()],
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
});
