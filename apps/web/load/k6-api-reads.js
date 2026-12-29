// Load test of the three queries of the API with k6 (GPW-227): 20 people read the catalog, one auction
// and its bids, one request after the other, for 20 seconds. It shows how many requests per second the
// API answers, how long 95% of them take, and which storage answered (X-Read-Source).
//
//   k6 run apps/web/load/k6-api-reads.js                      local stack, on http://localhost:8081
//   k6 run -e EXPECT=primary apps/web/load/k6-api-reads.js    also fails if another storage answered
//
// It only reads, and it needs one auction. To compare, run it twice on the same computer. It does not
// run on QA or PROD: it sends as many requests as it can, far above their request limit.
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8081';
if (!/^http:\/\/(localhost|127\.0\.0\.1|host\.docker\.internal)(:\d+)?$/.test(BASE_URL)) {
  throw new Error(`This test does not run on ${BASE_URL}. Read the first lines of the script.`);
}

const SOURCES = ['cache', 'replica', 'primary'];
const answeredBy = Object.fromEntries(SOURCES.map((source) => [source, new Counter(`read_from_${source}`)]));

export const options = {
  vus: 20,
  duration: '20s',
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500'],
    checks: ['rate>0.99'],
  },
};

export function setup() {
  const auctions = http.get(`${BASE_URL}/api/auctions`).json();
  if (!auctions.length) throw new Error('The catalog is empty. Publish an auction first.');
  return { url: `${BASE_URL}/api/auctions/${auctions[0].id}` };
}

export default function ({ url }) {
  for (const [name, address] of [['list', `${BASE_URL}/api/auctions`], ['detail', url], ['history', `${url}/bids`]]) {
    const response = http.get(address, { tags: { name } });
    const source = response.headers['X-Read-Source'];
    check(response, {
      'answers 200': (answer) => answer.status === 200,
      'comes from the expected storage': () => (__ENV.EXPECT ? source === __ENV.EXPECT : SOURCES.includes(source)),
    });
    if (answeredBy[source]) answeredBy[source].add(1);
  }
}
