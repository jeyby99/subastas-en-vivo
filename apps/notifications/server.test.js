import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { promisify } from 'node:util';
import grpc from '@grpc/grpc-js';
import { Notifications, start } from './server.js';

const WITH_WINNER = {
  auctionId: 'a1',
  title: 'Vintage camera',
  outcome: 'OUTCOME_WITH_WINNER',
  sellerId: 'ana',
  winnerId: 'sara',
  finalPrice: '125.50',
};
const written = [];
let server;
let client;
let auctionClosed;

before(async () => {
  const started = await start(0, (notice) => written.push(notice));
  server = started.server;
  client = new Notifications(`127.0.0.1:${started.port}`, grpc.credentials.createInsecure());
  auctionClosed = promisify(client.auctionClosed.bind(client));
});
beforeEach(() => written.splice(0));
after(() => {
  client.close();
  server.forceShutdown();
});

test('an auction with a winner gives a notice to the seller and one to the winner', async () => {
  assert.deepEqual(await auctionClosed(WITH_WINNER), { notices: 2 });
  assert.deepEqual(written, [
    { auctionId: 'a1', to: 'ana', role: 'SELLER', text: '"Vintage camera" closed at 125.50' },
    { auctionId: 'a1', to: 'sara', role: 'WINNER', text: 'You are the provisional winner of "Vintage camera" at 125.50' },
  ]);
});

test('an auction without bids gives one notice, to the seller', async () => {
  const request = { auctionId: 'a2', title: 'Old bike', outcome: 'OUTCOME_WITHOUT_BIDS', sellerId: 'ana' };
  assert.deepEqual(await auctionClosed(request), { notices: 1 });
  assert.deepEqual(written, [{ auctionId: 'a2', to: 'ana', role: 'SELLER', text: '"Old bike" closed without bids' }]);
});

test('the same call twice writes the notices once', async () => {
  const request = { ...WITH_WINNER, auctionId: 'a3' };
  assert.equal((await auctionClosed(request)).notices, 2);
  assert.equal((await auctionClosed(request)).notices, 0);
  assert.equal(written.length, 2);
});

test('a call without an auction or an outcome is refused and writes nothing', async () => {
  for (const wrong of [{ auctionId: '' }, { auctionId: 'a4', outcome: 'OUTCOME_UNSPECIFIED' }]) {
    await assert.rejects(auctionClosed({ ...WITH_WINNER, ...wrong }), { code: grpc.status.INVALID_ARGUMENT });
  }
  assert.deepEqual(written, []);
});
