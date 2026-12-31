// Load test of the live room with k6 (GPW-93, criterion 1): 50 people in 5 auctions for 10 minutes. Each one
// has the room open, as in the web app, and bids every 7 to 17 seconds. It measures how long the server
// takes to confirm a bid, and how long the new price takes to reach the ten screens of its room.
//
//   k6 run apps/web/load/k6-live-room.js                   local stack, 10 minutes
//   k6 run -e SECONDS=30 apps/web/load/k6-live-room.js     a short run, to check the script
//
// It writes: each run creates 51 accounts and 5 auctions that close three minutes after the end. bidding.js
// says where it can run. The request limit of GPW-226 must be off, or above this load: one 429 makes the
// result useless, so the test fails.
import http from 'k6/http';
import { check } from 'k6';
import { Counter, Trend } from 'k6/metrics';
import { WebSocket } from 'k6/websockets';
import { BASE_URL, checkRules, json, publish, register, uuid } from './bidding.js';

const PEOPLE = 50;
const AUCTIONS = 5;
const SECONDS = Number(__ENV.SECONDS || 600);
const LAST_PRICES = 5; // seconds to receive the last prices, when nobody bids any more

const acceptedBids = new Counter('bids_accepted');
const outbidWhileSending = new Counter('bids_too_low');
const limited = new Counter('rate_limited');
const priceDelay = new Trend('price_delay', true); // from the click of one person to each screen of the room

export const options = {
  setupTimeout: '3m',
  scenarios: {
    rooms: { executor: 'per-vu-iterations', vus: PEOPLE, iterations: 1, maxDuration: `${SECONDS + 60}s` },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
    'http_req_duration{operation:bid}': ['p(95)<1000'], // NFR-005: one second
    price_delay: ['p(95)<1000'], // NFR-006: one second
    bids_accepted: ['count>0'],
    rate_limited: ['count==0'],
    auction_consistent: ['rate==1'],
  },
};

const bidAnswers = http.expectedStatuses(201, 409, 429); // 409: another person was faster

export function setup() {
  const seller = register('Load Seller');
  const people = Array.from({ length: PEOPLE }, (_, index) => register(`Load Buyer ${index + 1}`));
  const minutes = SECONDS / 60 + 3;
  return { people, rooms: Array.from({ length: AUCTIONS }, (_, i) => publish(seller, `Live room ${i + 1}`, minutes)) };
}

const frame = (command, ...headers) => `${[command, ...headers].join('\n')}\n\n\0`;
const body = (message) => JSON.parse(message.slice(message.indexOf('\n\n') + 2, message.lastIndexOf('}') + 1));

export default function ({ people, rooms }) {
  const url = rooms[__VU % AUCTIONS];
  const token = people[__VU % PEOPLE];
  const topic = `/topic/auctions/${url.split('/').pop()}`;
  const auction = http.get(url, { tags: { name: 'detail' } }).json();
  let nextBid = auction.startingPrice;
  let shownPrice = null;
  let leaving = false;
  let timer;
  const halves = new Map(); // version of the auction -> the first of its two events, until the other arrives

  const socket = new WebSocket(`${BASE_URL.replace(/^http/, 'ws')}/ws`);
  const heartbeat = setInterval(() => socket.readyState === 1 && socket.send('\n'), 10_000);

  /** The price does not say when its bid was sent, but the bid of the same version does, in its key. */
  function measure(version, half) {
    const both = { ...halves.get(version), ...half };
    if (both.shownAt && both.sentAt) {
      priceDelay.add(both.shownAt - both.sentAt);
      halves.delete(version);
    } else halves.set(version, both);
  }

  async function bid() {
    const response = await http.asyncRequest('POST', `${url}/bids`, JSON.stringify({ amount: nextBid }), {
      headers: { ...json(token), 'Idempotency-Key': `${Date.now()}_${uuid()}` },
      responseCallback: bidAnswers,
      tags: { name: 'bid', operation: 'bid' },
    });
    if (response.status === 201) acceptedBids.add(1);
    else if (response.status === 409) outbidWhileSending.add(1);
    else if (response.status === 429) limited.add(1);
    check(response, { 'a bid is accepted or too low': (r) => r.status === 201 || r.json('code') === 'BID_TOO_LOW' });
  }

  function bidAgainLater(from = 7) {
    timer = setTimeout(() => {
      bidAgainLater();
      bid();
    }, (from + Math.random() * 10) * 1000);
  }

  function leave() {
    const saved = http.get(url, { tags: { name: 'detail' } }).json();
    check(saved, {
      'the screen ends with the price of the server': (a) => shownPrice === (a.bidCount ? a.currentPrice : null),
      'every price arrived with its bid': () => halves.size === 0,
    });
    leaving = true;
    clearInterval(heartbeat);
    socket.close();
  }

  socket.onopen = () => socket.send(frame('CONNECT', 'accept-version:1.2', 'heart-beat:10000,10000'));
  socket.onmessage = ({ data }) => {
    const now = Date.now();
    if (data.startsWith('CONNECTED')) {
      socket.send(frame('SUBSCRIBE', 'id:price', `destination:${topic}/price`));
      socket.send(frame('SUBSCRIBE', 'id:bids', `destination:${topic}/bids`));
      bidAgainLater(1);
      setTimeout(() => clearTimeout(timer), SECONDS * 1000);
      setTimeout(leave, (SECONDS + LAST_PRICES) * 1000);
    } else if (data.startsWith('MESSAGE')) {
      const event = body(data);
      if (event.type === 'price') {
        shownPrice = Math.max(shownPrice, event.currentPrice);
        nextBid = shownPrice + auction.minimumRaise;
        measure(event.version, { shownAt: now });
      } else measure(event.version, { sentAt: Number(event.bid.idempotencyKey.split('_')[0]) });
    }
  };
  socket.onclose = () => {
    check(leaving, { 'the room stays connected': (value) => value });
    clearInterval(heartbeat);
    clearTimeout(timer);
  };
}

export function teardown({ rooms }) {
  rooms.forEach(checkRules);
}
