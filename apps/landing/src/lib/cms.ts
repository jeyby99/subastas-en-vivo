// Small client for the Strapi CMS in apps/cms (GPW-8).
// It runs only on the server, while Astro builds the page; the browser never calls the CMS.

const CMS_URL = import.meta.env.CMS_URL ?? 'http://127.0.0.1:1337';

export interface LandingSection {
  id: number;
  title: string;
  body: string;
  position: number;
}

export interface FeaturedAuction {
  id: number;
  title: string;
  summary: string;
  position: number;
}

// Strapi 5 wraps every list in { data: [...], meta: {...} }
interface StrapiList<T> {
  data: T[];
}

async function readCollection<T>(collection: string): Promise<T[]> {
  const url = new URL(`/api/${collection}?sort=position:asc`, CMS_URL);

  let response: Response;
  try {
    response = await fetch(url);
  } catch {
    throw new Error(`The CMS is not reachable at ${CMS_URL}. Start it with "npm run develop" in apps/cms.`);
  }
  if (!response.ok) {
    throw new Error(`Could not load ${collection} from the CMS: HTTP ${response.status}`);
  }

  const { data } = (await response.json()) as StrapiList<T>;
  return data;
}

export const getLandingSections = () => readCollection<LandingSection>('landing-sections');
export const getFeaturedAuctions = () => readCollection<FeaturedAuction>('featured-auctions');
