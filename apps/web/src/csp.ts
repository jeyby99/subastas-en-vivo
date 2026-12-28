/**
 * Content-Security-Policy of the built app, as a <meta> tag (ADR-0004, GPW-126).
 *
 * The browser gets the same policy as a header from Nginx (apps/web/nginx.conf, GPW-122). The Android
 * (Capacitor) and desktop (Electron) apps load the build from their own files, with no Nginx in front,
 * so without this tag they would run with no policy at all. The session token lives in localStorage,
 * and this policy is what keeps injected scripts from reading it.
 *
 * Differences with the header, both forced by the meta tag or by the apps:
 * - `connect-src` also allows the API Gateway address that the apps call (VITE_API_BASE_URL), with
 *   `wss:` for STOMP. In the browser the header still limits it to 'self' and Sentry.
 * - `frame-ancestors` is left out: browsers ignore it in a meta tag.
 *
 * Both allow `'wasm-unsafe-eval'` in `script-src`: the photo codecs are WebAssembly (GPW-155). `eval` stays
 * blocked.
 *
 * Both allow `https://*.sentry.io` in `connect-src`: the error reports of GPW-142 go there.
 */
/** Where the Sentry SDK sends the error reports (GPW-142); any region and organisation of sentry.io. */
const SENTRY_INGEST = 'https://*.sentry.io';

export function appContentSecurityPolicy(apiBaseUrl?: string): string {
  const connect = ["'self'", SENTRY_INGEST];
  if (apiBaseUrl) {
    const api = new URL(apiBaseUrl);
    connect.push(api.origin, `${api.protocol === 'https:' ? 'wss:' : 'ws:'}//${api.host}`);
  }
  return [
    "default-src 'self'",
    "script-src 'self' 'wasm-unsafe-eval'",
    "style-src 'self'",
    "font-src 'self'",
    "img-src 'self' data:",
    `connect-src ${connect.join(' ')}`,
    "manifest-src 'self'",
    "worker-src 'self'",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
  ].join('; ');
}
