import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve as resolvePath } from 'node:path';
import { contrastRatio } from '../lib/contrast';

// Read from disk: Vitest turns CSS imports, `?raw` included, into empty strings.
const appCss = readFileSync(resolvePath(__dirname, 'app.css'), 'utf8');
const tokensCss = readFileSync(resolvePath(__dirname, 'tokens.css'), 'utf8');

/**
 * GPW-143: the styles use semantic tokens only, so a theme is just a set of values,
 * and every text color keeps WCAG 2.2 AA contrast on the backgrounds it is used on.
 */

/** Declarations (`--name: value`) of the first block that starts with `selector {`. */
function block(css: string, selector: string): Map<string, string> {
  const start = css.indexOf(`${selector} {`);
  if (start < 0) throw new Error(`No block ${selector}`);
  let depth = 0;
  let end = start;
  for (let i = css.indexOf('{', start); i < css.length; i++) {
    if (css[i] === '{') depth++;
    if (css[i] === '}' && --depth === 0) {
      end = i;
      break;
    }
  }
  const body = css.slice(css.indexOf('{', start) + 1, end);
  return new Map([...body.matchAll(/(--[a-z0-9-]+)\s*:\s*([^;]+);/g)].map((m) => [m[1], m[2].trim()]));
}

const light = block(tokensCss, ':root');
const darkChosen = block(tokensCss, "[data-theme='dark']");
const darkSystem = block(tokensCss, ':root:not([data-theme])');
const themes = { light, dark: new Map([...light, ...darkChosen]) };

/** The token named by `color: var(--x)` in the first rule for `selector` in app.css. */
function declaredColor(selector: string): string {
  const start = appCss.indexOf(`\n${selector} {`); // a rule of its own, not the end of a longer selector
  if (start < 0) throw new Error(`No rule ${selector} in app.css`);
  const body = appCss.slice(start, appCss.indexOf('}', start));
  const match = /(?:^|[\s;{])color:\s*var\((--[a-z0-9-]+)\)/.exec(body);
  if (!match) throw new Error(`No color token in ${selector}`);
  return match[1];
}

function resolve(theme: Map<string, string>, name: string): string {
  let value = theme.get(name);
  for (let i = 0; value?.startsWith('var(') && i < 10; i++) value = theme.get(value.slice(4, -1).trim());
  if (!value || !/^#[0-9a-f]{6}$/i.test(value)) throw new Error(`${name} is not a #rrggbb color: ${value}`);
  return value;
}

const pairs: Array<[string, string[], number]> = [
  ['--color-text-primary', ['--color-bg-page', '--color-bg-surface', '--color-bg-subtle', '--color-bg-input', '--color-accent-gold-subtle', '--color-action-primary-subtle'], 4.5],
  ['--color-text-secondary', ['--color-bg-page', '--color-bg-surface', '--color-bg-subtle'], 4.5],
  ['--color-text-link', ['--color-bg-page', '--color-bg-surface', '--color-action-primary-subtle'], 4.5],
  ['--color-status-success-text', ['--color-status-success-subtle', '--color-bg-surface'], 4.5],
  ['--color-status-danger-text', ['--color-status-danger-subtle', '--color-bg-surface', '--color-bg-page'], 4.5],
  ['--color-accent-gold-text', ['--color-accent-gold-subtle'], 4.5],
  ['--color-text-inverse', ['--color-bg-inverse', '--color-bg-inverse-raised', '--color-action-primary', '--color-action-primary-hover'], 4.5],
  ['--color-text-on-inverse-secondary', ['--color-bg-inverse', '--color-bg-inverse-raised'], 4.5],
  ['--color-text-on-inverse-muted', ['--color-bg-inverse'], 4.5],
  ['--color-status-danger-on-inverse', ['--color-bg-inverse'], 4.5],
  ['--color-accent-gold', ['--color-bg-inverse'], 4.5],
  ['--color-text-on-gold', ['--color-accent-gold'], 4.5],
  ['--color-qa-text', ['--color-qa-bg'], 4.5],
  ['--color-chip-selected-text', ['--color-chip-selected-bg'], 4.5],
  // The border of a field (WCAG 1.4.11): against the field and what is around it.
  ['--color-border-strong', ['--color-bg-input', '--color-bg-surface', '--color-bg-page', '--color-bg-inverse'], 3],
  ['--color-focus', ['--color-bg-page', '--color-bg-surface', '--color-bg-inverse'], 3],
];

describe('design tokens (GPW-143)', () => {
  it('measures contrast like WCAG', () => {
    expect(contrastRatio('#000000', '#ffffff')).toBe(21);
    expect(contrastRatio('#777777', '#ffffff')).toBeCloseTo(4.48, 2);
  });

  it('app.css uses no palette names', () => {
    expect(appCss.match(/var\(--(navy|slate|blue|gold|green|coral|white|ink)-?[0-9]*\)/g) ?? []).toEqual([]);
  });

  it('app.css has no hand-written colors', () => {
    expect(appCss.match(/#[0-9a-f]{3,8}\b|rgba?\(|hsla?\(/gi) ?? []).toEqual([]);
  });

  it('every token app.css uses is defined', () => {
    const used = new Set([...appCss.matchAll(/var\((--[a-z0-9-]+)\)/g)].map((m) => m[1]));
    expect([...used].filter((name) => !light.has(name))).toEqual([]);
  });

  it('the chosen dark theme and the system dark theme are the same', () => {
    expect(Object.fromEntries(darkSystem)).toEqual(Object.fromEntries(darkChosen));
  });

  // Text inside the navy bid panel sits on --color-bg-inverse, whatever token its general rule uses.
  const textInBidPanel = ['.bid-panel .field-error', '.bid-panel .label', '.bid-note', '.history time'];
  for (const [theme, values] of Object.entries(themes)) {
    it(`keeps the text of the bid panel readable in the ${theme} theme`, () => {
      const failures: string[] = [];
      for (const selector of textInBidPanel) {
        const color = declaredColor(selector);
        const ratio = contrastRatio(resolve(values, color), resolve(values, '--color-bg-inverse'));
        if (ratio < 4.5) failures.push(`${selector}: ${ratio.toFixed(2)}`);
      }
      expect(failures).toEqual([]);
    });
  }

  for (const [theme, values] of Object.entries(themes)) {
    it(`keeps text contrast in the ${theme} theme`, () => {
      const failures: string[] = [];
      for (const [text, backgrounds, minimum] of pairs) {
        for (const background of backgrounds) {
          const ratio = contrastRatio(resolve(values, text), resolve(values, background));
          if (ratio < minimum) failures.push(`${text} on ${background}: ${ratio.toFixed(2)} < ${minimum}`);
        }
      }
      expect(failures).toEqual([]);
    });
  }
});
