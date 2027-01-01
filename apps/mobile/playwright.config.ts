import { defineConfig } from '@playwright/test';

// The Android app on an emulator or on a phone connected with a cable (GPW-232). See README.md.
export default defineConfig({
  testDir: './e2e',
  outputDir: './test-results',
  workers: 1, // one phone
  timeout: 180_000,
  expect: { timeout: 20_000 },
  reporter: 'list',
});
