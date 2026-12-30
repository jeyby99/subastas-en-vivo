// Load test of the auctions API with k6 (GPW-236): 20 people read the catalog and the room while
// 5 buyers bid on the same auction for 40 seconds. It fails if the API is slow, if more than 1% of
// the answers are not expected, or if the auction ends with a price or a history that is not possible.
//
//   k6 run apps/web/load/k6-auctions.js                 local stack, on http://localhost:8081
//
// It writes: each run creates six accounts and one auction that closes after five minutes. bidding.js says
// where it can run.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE_URL, checkRules, json, publish, register, uuid } from './bidding.js';

const BUYERS = 5;
const acceptedBids = new Counter('bids_accepted');
const outbidWhileSending = new Counter('bids_too_low');
const limited = new Counter('rate_limited');

export const options = {
  scenarios: {
    readers: {
      executor: 'ramping-vus',
      exec: 'read',
      stages: [
        { duration: '10s', target: 20 },
        { duration: '25s', target: 20 },
        { duration: '5s', target: 0 },
      ],
    },
    buyers: { executor: 'constant-vus', exec: 'bid', vus: BUYERS, duration: '40s' },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
    'http_req_duration{scenario:readers}': ['p(95)<500'],
    'http_req_duration{operation:bid}': ['p(95)<1000'], // NFR-005: one second
    bids_accepted: ['count>0'],
    auction_consistent: ['rate==1'],
  },
};

// 409 is a normal answer here: another buyer was faster. 429 is the limit of GPW-226.
const bidAnswers = http.expectedStatuses(200, 201, 409, 429);
const readAnswers = http.expectedStatuses(200, 429);

export function setup() {
  const seller = register('Load Seller');
  const buyers = Array.from({ length: BUYERS }, (_, index) => register(`Load Buyer ${index + 1}`));
  return { buyers, url: publish(seller, 'Load test auction', 5) };
}

function get(url, operation) {
  const response = http.get(url, { responseCallback: readAnswers, tags: { name: operation, operation } });
  if (response.status === 429) limited.add(1);
  else check(response, { [`${operation} answers 200`]: (answer) => answer.status === 200 });
  return response;
}

export function read({ url }) {
  get(`${BASE_URL}/api/auctions`, 'list');
  get(url, 'detail');
  get(`${url}/bids`, 'history');
  sleep(1);
}

export function bid({ buyers, url }) {
  const now = get(url, 'detail');
  if (now.status === 200) {
    const auction = now.json();
    const amount = auction.bidCount === 0 ? auction.startingPrice : auction.currentPrice + auction.minimumRaise;
    const send = (key) =>
      http.post(`${url}/bids`, JSON.stringify({ amount }), {
        headers: { ...json(buyers[__VU % BUYERS]), 'Idempotency-Key': key },
        responseCallback: bidAnswers,
        tags: { name: 'bid', operation: 'bid' },
      });
    const key = uuid();
    const first = send(key);
    if (first.status === 201) {
      acceptedBids.add(1);
      // A lost answer: the same bid again must not count twice.
      const retry = send(key);
      if (retry.status !== 429) {
        check(retry, { 'a retry returns the same bid': (r) => r.status === 200 && r.json('id') === first.json('id') });
      }
    } else if (first.status === 409) {
      outbidWhileSending.add(1);
      check(first, { 'a late bid is too low': (r) => r.json('code') === 'BID_TOO_LOW' });
    } else if (first.status === 429) limited.add(1);
  }
  sleep(0.5 + Math.random() * 0.5);
}

export function teardown({ url }) {
  checkRules(url);
}
