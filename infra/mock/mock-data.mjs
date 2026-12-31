// Turns mock-data.json into the shapes of the contract (docs/api/openapi.yaml). GPW-234.
// The derived fields (price, leader, winner, outcome) are worked out here, so the data cannot contradict itself.
import { readFileSync } from 'node:fs';

export const MINIMUM_RAISE = 5;
export const data = JSON.parse(readFileSync(new URL('./mock-data.json', import.meta.url), 'utf8'));

const byKey = Object.fromEntries(data.users.map((user) => [user.key, user]));
const uuid = (prefix, n) => `${prefix}0000000-0000-4000-8000-${String(n).padStart(12, '0')}`;

export function user(key) {
  if (!byKey[key]) throw new Error(`mock-data.json: unknown user "${key}"`);
  return byKey[key];
}

export function buildModel(now = Date.now()) {
  const at = (minutes) => new Date(now + minutes * 60_000).toISOString();
  let bidNumber = 0;
  return data.auctions.map((source) => {
    const seller = user(source.seller);
    const closed = source.status === 'CLOSED';
    const last = source.bids.length - 1;
    const bids = source.bids.map((bid, index) => {
      const minimum = index === 0 ? source.startingPrice : source.bids[index - 1].amount + MINIMUM_RAISE;
      if (bid.amount < minimum || bid.bidder === source.seller) {
        throw new Error(`mock-data.json: bid ${index + 1} of "${source.key}" breaks a bidding rule`);
      }
      bidNumber += 1;
      const leads = index === last;
      return {
        id: uuid('c', bidNumber),
        auctionId: source.id,
        bidderId: user(bid.bidder).id,
        bidderName: user(bid.bidder).displayName,
        amount: bid.amount,
        status: closed ? (leads ? 'WON' : 'LOST') : leads ? 'ACCEPTED' : 'OUTBID',
        idempotencyKey: uuid('d', bidNumber),
        createdAt: at(bid.inMinutes),
      };
    });
    const leader = bids[last] ?? null;
    const winner = closed ? leader : null;
    const paid = source.payment === 'SUCCEEDED';
    return {
      key: source.key,
      source,
      bids,
      auction: {
        id: source.id,
        sellerId: seller.id,
        sellerName: seller.displayName,
        sellerCity: seller.city,
        title: source.title,
        description: source.description,
        category: source.category,
        imageUrl: null,
        startingPrice: source.startingPrice,
        currentPrice: leader?.amount ?? source.startingPrice,
        minimumRaise: MINIMUM_RAISE,
        bidCount: bids.length,
        watchers: source.watchers,
        status: source.status,
        closesAt: at(source.closesInMinutes),
        leaderId: leader?.bidderId ?? null,
        winnerBidId: winner?.id ?? null,
        outcome: closed && !winner ? 'CLOSED_WITHOUT_SALE' : paid ? 'SOLD' : 'PENDING',
        winner: winner ? { id: winner.bidderId, displayName: winner.bidderName } : null,
        finalPrice: winner?.amount ?? null,
        paymentStatus: winner ? (source.payment ?? null) : null,
        version: 1 + bids.length + (closed ? 1 : 0) + (paid ? 1 : 0),
        createdAt: at(source.createdInMinutes),
      },
    };
  });
}

/** Examples of the successful answers, by operationId and status. The errors are already in the contract. */
export function buildExamples(now = Date.now()) {
  const model = buildModel(now);
  const open = model.find((entry) => entry.key === 'open');
  const account = (key) => {
    const { id, email, displayName, city } = user(key);
    return { id, email, displayName, city, roles: ['BUYER', 'SELLER'], cardVerified: false, pendingPayments: [] };
  };
  const declined = model.find((entry) => entry.key === 'paymentDeclined').auction;
  const pendingPayment = {
    auctionId: declined.id,
    title: declined.title,
    amount: declined.finalPrice,
    deadline: new Date(now + 23 * 3_600_000).toISOString(),
    paymentStatus: 'FAILED',
  };
  const session = (key) => ({ token: 'mock-token-not-valid-in-any-environment', user: account(key) });
  const named = (pick) => Object.fromEntries(model.map((entry) => [entry.key, pick(entry)]));
  const bidder = user(data.signedIn);
  const newBid = {
    id: uuid('c', 999),
    auctionId: open.auction.id,
    bidderId: bidder.id,
    bidderName: bidder.displayName,
    amount: open.auction.currentPrice + MINIMUM_RAISE,
    status: 'ACCEPTED',
    idempotencyKey: '3f6c2b1e-8a4d-4c1f-9b7e-2d5a6e8f0c13',
    createdAt: new Date(now).toISOString(),
  };
  const byClosing = [...model].sort((a, b) => a.auction.closesAt.localeCompare(b.auction.closesAt));
  const list = (keep) => byClosing.map((entry) => entry.auction).filter(keep);
  return {
    register: { 201: { ana: session('ana') } },
    login: { 200: { [data.signedIn]: session(data.signedIn) } },
    me: {
      200: {
        [data.signedIn]: account(data.signedIn),
        pendingPayment: { ...account(data.signedIn), cardVerified: true, pendingPayments: [pendingPayment] },
      },
    },
    listAuctions: {
      200: {
        all: list(() => true),
        open: list((auction) => auction.status === 'OPEN'),
        closed: list((auction) => auction.status === 'CLOSED'),
        empty: [],
      },
    },
    // The closest first (GPW-153): the mock does not compare meanings.
    searchAuctionsByMeaning: { 200: { open: list((auction) => auction.status === 'OPEN'), empty: [] } },
    createAuction: { 201: { published: model.find((entry) => entry.key === 'openNoBids').auction } },
    getAuction: { 200: named((entry) => entry.auction) },
    bidHistory: { 200: named((entry) => [...entry.bids].reverse()) },
    placeBid: { 200: { retry: newBid }, 201: { accepted: newBid } },
    receiveStripeEvent: {
      200: {
        applied: { received: true, result: 'APPLIED' },
        duplicate: { received: true, result: 'DUPLICATE' },
        ignored: { received: true, result: 'IGNORED' },
      },
    },
  };
}
