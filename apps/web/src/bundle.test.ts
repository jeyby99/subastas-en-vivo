// @vitest-environment node
import { resolve } from 'node:path';
import { build } from 'vite';
import { describe, expect, it } from 'vitest';

// GPW-160, criterion 5: these libraries are only in apps/ui-lab. Chakra UI and MUI write their styles
// while the page runs, which the policy of this app blocks (ADR-0004).
const onlyInTheLab = /node_modules\/(formik|@chakra-ui|@mui|@emotion)\//;

describe('the build of the web app', () => {
  it('contains no Formik, Chakra UI, MUI or Emotion', async () => {
    const root = resolve(__dirname, '..');
    const result = await build({ root, configFile: resolve(root, 'vite.config.ts'), logLevel: 'silent', build: { write: false } });
    const modules = [result]
      .flat()
      .flatMap((bundle) => ('output' in bundle ? bundle.output : []))
      .flatMap((file) => (file.type === 'chunk' ? file.moduleIds : []));

    expect(modules.some((id) => id.includes('node_modules/react-dom/'))).toBe(true); // it is the real list
    expect(modules.filter((id) => onlyInTheLab.test(id))).toEqual([]);
  }, 60_000);
});
