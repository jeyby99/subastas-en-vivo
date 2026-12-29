import type { ErrorEvent } from '@sentry/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { initMonitoring, monitoringRootOptions, scrubEvent } from './monitoring';

const { init, reactErrorHandler, handler } = vi.hoisted(() => {
  const handler = vi.fn();
  return { init: vi.fn(), handler, reactErrorHandler: vi.fn(() => handler) };
});
vi.mock('@sentry/react', () => ({ init, reactErrorHandler }));

const DSN = 'https://public-key@o1.ingest.sentry.io/2';
const JWT = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2lnbmF0dXJl';

describe('initMonitoring', () => {
  afterEach(() => {
    init.mockClear();
    reactErrorHandler.mockClear();
  });

  it('does nothing without a DSN', () => {
    expect(initMonitoring({ dsn: undefined, environment: 'qa' })).toBe(false);
    expect(initMonitoring({ dsn: '', environment: 'qa' })).toBe(false);
    expect(init).not.toHaveBeenCalled();
  });

  it('starts Sentry with the environment, the release and no personal data', () => {
    expect(initMonitoring({ dsn: DSN, environment: 'qa', release: 'abc123' })).toBe(true);

    expect(init).toHaveBeenCalledOnce();
    const options = init.mock.calls[0][0];
    expect(options).toMatchObject({
      dsn: DSN,
      environment: 'qa',
      release: 'abc123',
      dataCollection: {
        userInfo: false,
        cookies: false,
        httpHeaders: false,
        httpBodies: [],
        urlQueryParams: false,
        stackFrameVariables: false,
      },
      tracePropagationTargets: [],
      beforeSend: scrubEvent,
    });
    expect(options).not.toHaveProperty('tracesSampleRate');
    expect(options).not.toHaveProperty('integrations');
  });

  it('leaves the release out when the build has none', () => {
    initMonitoring({ dsn: DSN, environment: 'production' });
    expect(init.mock.calls[0][0]).not.toHaveProperty('release');
  });
});

describe('monitoringRootOptions', () => {
  it('keeps the React defaults when monitoring is off', () => {
    expect(monitoringRootOptions(false)).toEqual({});
    expect(reactErrorHandler).not.toHaveBeenCalled();
  });

  it('sends the errors React catches and the ones it does not to Sentry', () => {
    const options = monitoringRootOptions(true);
    expect(options.onUncaughtError).toBe(handler);
    expect(options.onCaughtError).toBe(handler);
  });
});

describe('scrubEvent', () => {
  it('removes the request headers, cookies, body and the user', () => {
    const event = scrubEvent({
      type: undefined,
      request: {
        url: 'https://qa.example.com/auctions/1',
        headers: { Authorization: `Bearer ${JWT}` },
        cookies: { session: 'x' },
        data: { password: 'secret' },
      },
      user: { id: '7', email: 'ana@example.com', ip_address: '10.0.0.1' },
    } as ErrorEvent);

    expect(event.request).toEqual({ url: 'https://qa.example.com/auctions/1' });
    expect(event).not.toHaveProperty('user');
  });

  it('replaces e-mail addresses and tokens in the message, the exception and the breadcrumbs', () => {
    const event = scrubEvent({
      type: undefined,
      message: 'Sign-in failed for ana.perez@example.com',
      exception: { values: [{ type: 'Error', value: `Bad token ${JWT}` }] },
      breadcrumbs: [
        { message: 'user luis@mail.ec signed in', data: { url: `/api/me?token=${JWT}`, status: 200 } },
      ],
      extra: { note: ['contact: maria@uce.edu.ec'] },
    } as ErrorEvent);

    expect(event.message).toBe('Sign-in failed for [email]');
    expect(event.exception?.values?.[0].value).toBe('Bad token [token]');
    expect(event.breadcrumbs?.[0].message).toBe('user [email] signed in');
    expect(event.breadcrumbs?.[0].data).toEqual({ url: '/api/me?token=[token]', status: 200 });
    expect(event.extra).toEqual({ note: ['contact: [email]'] });
  });

  it('removes the client secret of Stripe and keeps the id (GPW-66)', () => {
    const event = scrubEvent({
      type: undefined,
      message: 'Failed seti_1AbC_secret_xYz9',
      breadcrumbs: [{ data: { url: 'https://api.stripe.com/v1/setup_intents/seti_1AbC?client_secret=seti_1AbC_secret_xYz9' } }],
    } as ErrorEvent);
    expect(event.message).toBe('Failed seti_1AbC_[secret]');
    expect(JSON.stringify(event)).not.toContain('xYz9');
  });

  it('keeps an event with nothing personal as it is', () => {
    const event = { type: undefined, message: 'Bid rejected: price too low', level: 'error' } as ErrorEvent;
    expect(scrubEvent(event)).toEqual(event);
  });
});
