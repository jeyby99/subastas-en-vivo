import { describe, expect, it, vi } from 'vitest';
import type { ApiError } from '../types';
import { apiBaseUrl, createHttpClient } from './httpClient';

function jsonResponse(status: number, body?: unknown): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

async function failure(promise: Promise<unknown>): Promise<unknown> {
  try {
    await promise;
  } catch (caught) {
    return caught;
  }
  throw new Error('Expected the request to fail');
}

describe('createHttpClient', () => {
  it('sends a GET to the base URL and returns the JSON body', async () => {
    const fetch = vi.fn().mockResolvedValue(jsonResponse(200, [{ id: 'a1' }]));
    const http = createHttpClient({ baseUrl: 'https://gw.example/qa', fetch });

    await expect(http.get('/api/auctions')).resolves.toEqual([{ id: 'a1' }]);
    expect(fetch).toHaveBeenCalledWith('https://gw.example/qa/api/auctions', {
      method: 'GET',
      headers: { Accept: 'application/json' },
      body: undefined,
    });
  });

  it('sends a POST with a JSON body and the bearer token', async () => {
    const fetch = vi.fn().mockResolvedValue(jsonResponse(201, { id: 'a2' }));
    const http = createHttpClient({ baseUrl: '', fetch });

    await http.post('/api/auctions', { token: 'jwt-1', body: { title: 'Guitarra' } });

    expect(fetch).toHaveBeenCalledWith('/api/auctions', {
      method: 'POST',
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/json',
        Authorization: 'Bearer jwt-1',
      },
      body: JSON.stringify({ title: 'Guitarra' }),
    });
  });

  it('tells which token the API rejected, so the session can end', async () => {
    const onUnauthorized = vi.fn();
    const fetch = vi.fn().mockImplementation(async () => jsonResponse(401, { code: 'UNAUTHORIZED', message: 'Sign in' }));
    const http = createHttpClient({ baseUrl: '', fetch, onUnauthorized });

    await failure(http.get('/api/auctions'));
    expect(onUnauthorized).not.toHaveBeenCalled();

    const caught = (await failure(http.post('/api/auctions', { token: 'jwt-1', body: {} }))) as ApiError;
    expect(caught.code).toBe('UNAUTHORIZED');
    expect(onUnauthorized).toHaveBeenCalledExactlyOnceWith('jwt-1');
  });

  it('keeps the session on any other error', async () => {
    const onUnauthorized = vi.fn();
    const fetch = vi.fn().mockResolvedValue(jsonResponse(403, { code: 'FORBIDDEN', message: 'No' }));
    const http = createHttpClient({ baseUrl: '', fetch, onUnauthorized });

    await failure(http.post('/api/auctions', { token: 'jwt-1', body: {} }));

    expect(onUnauthorized).not.toHaveBeenCalled();
  });

  it('adds extra headers without letting them replace the ones it sets', async () => {
    const fetch = vi.fn().mockResolvedValue(jsonResponse(201, { id: 'b1' }));
    const http = createHttpClient({ baseUrl: '', fetch });

    await http.post('/api/auctions/a1/bids', {
      token: 'jwt-1',
      body: { amount: 245 },
      headers: { 'Idempotency-Key': 'key-1', Accept: 'text/html', Authorization: 'Bearer other' },
    });

    expect(fetch.mock.calls[0][1].headers).toEqual({
      'Idempotency-Key': 'key-1',
      Accept: 'application/json',
      'Content-Type': 'application/json',
      Authorization: 'Bearer jwt-1',
    });
  });

  it('turns a contract error into an ApiError with Spanish text and keeps its params', async () => {
    const fetch = vi.fn().mockResolvedValue(
      jsonResponse(400, { code: 'VALIDATION_ERROR', message: 'Title is too short.', params: { field: 'title' } }),
    );
    const http = createHttpClient({ baseUrl: '', fetch });

    const error = (await failure(http.post('/api/auctions', { body: {} }))) as ApiError;

    expect(error).toEqual({ code: 'VALIDATION_ERROR', message: 'Revisa los datos ingresados.', params: { field: 'title' } });
  });

  it('maps 404 NOT_FOUND to the "not available" text', async () => {
    const fetch = vi.fn().mockResolvedValue(jsonResponse(404, { code: 'NOT_FOUND', message: 'The auction does not exist.' }));
    const http = createHttpClient({ baseUrl: '', fetch });

    const error = (await failure(http.get('/api/auctions/x'))) as ApiError;

    expect(error.code).toBe('NOT_FOUND');
    expect(error.message).toBe('La subasta no existe o ya no está disponible.');
  });

  it('throws a plain Error for a failure outside the contract', async () => {
    const fetch = vi.fn().mockResolvedValue(jsonResponse(500, { code: 'INTERNAL_ERROR', message: 'Boom' }));
    const http = createHttpClient({ baseUrl: '', fetch });

    const error = await failure(http.get('/api/auctions'));

    expect(error).toBeInstanceOf(Error);
    expect((error as Error).message).toBe('GET /api/auctions failed with HTTP 500');
  });

  it('throws a plain Error when the error body is not JSON', async () => {
    const fetch = vi.fn().mockResolvedValue(new Response('<html>Bad gateway</html>', { status: 502 }));
    const http = createHttpClient({ baseUrl: '', fetch });

    await expect(http.get('/api/auctions')).rejects.toThrow('HTTP 502');
  });
});

describe('apiBaseUrl', () => {
  it('uses the page origin in the browser', () => {
    expect(apiBaseUrl('https://subastas.example', { app: 'https://gw.example/qa' })).toBe('');
    expect(apiBaseUrl('http://127.0.0.1:5173', { app: 'https://gw.example/qa', web: '' })).toBe('');
  });

  it('uses the API Gateway of the environment in the browser when the build sets it (GPW-205)', () => {
    const configured = { app: 'https://app-gw.example/qa', web: 'https://gw.example/qa//' };
    expect(apiBaseUrl('https://subastas.example', configured)).toBe('https://gw.example/qa');
  });

  it('uses the configured API Gateway URL in the Android and desktop apps', () => {
    expect(apiBaseUrl('https://localhost', { app: 'https://gw.example/qa/' })).toBe('https://gw.example/qa');
    expect(apiBaseUrl('app://web', { app: 'https://gw.example/prod' })).toBe('https://gw.example/prod');
  });

  it('falls back to the page origin when no URL is configured', () => {
    expect(apiBaseUrl('https://localhost', {})).toBe('');
    expect(apiBaseUrl('https://localhost', { web: 'https://gw.example/qa' })).toBe('');
  });
});

describe('a file as the body (GPW-152)', () => {
  it('goes as it is, with its own type', async () => {
    const fetch = vi.fn().mockResolvedValue(jsonResponse(200, {}));
    const photo = new Blob(['x'], { type: 'image/jpeg' });

    await createHttpClient({ baseUrl: '', fetch }).post('/api/auctions/suggestion', { body: photo });

    const [, sent] = fetch.mock.calls[0];
    expect(sent.headers['Content-Type']).toBe('image/jpeg');
    expect(sent.body).toBe(photo);
  });
});

describe('request limit (GPW-226)', () => {
  it.each([
    [61, '2 minutos'],
    [3_600, '1 hora'],
    [18_000, '5 horas'],
    [86_400, '24 horas'],
  ])('says %i seconds, as the limit of the day does, as %s (GPW-152)', async (seconds, text) => {
    const body = { code: 'TOO_MANY_REQUESTS', message: 'Limit of today.', params: { retryAfterSeconds: seconds } };
    const http = createHttpClient({ baseUrl: '', fetch: vi.fn().mockResolvedValue(jsonResponse(429, body)) });

    const error = (await failure(http.post('/api/auctions/suggestion'))) as ApiError;

    expect(error.message).toBe(`Demasiadas solicitudes. Espera ${text} e intenta de nuevo.`);
  });

  it('says how many seconds to wait when the API answers TOO_MANY_REQUESTS', async () => {
    const body = { code: 'TOO_MANY_REQUESTS', message: 'Too many requests.', params: { retryAfterSeconds: 42 } };
    const http = createHttpClient({ baseUrl: '', fetch: vi.fn().mockResolvedValue(jsonResponse(429, body)) });

    const error = (await failure(http.post('/api/auctions/a1/bids'))) as ApiError;

    expect(error.code).toBe('TOO_MANY_REQUESTS');
    expect(error.message).toBe('Demasiadas solicitudes. Espera 42 segundos e intenta de nuevo.');
  });

  it('reads Retry-After when API Gateway answers 429 without a contract body', async () => {
    const response = new Response('{"message":"Too Many Requests"}', { status: 429, headers: { 'Retry-After': '1' } });
    const http = createHttpClient({ baseUrl: '', fetch: vi.fn().mockResolvedValue(response) });

    const error = (await failure(http.get('/api/auctions'))) as ApiError;

    expect(error).toEqual({
      code: 'TOO_MANY_REQUESTS',
      message: 'Demasiadas solicitudes. Espera 1 segundo e intenta de nuevo.',
      params: { retryAfterSeconds: 1 },
    });
  });
});
