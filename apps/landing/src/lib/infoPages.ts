// Reads the informational pages from Strapi (apps/cms), only while Astro builds the site. The CMS has
// no public address yet, so CMS_URL is optional: without it the site uses the sample pages (GPW-69).

export const CMS_URL = process.env.CMS_URL;

const TIMEOUT_MS = 10_000;

/** The published pages as Strapi sends them. The schema of the collection checks their fields. */
export async function fetchInfoPages(cmsUrl: string): Promise<Record<string, unknown>[]> {
  const url = new URL('/api/info-pages', cmsUrl);
  url.search = new URLSearchParams({ populate: 'sections', 'pagination[pageSize]': '100' }).toString();

  const response = await fetch(url, { signal: AbortSignal.timeout(TIMEOUT_MS) });
  if (!response.ok) throw new Error(`the CMS answered HTTP ${response.status}`);

  const { data } = (await response.json()) as { data: Record<string, unknown>[] };
  if (data.length === 0) throw new Error('the CMS has no published info pages');
  return data;
}
