import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './App';
import { initMonitoring, monitoringRootOptions } from './monitoring';
import { startThemeSync } from './lib/theme';
import '@fontsource-variable/plus-jakarta-sans/wght.css';
import './styles/tokens.css';
import './styles/app.css';

// First, so errors while the app starts are reported too (GPW-142). Off when the build has no DSN.
const monitoring = initMonitoring();

if (import.meta.env.PROD && 'serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    void navigator.serviceWorker.register('/sw.js').catch((error: unknown) => {
      console.warn('Service worker registration failed.', error);
    });
  });
}

startThemeSync();

createRoot(document.getElementById('root')!, monitoringRootOptions(monitoring)).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
