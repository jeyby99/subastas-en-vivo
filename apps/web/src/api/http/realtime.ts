import { Client, type IMessage } from '@stomp/stompjs';
import type { AuctionEvent } from '../types';
import { APP_ORIGINS, withoutTrailingSlash } from './httpClient';

/** The part of the @stomp/stompjs client this module uses, so tests can pass a fake one. */
export type StompConnection = Pick<
  Client,
  'activate' | 'deactivate' | 'subscribe' | 'connected' | 'onConnect' | 'onWebSocketClose'
>;

export interface Realtime {
  /** Receives the events of every watched auction. Returns a function that stops it. */
  subscribe(listener: (event: AuctionEvent) => void): () => void;
  /**
   * Receives the events of one auction until the returned function is called. `onResync` runs each time
   * the subscription starts on a new connection, so the caller reloads what it may have missed.
   */
  watchAuction(auctionId: string, onResync: () => void): () => void;
  /**
   * Tells `listener` when the connection of the watched auctions drops or cannot open (false) and when
   * it is up (true), so the room can warn the buyer (GPW-78). Closing it because no room watches anymore
   * is not a drop.
   */
  watchConnection(listener: (up: boolean) => void): () => void;
}

/** Topics of one auction (docs/api/openapi.yaml, "Realtime"). */
const TOPICS = ['price', 'bids', 'status'] as const;
const EVENT_TYPES = new Set<string>(['price', 'bid', 'status', 'created']);

/**
 * STOMP endpoint of the API. The browser always uses its own origin, where Nginx, CloudFront or the Vite
 * proxy sends /ws to the API. The Android and desktop apps use the address they were built with: the
 * domain (VITE_WS_BASE_URL), because the API Gateway does not carry WebSockets (GPW-205), or the API one.
 */
export function brokerUrl(
  addresses: { app?: string; ws?: string },
  page: Pick<Location, 'origin' | 'protocol' | 'host'>,
): string {
  const baseUrl = APP_ORIGINS.includes(page.origin) ? withoutTrailingSlash(addresses.ws || addresses.app || '') : '';
  if (baseUrl) return `${baseUrl.replace(/^http(s?):\/\//i, 'ws$1://')}/ws`;
  return `${page.protocol === 'https:' ? 'wss' : 'ws'}://${page.host}/ws`;
}

/** Reads a message body. Anything that is not a known event is dropped instead of reaching the cache. */
export function parseEvent(body: string): AuctionEvent | null {
  let value: unknown;
  try {
    value = JSON.parse(body);
  } catch {
    return null;
  }
  if (typeof value !== 'object' || value === null) return null;
  const event = value as Partial<Record<'type' | 'auctionId' | 'version', unknown>>;
  if (typeof event.type !== 'string' || !EVENT_TYPES.has(event.type)) return null;
  if (typeof event.auctionId !== 'string' || typeof event.version !== 'number') return null;
  return value as AuctionEvent;
}

function defaultConnection(url: string): StompConnection {
  return new Client({
    brokerURL: url,
    // Tries again every 3 s after a drop, so the room is back within 10 s of the network (GPW-78);
    // heartbeats keep proxies and load balancers from closing it and detect a dead connection.
    reconnectDelay: 3000,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
  });
}

interface Watch {
  auctionId: string;
  onResync(): void;
}

/**
 * One STOMP connection for the whole app, open only while a room watches an auction.
 * @stomp/stompjs reconnects on its own but forgets the subscriptions, so they are made again on each
 * connect, and the rooms reload the state they may have missed while the connection was down.
 */
export function createRealtime(url: string, connect: (url: string) => StompConnection = defaultConnection): Realtime {
  const listeners = new Set<(event: AuctionEvent) => void>();
  const watches = new Set<Watch>();
  const subscriptions = new Map<string, Array<{ unsubscribe(): void }>>();
  const connectionListeners = new Set<(up: boolean) => void>();
  let connection: StompConnection | null = null;
  /** Null until the connection in use opens or fails for the first time. */
  let up: boolean | null = null;

  function setUp(value: boolean) {
    if (up === value) return;
    up = value;
    connectionListeners.forEach((listener) => listener(value));
  }

  function deliver(message: IMessage) {
    const event = parseEvent(message.body);
    if (event) listeners.forEach((listener) => listener(event));
  }

  function subscribeTopics(stomp: StompConnection, auctionId: string) {
    if (subscriptions.has(auctionId)) return;
    subscriptions.set(
      auctionId,
      TOPICS.map((topic) => stomp.subscribe(`/topic/auctions/${auctionId}/${topic}`, deliver)),
    );
  }

  function open(): StompConnection {
    const stomp = connect(url);
    stomp.onWebSocketClose = () => {
      // Only the connection in use counts: the one closed by the last room leaving is not a drop.
      if (connection === stomp) setUp(false);
    };
    stomp.onConnect = () => {
      setUp(true);
      // The subscriptions of a dropped connection are gone on the server.
      subscriptions.clear();
      const current = [...watches];
      current.forEach((watch) => subscribeTopics(stomp, watch.auctionId));
      current.forEach((watch) => watch.onResync());
    };
    stomp.activate();
    return stomp;
  }

  function release(auctionId: string) {
    if ([...watches].some((watch) => watch.auctionId === auctionId)) return;
    const topics = subscriptions.get(auctionId);
    subscriptions.delete(auctionId);
    if (topics && connection?.connected) topics.forEach((topic) => topic.unsubscribe());
  }

  return {
    subscribe(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },

    watchAuction(auctionId, onResync) {
      const watch: Watch = { auctionId, onResync };
      watches.add(watch);
      if (!connection) connection = open();
      else if (connection.connected) subscribeTopics(connection, auctionId);

      return () => {
        if (!watches.delete(watch)) return;
        release(auctionId);
        if (watches.size === 0 && connection) {
          const closing = connection;
          connection = null;
          subscriptions.clear();
          // A close on purpose, not a drop: nobody is told, and the state of the next one is unknown.
          up = null;
          void closing.deactivate();
        }
      };
    },

    watchConnection(listener) {
      connectionListeners.add(listener);
      // A room that opens during a drop must know: the next change may be long after.
      if (up === false) listener(false);
      return () => {
        connectionListeners.delete(listener);
      };
    },
  };
}
