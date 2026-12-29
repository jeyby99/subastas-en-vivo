import { describe, expect, it } from 'vitest';
import { publishKey } from './publishKey';

const input = { title: 'Bike', startingPrice: 100 };
const apiError = (code: string) => ({ code, message: 'x' });

describe('publishKey', () => {
  it('keeps the key after a 502 and a 429, and renews it after the success', () => {
    const key = publishKey();
    const first = key.keyFor(input);
    key.failed(new Error('POST /api/auctions failed with HTTP 502'));
    expect(key.keyFor(input)).toBe(first);
    key.failed(apiError('TOO_MANY_REQUESTS'));
    expect(key.keyFor(input)).toBe(first);
    key.succeeded();
    expect(key.keyFor(input)).not.toBe(first);
  });

  it('keeps the key after a 401, because an earlier try may be saved', () => {
    const key = publishKey();
    const first = key.keyFor(input);
    key.failed(apiError('UNAUTHORIZED'));
    expect(key.keyFor(input)).toBe(first);
  });

  it('renews the key after an error about the data or when the data changes', () => {
    const key = publishKey();
    const first = key.keyFor(input);
    key.failed(apiError('VALIDATION_ERROR'));
    const second = key.keyFor(input);
    expect(second).not.toBe(first);
    key.failed(apiError('IDEMPOTENCY_KEY_REUSED'));
    const third = key.keyFor(input);
    expect(third).not.toBe(second);
    expect(key.keyFor({ ...input, startingPrice: 120 })).not.toBe(third);
  });
});
