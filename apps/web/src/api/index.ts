import type { AuctionApi } from './client';
import { createHttpApi } from './http/httpApi';
import { apiBaseUrl, createHttpClient } from './http/httpClient';
import { brokerUrl, createRealtime } from './http/realtime';
import { createMockApi } from './mock/mockApi';
import { useSessionStore } from '../stores/session';

// "mock" (default): the in-browser Sprint 1 prototype. "http": the REST and STOMP API of apps/api
// (GPW-99, GPW-100, GPW-101).
export const apiMode: 'mock' | 'http' = import.meta.env.VITE_API_MODE === 'http' ? 'http' : 'mock';

/** True while the app runs on sample data, so the screens can show the prototype-only controls. */
export const isDemo = apiMode === 'mock';

function createApi(): AuctionApi {
  if (apiMode === 'mock') return createMockApi();
  const baseUrl = apiBaseUrl(window.location.origin, import.meta.env.VITE_API_BASE_URL);
  const http = createHttpClient({ baseUrl, onUnauthorized: (token) => useSessionStore.getState().expire(token) });
  return createHttpApi(http, createRealtime(brokerUrl(baseUrl, window.location)));
}

export const api: AuctionApi = createApi();

export type { AuctionApi, NewCardAnswer } from './client';
export * from './types';
