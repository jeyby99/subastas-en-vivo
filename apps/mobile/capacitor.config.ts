import type { CapacitorConfig } from '@capacitor/cli';

// The Android app shows the build of apps/web, so screens and rules are the same on every device.
// Build the web app for the right environment first (npm run sync:qa or sync:prod).
//
// Local build (GPW-115, npm run sync:local): the app loads the Vite dev server running on the computer
// instead of its own files, so /api and /ws reach the local API through the Vite proxy.
// 10.0.2.2 is the computer as seen from the Android emulator; set LIVE_AUCTIONS_DEV_URL to change it.
// Only that build uses plain http, and only the "local" Gradle variant allows it (cleartext traffic).
const localDevUrl =
  process.env.npm_lifecycle_event === 'sync:local'
    ? (process.env.LIVE_AUCTIONS_DEV_URL ?? 'http://10.0.2.2:5173')
    : undefined;

const config: CapacitorConfig = {
  appId: 'com.liveauctions.mobile',
  appName: 'Subastas en vivo',
  webDir: '../web/dist',
  ...(localDevUrl ? { server: { url: localDevUrl, cleartext: true } } : {}),
  android: {
    // Plain http calls to the API are not allowed from the app.
    allowMixedContent: false,
  },
};

export default config;
