import axe from 'axe-core';
import { act, type ComponentType } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { messages } from './rules';
import { versions } from './versions';

// GPW-160, criteria 3 and 4: every version of the form has the same rules, and sends nothing wrong.

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

let root: Root | undefined;
let container: HTMLDivElement;

afterEach(() => {
  act(() => root?.unmount());
  container.remove();
});

async function show(Form: ComponentType) {
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () => root!.render(<Form />));
}

/** The field with this label, found as a person or a screen reader would. */
function field(label: string) {
  const inputs = [...container.querySelectorAll('input')];
  const found = inputs.find((input) => [...(input.labels ?? [])].some((item) => item.textContent?.trim().startsWith(label)));
  if (!found) throw new Error(`No field with the label "${label}"`);
  return found;
}

async function fill(values: Record<string, string>) {
  await act(async () => {
    for (const [label, value] of Object.entries(values)) {
      // Through the prototype setter, so React sees the change, as when a person types.
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(field(label), value);
      field(label).dispatchEvent(new Event('input', { bubbles: true }));
    }
  });
}

const acceptTerms = () => act(async () => field('Acepto los términos').click());

const submit = () =>
  act(async () => {
    container.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    await new Promise((done) => setTimeout(done, 20)); // Formik validates after the event.
  });

/** The text that the field points to with aria-describedby: what a screen reader says about it. */
function description(label: string) {
  const ids = field(label).getAttribute('aria-describedby')?.split(' ') ?? [];
  return ids.map((id) => document.getElementById(id)?.textContent ?? '').join(' ');
}

function expectErrors(errors: Record<string, string>) {
  for (const [label, message] of Object.entries(errors)) {
    expect(field(label).getAttribute('aria-invalid'), label).toBe('true');
    expect(description(label), label).toContain(message);
  }
}

const sent = () => container.querySelector('output')?.textContent ?? '';

const valid = {
  'Nombre completo': 'Ana Vera',
  'Correo electrónico': 'ana@example.com',
  Contraseña: 'a-long-password',
  'Repite la contraseña': 'a-long-password',
};

describe.each(versions)('%s', (_name, Form) => {
  it('shows the messages of the web app and sends nothing when the form is empty', async () => {
    await show(Form);
    await submit();

    await vi.waitFor(() =>
      expectErrors({
        'Nombre completo': messages.nameRequired,
        'Correo electrónico': messages.emailRequired,
        Contraseña: messages.passwordShort,
        'Acepto los términos': messages.terms,
      }),
    );
    expect(field('Ciudad').value).toBe('Quito');
    expect(sent()).toBe('');
  });

  it('shows the message of each rule and sends nothing with wrong data', async () => {
    await show(Form);
    await fill({ 'Nombre completo': ' A ', 'Correo electrónico': 'ana@', Ciudad: 'Q', Contraseña: 'short', 'Repite la contraseña': 'other' });
    await submit();

    await vi.waitFor(() =>
      expectErrors({
        'Nombre completo': messages.nameLength,
        'Correo electrónico': messages.emailFormat,
        Ciudad: messages.cityLength,
        Contraseña: messages.passwordShort,
        'Repite la contraseña': messages.confirm,
        'Acepto los términos': messages.terms,
      }),
    );
    expect(sent()).toBe('');
  });

  it('rejects a password longer than what BCrypt reads, and an empty repetition', async () => {
    await show(Form);
    await fill({ ...valid, Contraseña: 'á'.repeat(40), 'Repite la contraseña': '' });
    await acceptTerms();
    await submit();

    await vi.waitFor(() => expectErrors({ Contraseña: messages.passwordLong, 'Repite la contraseña': messages.confirm }));
    expect(sent()).toBe('');
  });

  it('shows what it would send with good data, without the password', async () => {
    await show(Form);
    await fill(valid);
    await acceptTerms();
    await submit();

    await vi.waitFor(() => expect(sent()).toContain('"email": "ana@example.com"'));
    expect(sent()).toContain('"city": "Quito"');
    expect(sent()).not.toContain('a-long-password');
  });

  it('has no accessibility violations, empty or with its errors on screen', async () => {
    await show(Form);
    // jsdom does not draw: the contrast is checked in a real browser (e2e/a11y.spec.ts).
    const check = async () => (await axe.run(container, { runOnly: ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'], rules: { 'color-contrast': { enabled: false } } })).violations.map((v) => v.id);

    expect(await check()).toEqual([]);
    await submit();
    await vi.waitFor(() => expectErrors({ 'Nombre completo': messages.nameRequired }));
    expect(await check()).toEqual([]);
  });
});
