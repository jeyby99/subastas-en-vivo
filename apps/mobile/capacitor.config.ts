import type { CapacitorConfig } from '@capacitor/cli';

// The Android app shows the build of apps/web, so screens and rules are the same on every device.
// Build the web app for the right environment first (npm run sync:qa or sync:prod).
const config: CapacitorConfig = {
  appId: 'com.liveauctions.mobile',
  appName: 'Subastas en vivo',
  webDir: '../web/dist',
  android: {
    // Plain http calls to the API are not allowed from the app.
    allowMixedContent: false,
  },
};

export default config;
