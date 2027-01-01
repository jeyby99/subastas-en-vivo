import type { IMessage } from '@stomp/stompjs';
import { describe, expect, it, vi } from 'vitest';
import { brokerUrl, createRealtime, parseEvent, type StompConnection } from './realtime';

/** A STOMP client that the test connects and drops by hand. */
function fakeStomp() {
  const handlers = new Map<string, (message: IMessage) => void>();
  const unsubscribed: string[] = [];
  const stomp = {
    connected: false,
    onConnect: () => undefined,
    onWebSocketClose: () => undefined,
    activate: vi.fn(),
    deactivate: vi.fn().mockResolvedValue(undefined),
    subscribe: vi.fn((destination: string, handler: (message: IMessage) => void) => {
      handlers.set(destination, handler);
      return { id: destination, unsubscribe: () => unsubscribed.push(destination) };
    }),
  };
  return {
    stomp,
    handlers,
    unsubscribed,
    connect() {
      stomp.connected = true;
      handlers.clear();
      (stomp.onConnect as () => void)();
    },
    drop() {
      stomp.connected = false;
      (stomp.onWebSocketClose as () => void)();
    },
    send(destination: string, body: unknown) {
      handlers.get(destination)?.({ body: JSON.stringify(body) } as IMessage);
    },
  };
}

function setup() {
  const fake = fakeStomp();
  const connect = vi.fn((_url: string) => fake.stomp as unknown as StompConnection);
  return { fake, connect, realtime: createRealtime('ws://host/ws', connect) };
}

const price = { type: 'price', auctionId: 'a1', currentPrice: 250, bidCount: 4, leaderId: 'u2', version: 7 };

/** The desktop app: app://web is not a special scheme, so `new URL` gives it no origin. */
const APP_PAGE = { origin: 'app://web', protocol: 'app:', host: 'web' };

function page(origin: string) {
  const { protocol, host } = new URL(origin);
  return { origin, protocol, host };
}

describe('brokerUrl', () => {
  it('uses the page origin in the browser, with wss on https', () => {
    expect(brokerUrl({}, page('https://qa.example'))).toBe('wss://qa.example/ws');
    expect(brokerUrl({}, page('http://127.0.0.1:5173'))).toBe('ws://127.0.0.1:5173/ws');
  });

  it('stays on the page origin in the browser, even with other addresses in the build (GPW-205)', () => {
    const addresses = { app: 'https://gw.example/qa', ws: 'https://other.example' };
    expect(brokerUrl(addresses, page('https://qa.example'))).toBe('wss://qa.example/ws');
  });

  it('uses the domain in the apps, because the API Gateway does not carry WebSockets (GPW-205)', () => {
    const addresses = { app: 'https://gw.example/qa', ws: 'https://qa.example/' };
    expect(brokerUrl(addresses, page('https://localhost'))).toBe('wss://qa.example/ws');
    expect(brokerUrl(addresses, APP_PAGE)).toBe('wss://qa.example/ws');
  });

  it('uses the API address in the apps when there is no other one', () => {
    expect(brokerUrl({ app: 'https://qa.example/' }, page('https://localhost'))).toBe('wss://qa.example/ws');
    expect(brokerUrl({ app: 'http://10.0.2.2:8081', ws: '' }, APP_PAGE)).toBe('ws://10.0.2.2:8081/ws');
  });
});

describe('parseEvent', () => {
  it('reads a known event', () => {
    expect(parseEvent(JSON.stringify(price))).toEqual(price);
  });

  it('drops bodies that are not events', () => {
    expect(parseEvent('not json')).toBeNull();
    expect(parseEvent('null')).toBeNull();
    expect(parseEvent(JSON.stringify({ ...price, type: 'other' }))).toBeNull();
    expect(parseEvent(JSON.stringify({ ...price, version: '7' }))).toBeNull();
    expect(parseEvent(JSON.stringify({ ...price, auctionId: 1 }))).toBeNull();
  });
});

describe('createRealtime', () => {
  it('connects only when the first auction is watched', () => {
    const { connect, fake, realtime } = setup();

    realtime.subscribe(vi.fn());
    expect(connect).not.toHaveBeenCalled();

    realtime.watchAuction('a1', vi.fn());
    expect(connect).toHaveBeenCalledWith('ws://host/ws');
    expect(fake.stomp.activate).toHaveBeenCalledTimes(1);
  });

  it('subscribes to the price, bids and status topics on connect and resyncs the room', () => {
    const { fake, realtime } = setup();
    const onResync = vi.fn();

    realtime.watchAuction('a1', onResync);
    fake.connect();

    expect([...fake.handlers.keys()]).toEqual([
      '/topic/auctions/a1/price',
      '/topic/auctions/a1/bids',
      '/topic/auctions/a1/status',
    ]);
    expect(onResync).toHaveBeenCalledTimes(1);
  });

  it('delivers the events of watched auctions to every listener and drops unknown messages', () => {
    const { fake, realtime } = setup();
    const first = vi.fn();
    const second = vi.fn();
    realtime.subscribe(first);
    const stopSecond = realtime.subscribe(second);
    realtime.watchAuction('a1', vi.fn());
    fake.connect();

    fake.send('/topic/auctions/a1/price', price);
    stopSecond();
    fake.send('/topic/auctions/a1/price', { ...price, version: 8 });
    fake.send('/topic/auctions/a1/price', { hello: 'world' });

    expect(first).toHaveBeenCalledTimes(2);
    expect(first).toHaveBeenCalledWith(price);
    expect(second).toHaveBeenCalledTimes(1);
  });

  it('subscribes at once, without a resync, when the connection is already up', () => {
    const { fake, realtime } = setup();
    realtime.watchAuction('a1', vi.fn());
    fake.connect();
    const onResync = vi.fn();

    realtime.watchAuction('a2', onResync);

    expect(fake.handlers.has('/topic/auctions/a2/price')).toBe(true);
    expect(onResync).not.toHaveBeenCalled();
  });

  it('subscribes once per auction, however many rooms watch it', () => {
    const { fake, realtime } = setup();
    realtime.watchAuction('a1', vi.fn());
    const stopSecond = realtime.watchAuction('a1', vi.fn());
    fake.connect();

    expect(fake.stomp.subscribe).toHaveBeenCalledTimes(3);
    stopSecond();
    expect(fake.unsubscribed).toEqual([]);
  });

  it('subscribes again and resyncs every room after a dropped connection comes back', () => {
    const { fake, realtime } = setup();
    const onResync = vi.fn();
    realtime.watchAuction('a1', onResync);
    fake.connect();

    fake.drop();
    fake.connect();

    expect(fake.stomp.subscribe).toHaveBeenCalledTimes(6);
    expect(onResync).toHaveBeenCalledTimes(2);
  });

  it('tells the connection listeners when the connection drops and comes back (GPW-78)', () => {
    const { fake, realtime } = setup();
    const listener = vi.fn();
    realtime.watchConnection(listener);
    realtime.watchAuction('a1', () => undefined);

    fake.connect();
    fake.drop();
    fake.drop();
    fake.connect();

    expect(listener.mock.calls.map(([up]) => up)).toEqual([true, false, true]);
  });

  it('reports a first connection that never opens, and the one after a close on purpose (GPW-78)', () => {
    const { fake, realtime } = setup();
    const listener = vi.fn();
    realtime.watchConnection(listener);
    const stopWatching = realtime.watchAuction('a1', () => undefined);

    fake.drop();
    expect(listener.mock.calls.map(([up]) => up)).toEqual([false]);

    fake.connect();
    stopWatching();
    realtime.watchAuction('a1', () => undefined);
    fake.drop();
    expect(listener.mock.calls.map(([up]) => up)).toEqual([false, true, false]);
  });

  it('tells a room that opens while the connection is down (GPW-78)', () => {
    const { fake, realtime } = setup();
    realtime.watchAuction('a1', () => undefined);
    fake.connect();
    fake.drop();
    const listener = vi.fn();

    realtime.watchConnection(listener);

    expect(listener.mock.calls.map(([up]) => up)).toEqual([false]);
  });

  it('does not report a drop when it closes the connection because nobody watches', () => {
    const { fake, realtime } = setup();
    const listener = vi.fn();
    const stopListening = realtime.watchConnection(listener);
    const stopWatching = realtime.watchAuction('a1', () => undefined);
    fake.connect();

    stopWatching();
    fake.drop();
    stopListening();
    fake.connect();

    expect(listener.mock.calls.map(([up]) => up)).toEqual([true]);
  });

  it('unsubscribes from an auction nobody watches and closes the connection after the last one', () => {
    const { fake, realtime } = setup();
    const stopA1 = realtime.watchAuction('a1', vi.fn());
    const stopA2 = realtime.watchAuction('a2', vi.fn());
    fake.connect();

    stopA1();
    stopA1();
    expect(fake.unsubscribed).toEqual([
      '/topic/auctions/a1/price',
      '/topic/auctions/a1/bids',
      '/topic/auctions/a1/status',
    ]);
    expect(fake.stomp.deactivate).not.toHaveBeenCalled();

    stopA2();
    expect(fake.stomp.deactivate).toHaveBeenCalledTimes(1);
  });

  it('does not unsubscribe on a connection that is down, and opens a new one for the next watch', () => {
    const { connect, fake, realtime } = setup();
    const stop = realtime.watchAuction('a1', vi.fn());
    fake.connect();
    fake.drop();

    stop();
    realtime.watchAuction('a1', vi.fn());

    expect(fake.unsubscribed).toEqual([]);
    expect(connect).toHaveBeenCalledTimes(2);
  });
});
