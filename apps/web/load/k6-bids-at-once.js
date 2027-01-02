// 1,000 bids on one auction at the same moment, with k6 (NFR-020, criterion 4 of US-16). Twenty buyers send
// them: ten equal bids for each of 100 prices, from the lowest to the highest, so they compete for the same
// price and for the next ones. At the end, the price of the auction must be the highest bid that the API
// confirmed, and no two confirmed bids can have the same amount.
//
//   k6 run apps/web/load/k6-bids-at-once.js     local stack, a few seconds
//
// It writes: each run creates 21 accounts and one auction that closes after five minutes. It never runs on
// QA, which takes 10 bids a minute from one person (GPW-226), so almost all of them would answer 429.
import http from 'k6/http';
import { check } from 'k6';
import { Counter, Rate } from 'k6/metrics';
import { BASE_URL, checkRules, json, publish, register, uuid } from './bidding.js';

if (BASE_URL.startsWith('https')) throw new Error('This test only runs on the local stack.');

const BUYERS = 20;
const PRICES = 100;
const BIDS_PER_PRICE = 10;
const BIDS = PRICES * BIDS_PER_PRICE;

const acceptedBids = new Counter('bids_accepted');
const tooLow = new Counter('bids_too_low');
const confirmed = new Rate('confirmed_bids_consistent');

export const options = {
  setupTimeout: '1m',
  // One virtual user sends every bid without waiting, so it can compare all the answers.
  scenarios: { burst: { executor: 'shared-iterations', vus: 1, iterations: 1, maxDuration: '1m' } },
  thresholds: {
    http_req_failed: ['rate==0'],
    checks: ['rate==1'],
    bids_accepted: ['count>1'], // with only one, the rules below would prove nothing
    confirmed_bids_consistent: ['rate==1'],
    auction_consistent: ['rate==1'],
  },
};

const bidAnswers = http.expectedStatuses(201, 409); // 409: the price was already higher

export function setup() {
  const seller = register('Load Seller');
  const buyers = Array.from({ length: BUYERS }, (_, index) => register(`Load Buyer ${index + 1}`));
  return { buyers, url: publish(seller, 'A thousand bids at once', 5) };
}

export default async function ({ buyers, url }) {
  const { startingPrice, minimumRaise } = http.get(url).json();
  const amounts = Array.from({ length: BIDS }, (_, i) => startingPrice + Math.floor(i / BIDS_PER_PRICE) * minimumRaise);

  const start = Date.now();
  const answers = await Promise.all(
    amounts.map((amount, index) =>
      http.asyncRequest('POST', `${url}/bids`, JSON.stringify({ amount }), {
        headers: { ...json(buyers[index % BUYERS]), 'Idempotency-Key': uuid() },
        responseCallback: bidAnswers,
        tags: { name: 'bid', operation: 'bid' },
      }),
    ),
  );
  const seconds = (Date.now() - start) / 1000;

  const accepted = amounts.filter((_, index) => answers[index].status === 201);
  for (const answer of answers) {
    const late = answer.status === 409 && answer.json('code') === 'BID_TOO_LOW';
    if (answer.status === 201) acceptedBids.add(1);
    if (late) tooLow.add(1);
    check(answer, { 'a bid is accepted or too low': (r) => r.status === 201 || late });
  }
  const auction = http.get(url).json();
  confirmed.add(auction.currentPrice === Math.max(...accepted));
  confirmed.add(new Set(accepted).size === accepted.length);
  confirmed.add(auction.bidCount === accepted.length);
  console.log(`${BIDS} bids in ${seconds} s: ${accepted.length} accepted, final price ${auction.currentPrice}`);
}

export function teardown({ url }) {
  checkRules(url);
}
