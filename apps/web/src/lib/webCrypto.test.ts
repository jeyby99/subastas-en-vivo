import { createHash, webcrypto } from 'node:crypto';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { createSeed } from '../api/mock/seed';
import { randomId, sha256, sha256Hex } from './webCrypto';

const hex = (bytes: Uint8Array) => Buffer.from(bytes).toString('hex');

/** What a plain http:// page on a public IP sees: no crypto.subtle and no crypto.randomUUID. */
function simulateInsecureContext() {
  vi.stubGlobal('crypto', { getRandomValues: webcrypto.getRandomValues.bind(webcrypto) });
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('sha256', () => {
  it('matches the FIPS 180-4 test vectors', () => {
    const encode = (text: string) => new TextEncoder().encode(text);
    expect(hex(sha256(encode('')))).toBe('e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855');
    expect(hex(sha256(encode('abc')))).toBe('ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad');
  });

  it('matches Node for lengths around the 64-byte block boundary', () => {
    for (const length of [55, 56, 63, 64, 65, 119, 120, 1000]) {
      const data = new Uint8Array(length).map((_, i) => (i * 31 + 7) & 0xff);
      expect(hex(sha256(data))).toBe(createHash('sha256').update(data).digest('hex'));
    }
  });
});

describe('without a secure context', () => {
  it('hashes text the same way as crypto.subtle', async () => {
    const expected = await sha256Hex('live-auctions-demo:demo1234');
    simulateInsecureContext();
    expect(await sha256Hex('live-auctions-demo:demo1234')).toBe(expected);
  });

  it('creates UUID v4 values with getRandomValues', () => {
    simulateInsecureContext();
    const ids = new Set(Array.from({ length: 50 }, () => randomId()));
    expect(ids.size).toBe(50);
    for (const id of ids) {
      expect(id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    }
  });

  it('still builds the demo data and its accounts', async () => {
    const secure = await createSeed(0);
    simulateInsecureContext();
    const insecure = await createSeed(0);
    expect(insecure.auctions.length).toBeGreaterThan(0);
    expect(insecure.users.map((user) => user.passwordHash)).toEqual(secure.users.map((user) => user.passwordHash));
  });
});
