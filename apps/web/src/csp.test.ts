import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import nginxConf from '../nginx.conf?raw';
import { appContentSecurityPolicy } from './csp';

const STRIPE_JS = 'https://js.stripe.com https://*.js.stripe.com';

function directives(policy: string): Map<string, string> {
  return new Map(
    policy
      .split(';')
      .map((part) => part.trim())
      .filter(Boolean)
      .map((part) => {
        const [name, ...values] = part.split(/\s+/);
        return [name, values.join(' ')] as const;
      }),
  );
}

/** The policy Nginx sends to the browser (GPW-122). */
function nginxPolicy(): Map<string, string> {
  const header = /add_header Content-Security-Policy "([^"]+)"/.exec(nginxConf);
  if (!header) throw new Error('nginx.conf has no Content-Security-Policy header');
  return directives(header[1]);
}

describe('appContentSecurityPolicy', () => {
  it('matches the Nginx header, except frame-ancestors, which a meta tag cannot set', () => {
    const header = nginxPolicy();
    header.delete('frame-ancestors');

    expect(directives(appContentSecurityPolicy())).toEqual(header);
  });

  it('matches the policy of CloudFront, which replaces the one of Nginx', () => {
    const file = resolve(__dirname, '../../../infra/aws/cloudfront/security-headers.json');
    const cloudFront = JSON.parse(readFileSync(file, 'utf8')).SecurityHeadersConfig.ContentSecurityPolicy;

    expect(directives(cloudFront.ContentSecurityPolicy)).toEqual(nginxPolicy());
  });

  it('allows WebAssembly for the photos, but not eval or inline scripts (GPW-155)', () => {
    expect(nginxPolicy().get('script-src')).toBe(`'self' 'wasm-unsafe-eval' ${STRIPE_JS}`);
  });

  it('lets the Android and desktop apps reach the API Gateway over https and wss', () => {
    const policy = directives(appContentSecurityPolicy('https://abc123.execute-api.us-east-1.amazonaws.com/qa'));

    expect(policy.get('connect-src')).toBe(
      "'self' https://*.sentry.io https://api.stripe.com https://abc123.execute-api.us-east-1.amazonaws.com wss://abc123.execute-api.us-east-1.amazonaws.com",
    );
    expect(policy.get('script-src')).toBe(`'self' 'wasm-unsafe-eval' ${STRIPE_JS}`);
  });

  it('uses ws for a plain http API address, as in the local Android build', () => {
    expect(directives(appContentSecurityPolicy('http://10.0.2.2:8081')).get('connect-src')).toBe(
      "'self' https://*.sentry.io https://api.stripe.com http://10.0.2.2:8081 ws://10.0.2.2:8081",
    );
  });

  it('lets the error reports reach Sentry, and the card reach Stripe, and nothing else outside the app (GPW-142, GPW-66)', () => {
    expect(directives(appContentSecurityPolicy()).get('connect-src')).toBe("'self' https://*.sentry.io https://api.stripe.com");
    expect(nginxPolicy().get('connect-src')).toBe("'self' https://*.sentry.io https://api.stripe.com");
  });

  it('shows frames of Stripe only (GPW-66)', () => {
    expect(nginxPolicy().get('frame-src')).toBe(`${STRIPE_JS} https://hooks.stripe.com`);
  });
});
