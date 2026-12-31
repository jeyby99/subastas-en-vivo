/**
 * Content-Security-Policy of the built app, as a <meta> tag (ADR-0004, GPW-126).
 *
 * The browser gets the same policy as a header from Nginx (apps/web/nginx.conf, GPW-122). The Android
 * (Capacitor) and desktop (Electron) apps load the build from their own files, with no Nginx in front,
 * so without this tag they would run with no policy at all. The session token lives in localStorage,
 * and this policy is what keeps injected scripts from reading it.
 *
 * Differences with the header, both forced by the meta tag or by the apps:
 * - `connect-src` names the addresses of this build (GPW-205): the API Gateway, and for the apps also the
 *   one of STOMP with `wss:`. The header of Nginx is the same file in every environment, so it allows any
 *   API Gateway of our region. The browser applies both, so the page reaches only its own one.
 * - `frame-ancestors` is left out: browsers ignore it in a meta tag.
 *
 * Both allow `'wasm-unsafe-eval'` in `script-src`: the photo codecs are WebAssembly (GPW-155). `eval` stays
 * blocked.
 *
 * Both allow `https://*.sentry.io` in `connect-src`: the error reports of GPW-142 go there.
 *
 * Both allow Stripe (GPW-66): the card is typed in a frame of Stripe, which our code cannot read, and
 * Stripe.js has to come from its own address. `hooks.stripe.com` is where a bank asks for confirmation.
 */
/** Where the Sentry SDK sends the error reports (GPW-142); any region and organisation of sentry.io. */
const SENTRY_INGEST = 'https://*.sentry.io';

/** Where Stripe.js and its frames come from (docs/specs/GPW-237-stripe-card.md). */
const STRIPE_JS = 'https://js.stripe.com https://*.js.stripe.com';

/** Addresses of one build. The web build sets only `web`; the Android and desktop ones, `app` and maybe `ws`. */
export interface BuildAddresses {
  /** VITE_API_BASE_URL */
  app?: string;
  /** VITE_WEB_API_BASE_URL */
  web?: string;
  /** VITE_WS_BASE_URL */
  ws?: string;
}

export function appContentSecurityPolicy({ app, web, ws }: BuildAddresses = {}): string {
  const connect = ["'self'", SENTRY_INGEST, 'https://api.stripe.com'];
  if (web) connect.push(new URL(web).origin);
  if (app) connect.push(new URL(app).origin);
  // Same rule as brokerUrl(): without an address for STOMP, the apps use the one of the API.
  const broker = ws || app;
  if (broker) {
    const { protocol, host } = new URL(broker);
    connect.push(`${protocol === 'https:' ? 'wss:' : 'ws:'}//${host}`);
  }
  return [
    "default-src 'self'",
    `script-src 'self' 'wasm-unsafe-eval' ${STRIPE_JS}`,
    "style-src 'self'",
    "font-src 'self'",
    "img-src 'self' data:",
    `connect-src ${connect.join(' ')}`,
    `frame-src ${STRIPE_JS} https://hooks.stripe.com`,
    "manifest-src 'self'",
    "worker-src 'self'",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
  ].join('; ');
}
