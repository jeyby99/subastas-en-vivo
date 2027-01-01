// @vitest-environment node
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, resolve } from 'node:path';
import { compile } from 'tailwindcss';
import { describe, expect, it } from 'vitest';

const require = createRequire(import.meta.url);

/** The CSS that tailwind.css gives for these classes, as the build would write it (GPW-160). */
async function cssFor(classes: string[]): Promise<string> {
  const entry = resolve(__dirname, 'tailwind.css');
  const compiler = await compile(readFileSync(entry, 'utf8'), {
    base: __dirname,
    loadStylesheet: async (id, base) => {
      const path = require.resolve(id, { paths: [base] });
      return { path, base: dirname(path), content: readFileSync(path, 'utf8') };
    },
  });
  return compiler.build(classes);
}

describe('tailwind.css', () => {
  it.each([
    ['bg-page', 'background-color: var(--color-bg-page)'],
    ['bg-surface', 'background-color: var(--color-bg-surface)'],
    ['bg-subtle', 'background-color: var(--color-bg-subtle)'],
    ['text-ink', 'color: var(--color-text-primary)'],
    ['text-ink-soft', 'color: var(--color-text-secondary)'],
    ['text-link', 'color: var(--color-text-link)'],
    ['border-line', 'border-color: var(--color-border-default)'],
    ['bg-action', 'background-color: var(--color-action-primary)'],
    ['bg-action-hover', 'background-color: var(--color-action-primary-hover)'],
    ['text-success', 'color: var(--color-status-success-text)'],
    ['text-danger', 'color: var(--color-status-danger-text)'],
    ['p-1', 'padding: var(--space-1)'],
    ['p-4', 'padding: var(--space-4)'],
    ['p-12', 'padding: var(--space-12)'],
  ])('%s reads the design token', async (name, declaration) => {
    expect(await cssFor([name])).toContain(declaration);
  });

  it('has no "primary" name, because ink and action are two different tokens', async () => {
    expect(await cssFor(['text-primary', 'bg-primary'])).not.toMatch(/\.(text|bg)-primary/);
  });

  it('has only the colours of the design tokens, not the palette of Tailwind', async () => {
    expect(await cssFor(['bg-red-500', 'text-slate-700'])).not.toMatch(/\.(bg-red-500|text-slate-700)/);
  });

  it('leaves out the reset of Tailwind (preflight), which would change the screens', async () => {
    expect(await cssFor([])).not.toContain('box-sizing');
  });

  it('writes no utility with the name of a class of app.css, which would change a screen', async () => {
    const appCss = readFileSync(resolve(__dirname, 'app.css'), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
    const own = [...new Set([...appCss.matchAll(/\.([a-z][\w-]*)/gi)].map((match) => match[1]))];

    expect(await cssFor(own)).toBe(await cssFor([]));
  });
});
