import type { HttpClient } from './httpClient';

interface Answer<T> {
  data?: T | null;
  errors?: { message: string }[];
}

/**
 * Reads the catalog with the GraphQL endpoint (GPW-156). It answers 200 also when a query fails, with the reason in
 * `errors`, so here that becomes the plain `Error` that the screens already show as a generic failure.
 */
export async function graphql<T>(http: HttpClient, query: string, variables: Record<string, unknown>): Promise<T> {
  const answer = await http.post<Answer<T> | undefined>('/api/graphql', { body: { query, variables } });
  if (!answer?.data || answer.errors?.length) {
    throw new Error(`The GraphQL query failed: ${answer?.errors?.[0]?.message ?? 'no data'}`);
  }
  return answer.data;
}
