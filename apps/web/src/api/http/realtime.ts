import { Client, type IMessage } from '@stomp/stompjs';
import type { AuctionEvent } from '../types';

/** The part of the @stomp/stompjs client this module uses, so tests can pass a fake one. */
export type StompConnection = Pick<Client, 'activate' | 'deactivate' | 'subscribe' | 'connected' | 'onConnect'>;

export interface Realtime {
  /** Receives the events of every watched auction. Returns a function that stops it. */
  subscribe(listener: (event: AuctionEvent) => void): () => void;
  /**
   * Receives the events of one auction until the returned function is called. `onResync` runs each time
   * the subscription starts on a new connection, so the caller reloads what it may have missed.
   */
  watchAuction(auctionId: string, onResync: () => void): () => void;
}

/** Topics of one auction (docs/api/openapi.yaml, "Realtime"). */
const TOPICS = ['price', 'bids', 'status'] as const;
const EVENT_TYPES = new Set<string>(['price', 'bid', 'status', 'created']);

/**
 * STOMP endpoint of the API. The browser uses its own origin, where Nginx (or the Vite proxy) sends
 * /ws to the API; the Android and desktop apps use the API address they were built with.
 */
export function brokerUrl(baseUrl: string, page: Pick<Location, 'protocol' | 'host'>): string {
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
    // Tries again every 5 s after a drop; heartbeats keep proxies and load balancers from closing it.
    reconnectDelay: 5000,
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
  let connection: StompConnection | null = null;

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
    stomp.onConnect = () => {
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
          void closing.deactivate();
        }
      };
    },
  };
}
