// Load test of the web container with k6 (https://k6.io).
// 20 virtual users for about 35 seconds. The run fails if more than 1% of the requests fail
// or if the 95th percentile response time goes above 500 ms.
// When apps/api exists, add its endpoints here (for example GET /api/auctions).
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8080';

export const options = {
  stages: [
    { duration: '10s', target: 20 },
    { duration: '20s', target: 20 },
    { duration: '5s', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500'],
    checks: ['rate>0.99'],
  },
};

export default function () {
  const page = http.get(`${BASE_URL}/subastas`);
  check(page, {
    'auction list answers 200': (res) => res.status === 200,
    'auction list serves the app shell': (res) => res.body.includes('Subastas en vivo'),
  });

  const health = http.get(`${BASE_URL}/health`);
  check(health, { 'health is UP': (res) => res.status === 200 && res.json('status') === 'UP' });

  sleep(1);
}
