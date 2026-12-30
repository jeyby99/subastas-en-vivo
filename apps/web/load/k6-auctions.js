// Load test of the auctions API with k6 (GPW-236): 20 people read the catalog and the room while
// 5 buyers bid on the same auction for 40 seconds. It fails if the API is slow, if more than 1% of
// the answers are not expected, or if the auction ends with a price or a history that is not possible.
//
//   k6 run apps/web/load/k6-auctions.js                 local stack, on http://localhost:8081
//
// It writes: each run creates six accounts and one auction that closes after five minutes. For that
// reason it only runs on this computer. QA needs a date agreed with the team and QA_APPROVED=yes, and
// only on its CloudFront address: the course domain is behind the Cloudflare zone of the instructor, which
// all the groups share and which answers 429 after about 20 requests (GPW-147).
// It never runs on PROD.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8081';
const LOCAL = /^http:\/\/(localhost|127\.0\.0\.1|host\.docker\.internal)(:\d+)?$/;
const QA = 'https://d3c4b42o70et93.cloudfront.net';
if (!LOCAL.test(BASE_URL) && !(BASE_URL === QA && __ENV.QA_APPROVED === 'yes')) {
  throw new Error(`This test does not run on ${BASE_URL}. Read the first lines of the script.`);
}

const BUYERS = 5;
const acceptedBids = new Counter('bids_accepted');
const outbidWhileSending = new Counter('bids_too_low');
const limited = new Counter('rate_limited');
const consistent = new Rate('auction_consistent');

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

const uuid = () =>
  'xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx'.replace(/x/g, () => Math.floor(Math.random() * 16).toString(16));
const json = (token) => ({ 'Content-Type': 'application/json', ...(token && { Authorization: `Bearer ${token}` }) });

function register(name) {
  const account = { displayName: name, email: `k6.${uuid()}@example.test`, password: uuid(), city: 'Quito' };
  const response = http.post(`${BASE_URL}/api/auth/register`, JSON.stringify(account), { headers: json() });
  if (response.status !== 201) throw new Error(`Register answered ${response.status}`);
  return response.json('token');
}

export function setup() {
  const seller = register('Load Seller');
  const buyers = Array.from({ length: BUYERS }, (_, index) => register(`Load Buyer ${index + 1}`));
  const auction = {
    title: 'Load test auction',
    description: 'Invented item of the load test.',
    category: 'HOME',
    startingPrice: 10,
    closesAt: new Date(Date.now() + 5 * 60_000).toISOString(),
  };
  const response = http.post(`${BASE_URL}/api/auctions`, JSON.stringify(auction), { headers: json(seller) });
  if (response.status !== 201) throw new Error(`Publish answered ${response.status}`);
  return { buyers, url: `${BASE_URL}/api/auctions/${response.json('id')}` };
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

/** The rules must hold after the load: BR-003 (raise), BR-008 (highest bid) and BR-016 (one at a time). */
export function teardown({ url }) {
  const auction = http.get(url).json();
  const amounts = http.get(`${url}/bids`).json().map((entry) => entry.amount);
  const raises = amounts.slice(0, -1).map((amount, index) => amount - amounts[index + 1]);
  consistent.add(auction.bidCount === amounts.length);
  consistent.add(auction.currentPrice === Math.max(...amounts));
  consistent.add(raises.every((raise) => raise >= auction.minimumRaise));
  console.log(`${amounts.length} accepted bids, final price ${auction.currentPrice}, smallest raise ${Math.min(...raises)}`);
}
