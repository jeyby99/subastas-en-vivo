import { afterEach, describe, expect, it, vi } from 'vitest';
import { isQa, markedTitle, versionLabel } from './version';

describe('versionLabel (GPW-197)', () => {
  afterEach(() => vi.unstubAllEnvs());

  it.each(['1.1.0', '1.1.0-qa.300', '1.1.0-dev.12', '10.20.30'])('shows the release version %s', (version) => {
    expect(versionLabel(version)).toBe(`Versión ${version}`);
  });

  it.each(['', ' ', 'latest', '1.1', '1.1.0.4', 'v1.1.0', '01.1.0', '1.1.0-beta.1', '1.1.0\n', '<b>1.1.0</b>'])(
    'says that %j is a development build',
    (value) => {
      expect(versionLabel(value)).toBe('Versión de desarrollo');
    },
  );

  it('reads the version that CI gives to the build', () => {
    vi.stubEnv('VITE_APP_VERSION', '1.1.0-qa.300');
    expect(versionLabel()).toBe('Versión 1.1.0-qa.300');
  });

  it('is a development build without that variable', () => {
    vi.stubEnv('VITE_APP_VERSION', undefined);
    expect(versionLabel()).toBe('Versión de desarrollo');
  });
});

describe('QA mark (GPW-218)', () => {
  afterEach(() => vi.unstubAllEnvs());

  it('marks a QA build, once', () => {
    expect(isQa('1.2.0-qa.509')).toBe(true);
    const title = markedTitle('Subastas en vivo', '1.2.0-qa.509');
    expect(title).toBe('[QA] Subastas en vivo');
    expect(markedTitle(title, '1.2.0-qa.509')).toBe(title);
  });

  it.each(['1.1.0', '1.2.0-dev.3', '', 'qa', '1.2.0-qa', '1.2.0-qa.x', 'v1.2.0-qa.1', '1.2.0-qa.1<b>'])(
    'does not mark %j',
    (version) => {
      expect(isQa(version)).toBe(false);
      expect(markedTitle('Subastas en vivo', version)).toBe('Subastas en vivo');
    },
  );

  it('reads the version of the build, and does not mark a local one', () => {
    vi.stubEnv('VITE_APP_VERSION', '1.2.0-qa.509');
    expect(isQa()).toBe(true);
    vi.stubEnv('VITE_APP_VERSION', undefined);
    expect(isQa()).toBe(false);
  });
});
