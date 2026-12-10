import { describe, expect, it } from 'vitest';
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

  it('lets the Android and desktop apps reach the API Gateway over https and wss', () => {
    const policy = directives(appContentSecurityPolicy('https://abc123.execute-api.us-east-1.amazonaws.com/qa'));

    expect(policy.get('connect-src')).toBe(
      "'self' https://*.sentry.io https://abc123.execute-api.us-east-1.amazonaws.com wss://abc123.execute-api.us-east-1.amazonaws.com",
    );
    expect(policy.get('script-src')).toBe("'self'");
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
