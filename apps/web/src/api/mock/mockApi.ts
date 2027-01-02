// In-browser stand-in for the Spring Boot API, used by the Sprint 1 prototype.
//
// How it mirrors the real server:
// - State is "committed" to localStorage, so every tab of the same browser sees the same auctions.
// - Every write runs inside one Web Lock, like the row lock (SELECT ... FOR UPDATE) of ADR-0002,
//   so two tabs bidding at the same moment are processed one after the other.
// - Events are published only after the write is saved, through a BroadcastChannel that plays the
//   role of the STOMP topics /topic/auctions/{id}/price|bids|status.

import type { AuctionApi } from '../client';
import type { Auction, AuctionEvent, Bid, NewAuction, Registration, Session, User } from '../types';
import { randomId } from '../../lib/webCrypto';
import * as engine from './engine';
import { createSeed, hashPassword } from './seed';

// Bump the version when the sample data changes, so browsers with old data reseed.
const STATE_KEY = 'live-auctions.mock.state.v3';
const SESSIONS_KEY = 'live-auctions.mock.sessions.v1';
const LOCK_NAME = 'live-auctions.mock.write';
const CHANNEL_NAME = 'live-auctions.mock.events';
const LATENCY_MS = 350;

type Listener = (event: AuctionEvent) => void;

function delay(ms = LATENCY_MS) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function clone<T>(value: T): T {
  return structuredClone(value);
}

function publicUser(user: engine.StoredUser, state?: engine.State): User {
  const { passwordHash: _ignored, ...rest } = user;
  return { ...rest, pendingPayments: state ? engine.pendingPayments(state, user.id) : [] };
}

export interface MockOptions {
  storage?: Storage;
  latencyMs?: number;
  now?: () => number;
}

export function createMockApi(options: MockOptions = {}): AuctionApi {
  const storage = options.storage ?? window.localStorage;
  const latency = options.latencyMs ?? LATENCY_MS;
  const now = options.now ?? (() => Date.now());
  const listeners = new Set<Listener>();
  const channel = typeof BroadcastChannel === 'undefined' ? null : new BroadcastChannel(CHANNEL_NAME);
  let localQueue: Promise<unknown> = Promise.resolve();

  channel?.addEventListener('message', (message: MessageEvent<AuctionEvent>) => {
    listeners.forEach((listener) => listener(message.data));
  });

  function emit(events: AuctionEvent[]) {
    for (const event of events) {
      listeners.forEach((listener) => listener(event));
      channel?.postMessage(event);
    }
  }

  async function load(): Promise<engine.State> {
    const raw = storage.getItem(STATE_KEY);
    if (raw) return JSON.parse(raw) as engine.State;
    const seed = await createSeed(now());
    storage.setItem(STATE_KEY, JSON.stringify(seed));
    return seed;
  }

  /** Serializes writes across tabs (Web Locks) or, as a fallback, inside this tab. */
  function withLock<T>(work: () => Promise<T>): Promise<T> {
    if (typeof navigator !== 'undefined' && navigator.locks) {
      return navigator.locks.request(LOCK_NAME, work) as Promise<T>;
    }
    const run = localQueue.then(work, work);
    localQueue = run.catch(() => undefined);
    return run;
  }

  /** Runs a change against the latest saved state, saves it, then publishes its events. */
  async function transaction<T>(change: (state: engine.State) => engine.Result<T>): Promise<T> {
    const { value, events } = await withLock(async () => {
      const state = await load();
      const result = change(state);
      storage.setItem(STATE_KEY, JSON.stringify(state));
      return result;
    });
    emit(events);
    return clone(value);
  }

  function sessions(): Record<string, string> {
    return JSON.parse(storage.getItem(SESSIONS_KEY) ?? '{}') as Record<string, string>;
  }

  async function userFor(token: string): Promise<engine.StoredUser> {
    const userId = sessions()[token];
    const state = await load();
    return state.users.find((user) => user.id === userId) ?? engine.fail('UNAUTHORIZED', 'Inicia sesión para continuar.');
  }

  function openSession(user: engine.StoredUser, state?: engine.State): Session {
    const token = `token-${randomId()}`;
    storage.setItem(SESSIONS_KEY, JSON.stringify({ ...sessions(), [token]: user.id }));
    return { token, user: publicUser(user, state) };
  }

  return {
    async register(input: Registration) {
      await delay(latency);
      const email = input.email.trim().toLowerCase();
      if (input.password.length < 8) engine.fail('VALIDATION_ERROR', 'La contraseña debe tener al menos 8 caracteres.');
      const passwordHash = await hashPassword(input.password);
      const user = await transaction((state) => {
        if (state.users.some((existing) => existing.email === email)) {
          engine.fail('EMAIL_TAKEN', 'Ya existe una cuenta con ese correo.');
        }
        const created: engine.StoredUser = {
          id: engine.nextId(state, 'user'),
          email,
          displayName: input.displayName.trim(),
          city: input.city.trim() || 'Quito',
          roles: ['BUYER', 'SELLER'],
          // The real app verifies the card with the payment provider (Stripe) during sign-up.
          cardVerified: true,
          passwordHash,
        };
        state.users.push(created);
        return { value: created, events: [] };
      });
      return openSession(user);
    },

    // The prototype has no Stripe.
    async startCardRegistration() {
      return engine.fail('PAYMENTS_UNAVAILABLE', 'El prototipo no registra tarjetas.');
    },

    async login(email, password) {
      await delay(latency);
      const state = await load();
      const passwordHash = await hashPassword(password);
      const user = state.users.find(
        (candidate) => candidate.email === email.trim().toLowerCase() && candidate.passwordHash === passwordHash,
      );
      if (!user) engine.fail('INVALID_CREDENTIALS', 'Correo o contraseña incorrectos.');
      return openSession(user, state);
    },

    async me(token) {
      const user = await userFor(token);
      return publicUser(user, await load());
    },

    async listAuctions() {
      await delay(latency / 2);
      const state = await load();
      return clone(state.auctions);
    },

    async getAuction(id) {
      await delay(latency / 2);
      return clone(engine.findAuction(await load(), id));
    },

    async bidHistory(id) {
      const state = await load();
      return clone(
        state.bids
          .filter((bid) => bid.auctionId === id)
          .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt)),
      );
    },

    async auctionsBidOn(userId) {
      const { bids } = await load();
      return [...new Set(bids.filter((bid) => bid.bidderId === userId).map((bid) => bid.auctionId))];
    },

    async createAuction(token, input: NewAuction, idempotencyKey): Promise<Auction> {
      await delay(latency);
      const seller = await userFor(token);
      return transaction((state) => engine.createAuction(state, seller, input, now(), idempotencyKey));
    },

    /** Always the same text: the prototype has no AI, and the photo does not leave the browser (GPW-152). */
    async suggestText(token) {
      await delay(latency);
      await userFor(token);
      return { title: 'Artículo de la foto', description: 'Texto de ejemplo: cuenta aquí el estado, los accesorios y los detalles.' };
    },

    async placeBid(token, auctionId, amount, idempotencyKey): Promise<Bid> {
      await delay(latency);
      const bidder = await userFor(token);
      return transaction((state) =>
        engine.placeBid(state, { auctionId, bidder: publicUser(bidder), amount, idempotencyKey, now: now() }),
      );
    },

    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },

    // Every tab of the mock already receives every event over its BroadcastChannel.
    watchAuction() {
      return () => undefined;
    },

    // The mock has no connection of its own: the room still sees the browser going offline.
    watchConnection() {
      return () => undefined;
    },

    async simulateRivalBid(auctionId) {
      await delay(latency);
      return transaction((state) => engine.rivalBid(state, auctionId, now()));
    },

    async closeNow(auctionId) {
      await transaction((state) => {
        const current = now();
        engine.findAuction(state, auctionId).closesAt = new Date(current).toISOString();
        return engine.closeDueAuctions(state, current);
      });
    },

    async simulatePayment(auctionId) {
      await delay(latency);
      await transaction((state) => engine.simulatePayment(state, auctionId));
    },

    async simulateDeclinedPayment(auctionId) {
      await delay(latency);
      await transaction((state) => engine.declinePayment(state, auctionId, now()));
    },

    async endPaymentWindow(auctionId) {
      await transaction((state) => {
        const payment = state.payments?.[auctionId] ?? engine.fail('NOT_FOUND', 'No hay un pago pendiente.');
        payment.deadline = new Date(now()).toISOString();
        return engine.settlePayments(state, now());
      });
    },

    async simulateNewCard(token, answer) {
      await delay(latency);
      const { id } = await userFor(token);
      await transaction((state) => engine.chargeNewCard(state, id, answer, now()));
    },

    async closeDueAuctions() {
      await transaction((state) => {
        const closed = engine.closeDueAuctions(state, now());
        const settled = engine.settlePayments(state, now());
        return { value: closed.value, events: [...closed.events, ...settled.events] };
      });
    },

    async resetDemo() {
      await withLock(async () => {
        storage.removeItem(STATE_KEY);
        await load();
      });
      emit([{ type: 'created', auctionId: '*', version: 0 }]);
    },
  };
}
