import { describe, expect, it, vi } from 'vitest';
import type { NewAuction } from '../types';
import { createHttpAccountsApi, createHttpApi, createHttpBiddingApi, createHttpCatalogApi } from './httpApi';
import type { HttpClient } from './httpClient';
import type { Realtime } from './realtime';

function fakeHttp(result: unknown = {}) {
  const http = { get: vi.fn().mockResolvedValue(result), post: vi.fn().mockResolvedValue(result) };
  return { http: http as unknown as HttpClient, get: http.get, post: http.post };
}

function fakeRealtime() {
  const stop = vi.fn();
  const realtime = {
    subscribe: vi.fn().mockReturnValue(stop),
    watchAuction: vi.fn().mockReturnValue(stop),
    watchConnection: vi.fn().mockReturnValue(stop),
  };
  return { realtime: realtime as Realtime, stop, ...realtime };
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

  it('sends the Idempotency-Key of the publication when there is one (GPW-229)', async () => {
    const { http, post } = fakeHttp({ id: 'a4' });

    await createHttpCatalogApi(http).createAuction('jwt-1', newAuction, 'key-1');

    expect(post.mock.calls[0][1].headers).toEqual({ 'Idempotency-Key': 'key-1' });
  });

  it('does not send an image that is not a web address, since photo upload comes later', async () => {
    const { http, post } = fakeHttp({ id: 'a3' });

    await createHttpCatalogApi(http).createAuction('jwt-1', { ...newAuction, imageUrl: 'data:image/jpeg;base64,AAAA' });

    expect(post.mock.calls[0][1].body.imageUrl).toBeNull();
  });
});

describe('the suggestion of a text (GPW-152)', () => {
  it('sends the photo itself to POST /api/auctions/suggestion', async () => {
    const answer = { title: 'Guitarra', description: 'De madera.' };
    const { http, post } = fakeHttp(answer);
    const photo = new Blob(['x'], { type: 'image/jpeg' });

    await expect(createHttpCatalogApi(http).suggestText('jwt-1', photo)).resolves.toEqual(answer);
    expect(post).toHaveBeenCalledWith('/api/auctions/suggestion', { token: 'jwt-1', body: photo });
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

  it('starts a card registration with the token and no body (GPW-66)', async () => {
    const { http, post } = fakeHttp({ clientSecret: 's', publishableKey: 'k' });

    await expect(createHttpAccountsApi(http).startCardRegistration('jwt-1')).resolves.toEqual({ clientSecret: 's', publishableKey: 'k' });
    expect(post).toHaveBeenCalledWith('/api/payments/card-registrations', { token: 'jwt-1' });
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

    await createHttpApi(http, fakeRealtime().realtime).login('a@b.c', 'secreto123');

    expect(post).toHaveBeenCalledWith('/api/auth/login', { body: { email: 'a@b.c', password: 'secreto123' } });
  });

  it('sends the catalog calls to the API', async () => {
    const { http, get } = fakeHttp([]);

    await createHttpApi(http, fakeRealtime().realtime).listAuctions();

    expect(get).toHaveBeenCalledWith('/api/auctions');
  });

  it('fails the prototype-only controls instead of mixing in mock data', async () => {
    const api = createHttpApi(fakeHttp().http, fakeRealtime().realtime);

    await expect(api.simulateRivalBid('a1')).rejects.toThrow('prototype only');
    await expect(api.closeNow('a1')).rejects.toThrow('prototype only');
    await expect(api.resetDemo()).rejects.toThrow('prototype only');
  });

  it('leaves closing to the server', async () => {
    await expect(createHttpApi(fakeHttp().http, fakeRealtime().realtime).closeDueAuctions()).resolves.toBeUndefined();
  });
});

describe('createHttpBiddingApi', () => {
  it('reads the bid history from GET /api/auctions/{id}/bids, encoding the id', async () => {
    const { http, get } = fakeHttp([{ id: 'b1' }]);

    await expect(createHttpBiddingApi(http, fakeRealtime().realtime).bidHistory('a/1')).resolves.toEqual([{ id: 'b1' }]);
    expect(get).toHaveBeenCalledWith('/api/auctions/a%2F1/bids');
  });

  it('finds the auctions where a person bid with one GraphQL query (GPW-156)', async () => {
    const auctions = [{ id: 'a1', bids: [{ id: 'b1' }] }, { id: 'a2', bids: [] }];
    const { http, post, get } = fakeHttp({ data: { auctions } });

    await expect(createHttpBiddingApi(http, fakeRealtime().realtime).auctionsBidOn('u1')).resolves.toEqual(['a1']);
    expect(post).toHaveBeenCalledExactlyOnceWith('/api/graphql', {
      body: { query: expect.stringContaining('bids(bidderId: $userId, first: 1)'), variables: { userId: 'u1' } },
    });
    expect(get).not.toHaveBeenCalled();
  });

  it.each([
    ['an error inside', { data: null, errors: [{ message: 'Something went wrong.' }] }, 'Something went wrong.'],
    ['half of the data', { data: { auctions: [] }, errors: [{ message: 'Half.' }] }, 'Half.'],
    ['a page that is not JSON', undefined, 'no data'],
  ])('fails when the GraphQL answer is 200 with %s', async (_, answer, reason) => {
    const { http } = fakeHttp();
    vi.mocked(http.post).mockResolvedValue(answer);

    await expect(createHttpBiddingApi(http, fakeRealtime().realtime).auctionsBidOn('u1')).rejects.toThrow(reason);
  });

  it('places a bid with the token, the amount and the Idempotency-Key header', async () => {
    const { http, post } = fakeHttp({ id: 'b2' });

    await createHttpBiddingApi(http, fakeRealtime().realtime).placeBid('jwt-1', 'a1', 245, 'key-1');

    expect(post).toHaveBeenCalledWith('/api/auctions/a1/bids', {
      token: 'jwt-1',
      body: { amount: 245 },
      headers: { 'Idempotency-Key': 'key-1' },
    });
  });

  it('passes subscriptions and watches to the realtime client', () => {
    const { realtime, subscribe, watchAuction, watchConnection, stop } = fakeRealtime();
    const api = createHttpBiddingApi(fakeHttp().http, realtime);
    const listener = vi.fn();
    const onResync = vi.fn();

    expect(api.subscribe(listener)).toBe(stop);
    expect(api.watchAuction('a1', onResync)).toBe(stop);
    expect(subscribe).toHaveBeenCalledWith(listener);
    expect(watchAuction).toHaveBeenCalledWith('a1', onResync);
    expect(api.watchConnection(listener)).toBe(stop);
    expect(watchConnection).toHaveBeenCalledWith(listener);
  });
});
