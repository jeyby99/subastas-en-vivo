import { describe, expect, it, vi } from 'vitest';
import type { NewAuction } from '../types';
import { createHttpCatalogApi } from './httpApi';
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
