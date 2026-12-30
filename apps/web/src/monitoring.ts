/**
 * Error monitoring with Sentry (GPW-142, docs/specs/GPW-142-sentry.md).
 *
 * Off unless the build has VITE_SENTRY_DSN: local development, the tests and CI send nothing.
 * Nothing personal leaves the browser: dataCollection turns off every kind of personal data the SDK
 * collects (Sentry 11 replaced sendDefaultPii with it), and scrubEvent removes the request
 * headers, cookies and body, the user, and any e-mail address or token left in the texts.
 * No tracing and no session replay: they spend the free quota, and replay could record what people type.
 */
import * as Sentry from '@sentry/react';
import type { ErrorEvent } from '@sentry/react';
import type { RootOptions } from 'react-dom/client';

export interface MonitoringEnv {
  /** DSN of the Sentry project live-auctions-web; empty or missing turns monitoring off. */
  dsn: string | undefined;
  /** Vite mode of the build: "qa" or "production". */
  environment: string;
  /** Commit the build comes from. */
  release?: string;
}

const EMAIL = /[\w.+-]+@[\w-]+(?:\.[\w-]+)+/g;
const TOKEN = /eyJ[\w-]+\.[\w-]+\.[\w-]+/g;
/** The secret of a card registration or a payment (GPW-66). The id before it is not a secret. */
const STRIPE_SECRET = /\b((?:seti|pi)_[A-Za-z0-9]+)_secret_[\w-]+/g;

function buildEnv(): MonitoringEnv {
  return {
    dsn: import.meta.env.VITE_SENTRY_DSN,
    environment: import.meta.env.MODE,
    release: import.meta.env.VITE_RELEASE || undefined,
  };
}

/** Starts Sentry when the build has a DSN. Returns whether monitoring is on. */
export function initMonitoring(env: MonitoringEnv = buildEnv()): boolean {
  if (!env.dsn) return false;
  Sentry.init({
    dsn: env.dsn,
    environment: env.environment,
    ...(env.release ? { release: env.release } : {}),
    dataCollection: {
      userInfo: false,
      cookies: false,
      httpHeaders: false,
      httpBodies: [],
      urlQueryParams: false,
      stackFrameVariables: false,
    },
    // No sentry-trace or baggage headers on our own calls: the Android and desktop apps call the API
    // Gateway cross-origin, and CORS does not allow those headers.
    tracePropagationTargets: [],
    beforeSend: scrubEvent,
  });
  return true;
}

/** React 19 root options that report render errors to Sentry, or none when monitoring is off. */
export function monitoringRootOptions(enabled: boolean): Pick<RootOptions, 'onUncaughtError' | 'onCaughtError'> {
  if (!enabled) return {};
  const report = Sentry.reactErrorHandler((error) => console.error(error));
  return { onUncaughtError: report, onCaughtError: report };
}

function scrubText(text: string): string {
  return text.replace(EMAIL, '[email]').replace(TOKEN, '[token]').replace(STRIPE_SECRET, '$1_[secret]');
}

function scrubValue(value: unknown): unknown {
  if (typeof value === 'string') return scrubText(value);
  if (Array.isArray(value)) return value.map(scrubValue);
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, scrubValue(item)]));
  }
  return value;
}

/** Sentry beforeSend hook: drops what can identify a person before the event leaves the browser. */
export function scrubEvent(event: ErrorEvent): ErrorEvent {
  const { user: _user, request, ...rest } = event;
  const scrubbed = scrubValue(rest) as ErrorEvent;
  if (request) {
    const { headers: _headers, cookies: _cookies, data: _data, ...safeRequest } = request;
    scrubbed.request = scrubValue(safeRequest) as ErrorEvent['request'];
  }
  return scrubbed;
}
