import { describe, expect, it, vi } from 'vitest';
import type { NewAuction } from '../types';
import { createHttpAccountsApi, createHttpApi, createHttpCatalogApi } from './httpApi';
import type { HttpClient } from './httpClient';

function fakeHttp(result: unknown = {}) {
  const http = { get: vi.fn().mockResolvedValue(result), post: vi.fn().mockResolvedValue(result) };
  return { http: http as unknown as HttpClient, get: http.get, post: http.post };
}

const newAuction: NewAuction = {
  title: 'Guitarra acústica',
  description: 'Cuerdas nuevas.',
  category: 'MUSIC',
  startingPrice: 80,
  closesAt: '2026-12-04T20:00:00-05:00',
};

describe('createHttpCatalogApi', () => {
  it('lists the auctions from GET /api/auctions', async () => {
    const { http, get } = fakeHttp([{ id: 'a1' }]);

    await expect(createHttpCatalogApi(http).listAuctions()).resolves.toEqual([{ id: 'a1' }]);
    expect(get).toHaveBeenCalledWith('/api/auctions');
  });

  it('reads one auction from GET /api/auctions/{id}, encoding the id', async () => {
    const { http, get } = fakeHttp({ id: 'a/1' });

    await createHttpCatalogApi(http).getAuction('a/1');

    expect(get).toHaveBeenCalledWith('/api/auctions/a%2F1');
  });

  it('publishes with POST /api/auctions and the session token', async () => {
    const { http, post } = fakeHttp({ id: 'a2' });

    await createHttpCatalogApi(http).createAuction('jwt-1', { ...newAuction, imageUrl: 'https://cdn.example/g.jpg' });

    expect(post).toHaveBeenCalledWith('/api/auctions', {
      token: 'jwt-1',
      body: { ...newAuction, imageUrl: 'https://cdn.example/g.jpg' },
    });
  });

  it('does not send an image that is not a web address, since photo upload comes later', async () => {
    const { http, post } = fakeHttp({ id: 'a3' });

    await createHttpCatalogApi(http).createAuction('jwt-1', { ...newAuction, imageUrl: 'data:image/jpeg;base64,AAAA' });

    expect(post.mock.calls[0][1].body.imageUrl).toBeNull();
  });
});

describe('createHttpAccountsApi', () => {
  const session = { token: 'jwt-1', user: { id: 'u1' } };

  it('creates an account with POST /api/auth/register and no token', async () => {
    const { http, post } = fakeHttp(session);
    const registration = { displayName: 'Ana Pérez', email: 'ana@correo.com', password: 'secreto123', city: 'Quito' };

    await expect(createHttpAccountsApi(http).register(registration)).resolves.toEqual(session);
    expect(post).toHaveBeenCalledWith('/api/auth/register', { body: registration });
  });

  it('signs in with POST /api/auth/login and the credentials only', async () => {
    const { http, post } = fakeHttp(session);

    await expect(createHttpAccountsApi(http).login('ana@correo.com', 'secreto123')).resolves.toEqual(session);
    expect(post).toHaveBeenCalledWith('/api/auth/login', { body: { email: 'ana@correo.com', password: 'secreto123' } });
  });

  it('reads the signed-in user from GET /api/auth/me with the token', async () => {
    const { http, get } = fakeHttp({ id: 'u1' });

    await createHttpAccountsApi(http).me('jwt-1');

    expect(get).toHaveBeenCalledWith('/api/auth/me', { token: 'jwt-1' });
  });
});

describe('createHttpApi', () => {
  it('sends the sign-in calls to the API', async () => {
    const { http, post } = fakeHttp({ token: 't', user: {} });

    await createHttpApi(http).login('a@b.c', 'secreto123');

    expect(post).toHaveBeenCalledWith('/api/auth/login', { body: { email: 'a@b.c', password: 'secreto123' } });
  });

  it('sends the catalog calls to the API', async () => {
    const { http, get } = fakeHttp([]);

    await createHttpApi(http).listAuctions();

    expect(get).toHaveBeenCalledWith('/api/auctions');
  });

  it('fails the calls of other tasks instead of mixing in mock data', async () => {
    const api = createHttpApi(fakeHttp().http);

    await expect(api.placeBid('jwt', 'a1', 105, 'k1')).rejects.toThrow('GPW-101');
    await expect(api.resetDemo()).rejects.toThrow('prototype only');
  });

  it('leaves closing to the server and pushes no realtime events yet', async () => {
    const api = createHttpApi(fakeHttp().http);
    const listener = vi.fn();

    await expect(api.closeDueAuctions()).resolves.toBeUndefined();
    api.subscribe(listener)();
    expect(listener).not.toHaveBeenCalled();
  });
});
