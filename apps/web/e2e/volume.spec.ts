import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { gzipSync } from 'node:zlib';
import type { Page } from '@playwright/test';
import { expect, test } from './fixtures';

// GPW-93, criterion 2 (NFR-027 and NFR-009): with the 1,000 items and 10,000 bids of load/volume.sql, the
// list can be used in 3 seconds on a simulated 4G network. CI runs it in api-integration.yml, after the SQL:
//   E2E_VOLUME=true npm run test:e2e -w live-auctions-web -- volume
test.skip(!process.env.E2E_VOLUME, 'It needs the local stack with the data of load/volume.sql');

const LIMIT = 3_000;
// The mobile network of Lighthouse, which PageSpeed also uses: 1.6 Mbps and 150 ms.
const NETWORK = { offline: false, latency: 150, downloadThroughput: 1_638_400 / 8, uploadThroughput: 750_000 / 8 };

// Cloudflare and CloudFront compress what the browser asks for, and "vite preview" does not. This does it
// with gzip, which is a little larger than the Brotli that QA sends.
let edge: Server;
let address: string;

test.beforeAll(async ({}, { project }) => {
  edge = createServer(async (request, response) => {
    const answer = await fetch(new URL(request.url!, project.use.baseURL));
    const type = answer.headers.get('content-type') ?? '';
    response.writeHead(answer.status, { 'content-type': type, 'content-encoding': 'gzip' });
    response.end(gzipSync(Buffer.from(await answer.arrayBuffer())));
  });
  await new Promise<void>((ready) => edge.listen(0, '127.0.0.1', ready));
  address = `http://127.0.0.1:${(edge.address() as AddressInfo).port}`;
});
test.afterAll(() => edge.close());

test('the list of 1,000 auctions can be used in 3 seconds on 4G', async ({ page, browser, request, baseURL }, testInfo) => {
  // The cache can still have the list of before the load, for a few seconds.
  await expect
    .poll(async () => (await (await request.get('/api/auctions')).json()).length, { timeout: 60_000 })
    .toBeGreaterThanOrEqual(1_000);

  const slow = async (tab: Page) => {
    const network = await tab.context().newCDPSession(tab);
    await network.send('Network.enable');
    await network.send('Network.emulateNetworkConditions', NETWORK);
  };
  await slow(page);

  const open = async (origin: string, tab = page) => {
    const start = Date.now();
    await tab.goto(`${origin}/subastas`, { waitUntil: 'commit' });
    await tab.getByRole('link', { name: /Volume item/ }).first().click({ trial: true }); // visible, still and not covered
    return Date.now() - start;
  };
  const visits = [await open(address)];
  // The computer of CI is shared, and one slow moment is not a slow page: a second browser, with nothing saved,
  // does the first visit again. If the page is slow, both are over the limit.
  if (visits[0] > LIMIT) {
    const context = await browser.newContext();
    const tab = await context.newPage();
    await slow(tab);
    visits.push(await open(address, tab));
    await context.close();
  }
  const again = await open(address);
  // Only to compare: it says how much the limit depends on the compression, and that the network is slow.
  const plain = await open(baseURL!);
  const text = `${testInfo.project.name}: first visit ${visits.join(' ms, repeated ')} ms, second visit ${again} ms, first visit without compression ${plain} ms`;
  testInfo.annotations.push({ type: 'volume', description: text });
  console.log(text);
  expect(Math.min(...visits)).toBeLessThanOrEqual(LIMIT);
  expect(again).toBeLessThanOrEqual(LIMIT);
});
