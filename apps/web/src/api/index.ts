import type { AuctionApi } from './client';
import { createHttpApi } from './http/httpApi';
import { apiBaseUrl, createHttpClient } from './http/httpClient';
import { createMockApi } from './mock/mockApi';

// "mock" (default): the in-browser Sprint 1 prototype. "http": the REST API of apps/api (GPW-100),
// with sign-in (GPW-99) and bids over STOMP (GPW-101) still to be connected.
export const apiMode: 'mock' | 'http' = import.meta.env.VITE_API_MODE === 'http' ? 'http' : 'mock';

/** True while the app runs on sample data, so the screens can show the prototype-only controls. */
export const isDemo = apiMode === 'mock';

export const api: AuctionApi =
  apiMode === 'http'
    ? createHttpApi(createHttpClient({ baseUrl: apiBaseUrl(window.location.origin, import.meta.env.VITE_API_BASE_URL) }))
    : createMockApi();

export type { AuctionApi } from './client';
export * from './types';
