// Reads auctions from the public Live Auctions API. It runs only while Astro builds the site: the
// browser never calls the API, so the page stays online even when the API is down.

export const AUCTIONS_API_URL = process.env.AUCTIONS_API_URL ?? 'https://grupo2qa.programacionwebuce.net';

const MAX_AUCTIONS = 6;
const TIMEOUT_MS = 10_000;

export interface ShowcaseAuction {
  id: string;
  title: string;
  category: string;
  startingPrice: number;
  imageUrl: string;
}

interface ApiAuction extends Omit<ShowcaseAuction, 'imageUrl'> {
  imageUrl: string | null;
  createdAt: string;
}

const request = (url: string | URL, method = 'GET') =>
  fetch(url, { method, signal: AbortSignal.timeout(TIMEOUT_MS) });

// Sellers type the photo address, so only photos served by our own site are shown.
const isOwnPhoto = (imageUrl: string | null, origin: string): imageUrl is string =>
  imageUrl !== null && URL.canParse(imageUrl) && new URL(imageUrl).origin === origin;

async function loads(imageUrl: string): Promise<boolean> {
  try {
    return (await request(imageUrl, 'HEAD')).ok;
  } catch {
    return false;
  }
}

export async function fetchShowcase(apiUrl: string): Promise<ShowcaseAuction[]> {
  const response = await request(new URL('/api/auctions', apiUrl));
  if (!response.ok) throw new Error(`the auctions API answered HTTP ${response.status}`);

  const { origin } = new URL(apiUrl);
  const candidates = ((await response.json()) as ApiAuction[])
    .flatMap(({ id, title, category, startingPrice, imageUrl, createdAt }) =>
      isOwnPhoto(imageUrl, origin) ? [{ createdAt, auction: { id, title, category, startingPrice, imageUrl } }] : [],
    )
    .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
    .slice(0, MAX_AUCTIONS)
    .map(({ auction }) => auction);

  const available = await Promise.all(candidates.map(({ imageUrl }) => loads(imageUrl)));
  return candidates.filter((_, index) => available[index]);
}
