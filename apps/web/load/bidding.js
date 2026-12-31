// What the load tests that write share: where they can run, the accounts, the auctions and the check of
// the rules at the end.
import http from 'k6/http';
import { Rate } from 'k6/metrics';

// They write: each run creates accounts and auctions. For that reason they only run on this computer. QA
// needs a date agreed with the team and QA_APPROVED=yes, and only on its CloudFront address: the course
// domain is behind the Cloudflare zone of the instructor, which all the groups share and which answers 429
// after about 20 requests (GPW-147). They never run on PROD.
export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8081';
const LOCAL = /^http:\/\/(localhost|127\.0\.0\.1|host\.docker\.internal)(:\d+)?$/;
const QA = 'https://d3c4b42o70et93.cloudfront.net';
if (!LOCAL.test(BASE_URL) && !(BASE_URL === QA && __ENV.QA_APPROVED === 'yes')) {
  throw new Error(`This test does not run on ${BASE_URL}. Read the first lines of apps/web/load/bidding.js.`);
}

const consistent = new Rate('auction_consistent');

export const uuid = () =>
  'xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx'.replace(/x/g, () => Math.floor(Math.random() * 16).toString(16));
export const json = (token) => ({
  'Content-Type': 'application/json',
  ...(token && { Authorization: `Bearer ${token}` }),
});

export function register(name) {
  const account = { displayName: name, email: `k6.${uuid()}@example.test`, password: uuid(), city: 'Quito' };
  const response = http.post(`${BASE_URL}/api/auth/register`, JSON.stringify(account), { headers: json() });
  if (response.status !== 201) throw new Error(`Register answered ${response.status}`);
  return response.json('token');
}

/** Publishes an auction that closes after these minutes, and returns its address. */
export function publish(seller, title, minutes) {
  const auction = {
    title,
    description: 'Invented item of the load test.',
    category: 'HOME',
    startingPrice: 10,
    closesAt: new Date(Date.now() + minutes * 60_000).toISOString(),
  };
  const response = http.post(`${BASE_URL}/api/auctions`, JSON.stringify(auction), { headers: json(seller) });
  if (response.status !== 201) throw new Error(`Publish answered ${response.status}`);
  return `${BASE_URL}/api/auctions/${response.json('id')}`;
}

/** The rules must hold after the load: BR-003 (raise), BR-008 (highest bid) and BR-016 (one at a time). */
export function checkRules(url) {
  const auction = http.get(url).json();
  const amounts = http.get(`${url}/bids`).json().map((entry) => entry.amount);
  const raises = amounts.slice(0, -1).map((amount, index) => amount - amounts[index + 1]);
  consistent.add(auction.bidCount === amounts.length);
  consistent.add(auction.currentPrice === Math.max(...amounts));
  consistent.add(raises.every((raise) => raise >= auction.minimumRaise));
  console.log(`${amounts.length} accepted bids, final price ${auction.currentPrice}, smallest raise ${Math.min(...raises)}`);
}
