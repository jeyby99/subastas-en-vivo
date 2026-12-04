// A fake backend that lives in memory, so the demo runs without the Spring Boot API.
// Every function waits a little, like a real network call, and counts how often it is called.

export interface Auction {
  id: number;
  title: string;
  currentPrice: number;
  bids: number;
}

const MIN_INCREMENT = 5;

const auctions: Auction[] = [
  { id: 1, title: 'Vintage film camera', currentPrice: 100, bids: 3 },
  { id: 2, title: 'Acoustic guitar', currentPrice: 240, bids: 7 },
  { id: 3, title: 'Mountain bike', currentPrice: 410, bids: 2 },
];

export const serverStats = { requests: 0 };

const delay = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

export async function fetchAuctions(): Promise<Auction[]> {
  serverStats.requests += 1;
  await delay(500);
  return auctions.map((auction) => ({ ...auction }));
}

export async function fetchAuction(id: number): Promise<Auction> {
  serverStats.requests += 1;
  await delay(400);
  const auction = auctions.find((item) => item.id === id);
  if (!auction) throw new Error(`Auction ${id} does not exist.`);
  return { ...auction };
}

export async function placeBid(id: number, amount: number): Promise<Auction> {
  serverStats.requests += 1;
  await delay(600);
  const auction = auctions.find((item) => item.id === id);
  if (!auction) throw new Error(`Auction ${id} does not exist.`);
  // The server always checks the rule, even if the UI already did.
  if (amount < auction.currentPrice + MIN_INCREMENT) {
    throw new Error(`Someone bid first. The minimum is now $${auction.currentPrice + MIN_INCREMENT}.`);
  }
  auction.currentPrice = amount;
  auction.bids += 1;
  return { ...auction };
}

// Another bidder raises a random auction every 6 seconds. The UI only sees it
// when TanStack Query fetches again, which is the point of the demo.
setInterval(() => {
  const auction = auctions[Math.floor(Math.random() * auctions.length)];
  auction.currentPrice += MIN_INCREMENT;
  auction.bids += 1;
}, 6000);
