import { defineConfig, devices } from '@playwright/test';

// Runs on the last build of this app: `npm run build` first. CI does not run it.
export default defineConfig({
  testDir: './e2e',
  use: { baseURL: 'http://127.0.0.1:4174', ...devices['Desktop Chrome'] },
  webServer: { command: 'npm run preview', url: 'http://127.0.0.1:4174' },
});
