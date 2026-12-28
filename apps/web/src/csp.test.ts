import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import nginxConf from '../nginx.conf?raw';
import { appContentSecurityPolicy } from './csp';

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

  it('allows WebAssembly for the photos, but not eval, inline scripts or other sites (GPW-155)', () => {
    expect(nginxPolicy().get('script-src')).toBe("'self' 'wasm-unsafe-eval'");
  });

  it('lets the Android and desktop apps reach the API Gateway over https and wss', () => {
    const policy = directives(appContentSecurityPolicy('https://abc123.execute-api.us-east-1.amazonaws.com/qa'));

    expect(policy.get('connect-src')).toBe(
      "'self' https://*.sentry.io https://abc123.execute-api.us-east-1.amazonaws.com wss://abc123.execute-api.us-east-1.amazonaws.com",
    );
    expect(policy.get('script-src')).toBe("'self' 'wasm-unsafe-eval'");
  });

  it('uses ws for a plain http API address, as in the local Android build', () => {
    expect(directives(appContentSecurityPolicy('http://10.0.2.2:8081')).get('connect-src')).toBe(
      "'self' https://*.sentry.io http://10.0.2.2:8081 ws://10.0.2.2:8081",
    );
  });

  it('lets the error reports reach Sentry and nothing else outside the app (GPW-142)', () => {
    expect(directives(appContentSecurityPolicy()).get('connect-src')).toBe("'self' https://*.sentry.io");
    expect(nginxPolicy().get('connect-src')).toBe("'self' https://*.sentry.io");
  });
});
