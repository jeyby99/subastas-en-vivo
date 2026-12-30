import { describe, expect, it } from 'vitest';
import { loadErrorText, retryLoad } from './loadError';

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

describe('retryLoad', () => {
  it('repeats three times when the network fails', () => {
    expect([0, 1, 2, 3].map((failures) => retryLoad(failures, new Error('offline')))).toEqual([true, true, true, false]);
  });

  it('does not repeat an error that the API answered', () => {
    expect(retryLoad(0, overTheLimit)).toBe(false);
  });
});
