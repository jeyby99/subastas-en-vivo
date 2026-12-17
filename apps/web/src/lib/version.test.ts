import { afterEach, describe, expect, it, vi } from 'vitest';
import { versionLabel } from './version';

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
