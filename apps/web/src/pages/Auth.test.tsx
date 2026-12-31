import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useSessionStore } from '../stores/session';
import { Login, SignUp } from './Auth';

const session = vi.hoisted(() => ({ login: vi.fn(), register: vi.fn() }));

vi.mock('../lib/session', () => ({ useSession: () => session }));
vi.mock('../api', () => ({
  isApiError: (value: unknown) => typeof value === 'object' && value !== null && 'code' in value,
  isDemo: false,
}));

let root: Root | undefined;
let container: HTMLDivElement;

async function show(page: 'login' | 'signup') {
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () =>
    root?.render(
      <QueryClientProvider client={new QueryClient()}><MemoryRouter initialEntries={[page === 'login' ? '/ingresar' : '/crear-cuenta']}>
        <Routes>
          <Route path="/ingresar" element={<Login />} />
          <Route path="/crear-cuenta" element={<SignUp />} />
          <Route path="/subastas" element={<h1>Subastas</h1>} />
        </Routes>
      </MemoryRouter></QueryClientProvider>,
    ),
  );
}

function input(name: string) {
  return container.querySelector<HTMLInputElement>(`input[name="${name}"]`)!;
}

async function fill(values: Record<string, string>) {
  await act(async () => {
    for (const [name, value] of Object.entries(values)) {
      // Through the prototype setter, so React sees the change, as when a person types.
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input(name), value);
      input(name).dispatchEvent(new Event('input', { bubbles: true }));
    }
  });
}

async function submit() {
  await act(async () => {
    container.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
  });
}

function fieldError(name: string) {
  return input(name).closest('label')?.querySelector('.field-error')?.textContent;
}

const validSignUp = {
  displayName: 'Ana Pérez',
  email: 'ana@correo.com',
  city: 'Quito',
  password: 'secreto123',
  confirm: 'secreto123',
};

async function acceptTerms() {
  await act(async () => input('terms').click());
}

beforeEach(() => {
  session.login.mockReset();
  session.register.mockReset();
});

afterEach(async () => {
  if (root) await act(async () => root?.unmount());
  root = undefined;
  container?.remove();
});

describe('Login after the session expired', () => {
  it('says why the person has to sign in again', async () => {
    useSessionStore.getState().setToken('jwt-1');
    useSessionStore.getState().expire('jwt-1');

    await show('login');

    expect(container.querySelector('[role="alert"]')?.textContent).toBe('Tu sesión expiró. Ingresa de nuevo.');
  });

  it('says nothing after a normal sign-out', async () => {
    useSessionStore.getState().setToken('jwt-1');
    useSessionStore.getState().clear();

    await show('login');

    expect(container.querySelector('[role="alert"]')).toBeNull();
  });
});

describe('Login', () => {
  it('signs in and goes back to the auctions', async () => {
    session.login.mockResolvedValue(undefined);
    await show('login');

    await fill({ email: 'ana@correo.com', password: 'secreto123' });
    await submit();

    expect(session.login).toHaveBeenCalledWith('ana@correo.com', 'secreto123');
    expect(container.querySelector('h1')?.textContent).toBe('Subastas');
  });

  it('shows a wrong password above the form, without saying which field is wrong', async () => {
    session.login.mockRejectedValue({ code: 'INVALID_CREDENTIALS', message: 'El correo o la contraseña no son correctos.' });
    await show('login');

    await fill({ email: 'ana@correo.com', password: 'equivocada' });
    await submit();

    expect(container.querySelector('[role="alert"]')?.textContent).toBe('El correo o la contraseña no son correctos.');
    expect(fieldError('email')).toBeUndefined();
  });

  it('shows the rate limit of the API above the form', async () => {
    session.login.mockRejectedValue({ code: 'TOO_MANY_ATTEMPTS', message: 'Demasiados intentos fallidos. Intenta de nuevo en 15 minutos.' });
    await show('login');

    await fill({ email: 'ana@correo.com', password: 'equivocada' });
    await submit();

    expect(container.querySelector('[role="alert"]')?.textContent).toContain('15 minutos');
  });

  it('shows a generic message when the API cannot be reached', async () => {
    session.login.mockRejectedValue(new TypeError('Failed to fetch'));
    await show('login');

    await fill({ email: 'ana@correo.com', password: 'secreto123' });
    await submit();

    expect(container.querySelector('[role="alert"]')?.textContent).toBe('No pudimos iniciar sesión.');
  });

  it('hides the demo accounts when the app runs against the API', async () => {
    await show('login');

    expect(container.querySelector('.demo-accounts')).toBeNull();
  });
});

describe('SignUp', () => {
  it('sends the card to the account when the app runs against the API, without a field that does nothing', async () => {
    await show('signup');
    expect(container.querySelector('.card-box')?.textContent).toContain('La registras después, en Cuenta.');
    expect(container.textContent).not.toMatch(/simulada|MM\/AA/);
  });

  it('sends the registration of the contract, without the confirmation or the terms', async () => {
    session.register.mockResolvedValue(undefined);
    await show('signup');

    await fill(validSignUp);
    await acceptTerms();
    await submit();

    expect(session.register).toHaveBeenCalledWith({ displayName: 'Ana Pérez', email: 'ana@correo.com', city: 'Quito', password: 'secreto123' });
  });

  it('shows a taken email on the email field', async () => {
    session.register.mockRejectedValue({ code: 'EMAIL_TAKEN', message: 'Ya existe una cuenta con ese correo.' });
    await show('signup');

    await fill(validSignUp);
    await acceptTerms();
    await submit();

    expect(fieldError('email')).toBe('Ya existe una cuenta con ese correo.');
    expect(input('email').getAttribute('aria-invalid')).toBe('true');
    expect(container.querySelector('[role="alert"]')).toBeNull();
  });

  it('shows a validation error of the API on the field named in params.field', async () => {
    session.register.mockRejectedValue({ code: 'VALIDATION_ERROR', message: 'Revisa los datos ingresados.', params: { field: 'city' } });
    await show('signup');

    await fill(validSignUp);
    await acceptTerms();
    await submit();

    expect(fieldError('city')).toBe('La ciudad debe tener entre 2 y 60 caracteres.');
  });

  it('checks the limits of the contract before calling the API', async () => {
    await show('signup');

    await fill({ ...validSignUp, displayName: 'A', city: ' ', password: 'ñ'.repeat(37), confirm: 'ñ'.repeat(37) });
    await acceptTerms();
    await submit();

    expect(session.register).not.toHaveBeenCalled();
    expect(fieldError('displayName')).toBe('El nombre debe tener entre 2 y 60 caracteres.');
    expect(fieldError('city')).toBe('La ciudad debe tener entre 2 y 60 caracteres.');
    expect(fieldError('password')).toBe('La contraseña es demasiado larga.');
  });
});

describe('A double click on a form (GPW-231)', () => {
  const button = () => container.querySelector<HTMLButtonElement>('form button[type="submit"]')!;

  it('signs in once, shows that it is working and allows another try after an error', async () => {
    let fail: (reason: Error) => void = () => undefined;
    session.login.mockReturnValueOnce(new Promise((_resolve, reject) => (fail = reject)));
    await show('login');
    await fill({ email: 'ana@correo.com', password: 'secreto123' });

    await act(async () => {
      button().click();
      button().click();
    });
    expect(session.login).toHaveBeenCalledTimes(1);
    expect(button().disabled).toBe(true);
    expect(button().textContent).toBe('Ingresando…');

    await act(async () => fail(new Error('network')));
    expect(container.querySelector('[role="alert"]')?.textContent).toBe('No pudimos iniciar sesión.');

    session.login.mockResolvedValueOnce(undefined);
    await submit();
    expect(session.login).toHaveBeenCalledTimes(2);
    expect(container.querySelector('h1')?.textContent).toBe('Subastas');
  });

  it('registers once', async () => {
    session.register.mockReturnValue(new Promise(() => undefined));
    await show('signup');
    await fill(validSignUp);
    await acceptTerms();

    await act(async () => {
      button().click();
      button().click();
    });
    expect(session.register).toHaveBeenCalledTimes(1);
    expect(button().textContent).toBe('Creando cuenta…');
  });
});
