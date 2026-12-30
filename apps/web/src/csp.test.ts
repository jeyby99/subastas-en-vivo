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

/** The Nginx header is the same in every environment, so it allows any API Gateway of our region (GPW-205). */
const ANY_GATEWAY = 'https://*.execute-api.us-east-1.amazonaws.com';

function withoutGateway(policy: Map<string, string>): Map<string, string> {
  return policy.set('connect-src', policy.get('connect-src')!.replace(` ${ANY_GATEWAY}`, ''));
}

describe('appContentSecurityPolicy', () => {
  it('matches the Nginx header, except frame-ancestors and the API Gateway, which only some builds have', () => {
    const header = withoutGateway(nginxPolicy());
    header.delete('frame-ancestors');

    expect(directives(appContentSecurityPolicy())).toEqual(header);
  });

  it('matches the policy of CloudFront, where the page calls its own origin (GPW-205)', () => {
    const file = resolve(__dirname, '../../../infra/aws/cloudfront/security-headers.json');
    const cloudFront = JSON.parse(readFileSync(file, 'utf8')).SecurityHeadersConfig.ContentSecurityPolicy;

    expect(directives(cloudFront.ContentSecurityPolicy)).toEqual(withoutGateway(nginxPolicy()));
  });

  it('allows WebAssembly for the photos, but not eval or inline scripts (GPW-155)', () => {
    expect(nginxPolicy().get('script-src')).toBe(`'self' 'wasm-unsafe-eval' ${STRIPE_JS}`);
  });

  it('lets the browser reach only the API Gateway of its environment, without WebSockets (GPW-205)', () => {
    const policy = directives(appContentSecurityPolicy({ web: 'https://abc123.execute-api.us-east-1.amazonaws.com/qa' }));

    expect(policy.get('connect-src')).toBe(
      "'self' https://*.sentry.io https://api.stripe.com https://abc123.execute-api.us-east-1.amazonaws.com",
    );
  });

  it('lets the apps reach the API Gateway over https and the domain over wss (GPW-205)', () => {
    const app = 'https://abc123.execute-api.us-east-1.amazonaws.com/qa';
    const policy = directives(appContentSecurityPolicy({ app, ws: 'https://qa.example' }));

    expect(policy.get('connect-src')).toBe(
      "'self' https://*.sentry.io https://api.stripe.com https://abc123.execute-api.us-east-1.amazonaws.com wss://qa.example",
    );
  });

  it('lets the Android and desktop apps use one address for both when there is no other', () => {
    const policy = directives(appContentSecurityPolicy({ app: 'https://abc123.execute-api.us-east-1.amazonaws.com/qa' }));

    expect(policy.get('connect-src')).toBe(
      "'self' https://*.sentry.io https://api.stripe.com https://abc123.execute-api.us-east-1.amazonaws.com wss://abc123.execute-api.us-east-1.amazonaws.com",
    );
    expect(policy.get('script-src')).toBe(`'self' 'wasm-unsafe-eval' ${STRIPE_JS}`);
  });

  it('uses ws for a plain http API address, as in the local Android build', () => {
    expect(directives(appContentSecurityPolicy({ app: 'http://10.0.2.2:8081' })).get('connect-src')).toBe(
      "'self' https://*.sentry.io https://api.stripe.com http://10.0.2.2:8081 ws://10.0.2.2:8081",
    );
  });

  it('lets the error reports reach Sentry, and the card reach Stripe, and nothing else outside the app (GPW-142, GPW-66)', () => {
    expect(directives(appContentSecurityPolicy()).get('connect-src')).toBe("'self' https://*.sentry.io https://api.stripe.com");
    expect(nginxPolicy().get('connect-src')).toBe(`'self' https://*.sentry.io https://api.stripe.com ${ANY_GATEWAY}`);
  });

  it('shows frames of Stripe only (GPW-66)', () => {
    expect(nginxPolicy().get('frame-src')).toBe(`${STRIPE_JS} https://hooks.stripe.com`);
  });
});
