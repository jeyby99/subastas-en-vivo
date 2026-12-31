import { describe, expect, it } from 'vitest';
import { loadErrorText, retryAt, retryLoad } from './loadError';

const overTheLimit = { code: 'TOO_MANY_REQUESTS', message: 'Demasiadas solicitudes. Espera 20 segundos e intenta de nuevo.' };

describe('loadErrorText', () => {
  it('says how long to wait over the request limit', () => {
    expect(loadErrorText(overTheLimit, 'No pudimos cargar.')).toBe(overTheLimit.message);
  });

  it.each([[new Error('offline')], [{ code: 'VALIDATION_ERROR', message: 'Revisa los datos ingresados.' }], [null]])(
    'keeps the text of the screen for %o',
    (error) => {
      expect(loadErrorText(error, 'No pudimos cargar.')).toBe('No pudimos cargar.');
    },
  );
});

describe('retryAt', () => {
  it('waits as long as the API asks over the request limit', () => {
    expect(retryAt({ ...overTheLimit, params: { retryAfterSeconds: 20 } }, 1000)).toBe(21_000);
  });

  it.each([
    [new Error('offline')],
    [overTheLimit],
    [{ ...overTheLimit, params: { retryAfterSeconds: Number.NaN } }],
    [{ code: 'NOT_FOUND', message: 'No existe.', params: { retryAfterSeconds: 20 } }],
    [null],
  ])('lets %o be repeated at once', (error) => {
    expect(retryAt(error, 1000)).toBe(1000);
  });
});

describe('retryLoad', () => {
  it('repeats three times when the network fails', () => {
    expect([0, 1, 2, 3].map((failures) => retryLoad(failures, new Error('offline')))).toEqual([true, true, true, false]);
  });

  it('does not repeat an error that the API answered', () => {
    expect(retryLoad(0, overTheLimit)).toBe(false);
  });
});
