import type { AuctionApi } from './client';
import { createMockApi } from './mock/mockApi';

// Sprint 1 ships only the in-browser mock. Sprint 2 adds an HTTP + STOMP adapter for apps/api
// that implements the same AuctionApi interface and is selected with VITE_API_MODE=http.
const mode = import.meta.env.VITE_API_MODE ?? 'mock';
if (mode !== 'mock') {
  console.warn(`VITE_API_MODE=${mode} is not available yet; using the in-browser mock API.`);
}

export const api: AuctionApi = createMockApi();
export type { AuctionApi } from './client';
export * from './types';
