import assert from 'node:assert/strict';
import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { after, before, beforeEach, test } from 'node:test';
import { fetchShowcase } from '../src/lib/auctions.ts';

// A real HTTP server stands in for the Live Auctions API: it answers the list and serves one photo.
let server: Server;
let origin: string;
let answer: { status: number; body: string };

const auction = (id: string, fields: Record<string, unknown> = {}) => ({
  id,
  title: `Auction ${id}`,
  category: 'CAMERAS',
  startingPrice: 60,
  imageUrl: `${origin}/images/photo.jpg`,
  createdAt: '2026-12-20T10:00:00Z',
  ...fields,
});

const answerWith = (auctions: unknown) => {
  answer = { status: 200, body: JSON.stringify(auctions) };
};

const ids = async () => (await fetchShowcase(origin)).map(({ id }) => id);

before(async () => {
  server = createServer((request, response) => {
    if (request.url === '/api/auctions') {
      response.writeHead(answer.status, { 'Content-Type': 'application/json' }).end(answer.body);
    } else {
      response.writeHead(request.url === '/images/photo.jpg' ? 200 : 404).end();
    }
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  origin = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
});

beforeEach(() => answerWith([]));

after(() => server.close());

test('keeps only the fields the page shows', async () => {
  answerWith([auction('a', { sellerName: 'Ana M.', leaderId: 'buyer-1' })]);

  assert.deepEqual(await fetchShowcase(origin), [
    { id: 'a', title: 'Auction a', category: 'CAMERAS', startingPrice: 60, imageUrl: `${origin}/images/photo.jpg` },
  ]);
});

test('skips auctions without a photo', async () => {
  answerWith([auction('plain', { imageUrl: null }), auction('photo')]);

  assert.deepEqual(await ids(), ['photo']);
});

test('skips photos hosted outside the Live Auctions site', async () => {
  answerWith([auction('foreign', { imageUrl: 'https://example.com/images/photo.jpg' }), auction('own')]);

  assert.deepEqual(await ids(), ['own']);
});

test('skips photos that do not load, because they would break the build', async () => {
  answerWith([auction('broken', { imageUrl: `${origin}/images/missing.jpg` }), auction('loads')]);

  assert.deepEqual(await ids(), ['loads']);
});

test('returns the six newest auctions, newest first', async () => {
  const days = [1, 7, 3, 5, 2, 6, 4];
  answerWith(days.map((day) => auction(`day-${day}`, { createdAt: `2026-12-0${day}T00:00:00Z` })));

  assert.deepEqual(await ids(), ['day-7', 'day-6', 'day-5', 'day-4', 'day-3', 'day-2']);
});

test('fails when the API answers with an error', async () => {
  answer = { status: 503, body: '' };

  await assert.rejects(fetchShowcase(origin), /HTTP 503/);
});
