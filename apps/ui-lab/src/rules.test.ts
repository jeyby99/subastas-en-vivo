import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { ValidationError } from 'yup';
import { describe, expect, it } from 'vitest';
import { initialValues, messages, signUpSchema, type SignUpValues } from './rules';

/** The message of each field that the schema rejects. */
async function errors(values: Partial<SignUpValues>) {
  try {
    await signUpSchema.validate({ ...initialValues, ...values }, { abortEarly: false });
    return {};
  } catch (error) {
    return Object.fromEntries((error as ValidationError).inner.map((item) => [item.path, item.message]));
  }
}

describe('the rules of the sign-up form', () => {
  it('uses the messages of the web app, word for word', () => {
    const webForm = readFileSync(resolve(__dirname, '../../web/src/pages/Auth.tsx'), 'utf8');

    for (const message of Object.values(messages)) expect(webForm).toContain(message);
  });

  it('asks for the fields that are empty; the city starts filled', async () => {
    expect(await errors({})).toEqual({
      displayName: messages.nameRequired,
      email: messages.emailRequired,
      password: messages.passwordShort,
      terms: messages.terms,
    });
  });

  it('gives the message of each rule with wrong data', async () => {
    const wrong = { displayName: ' A ', email: 'ana@', city: 'Q', password: 'á'.repeat(40), confirm: '', terms: true };

    expect(await errors(wrong)).toEqual({
      displayName: messages.nameLength,
      email: messages.emailFormat,
      city: messages.cityLength,
      password: messages.passwordLong,
      confirm: messages.confirm,
    });
  });

  it('accepts good data', async () => {
    const good = { displayName: 'Ana Vera', email: 'ana@example.com', password: 'a-long-password', confirm: 'a-long-password', terms: true };

    expect(await errors(good)).toEqual({});
  });
});
