import { isApiError, type ErrorCode } from '../api/types';
import { newIdempotencyKey } from './format';

/** Only these say that the data was wrong, so the next try is a new publication. */
const DATA_ERRORS: ReadonlySet<ErrorCode> = new Set(['VALIDATION_ERROR', 'IDEMPOTENCY_KEY_REUSED']);

/**
 * The Idempotency-Key of one publication (GPW-229). The same data keeps its key until the publish
 * succeeds or the server rejects the data. Any other failure (network, 502, 504, 429, 401) may come
 * after an earlier try that was saved, so the retry must send the same key to get that auction back.
 */
export function publishKey() {
  let attempt: { request: string; key: string } | null = null;
  return {
    keyFor(input: object): string {
      const request = JSON.stringify(input);
      if (attempt?.request !== request) attempt = { request, key: newIdempotencyKey() };
      return attempt.key;
    },
    succeeded() {
      attempt = null;
    },
    failed(error: unknown) {
      if (isApiError(error) && DATA_ERRORS.has(error.code)) attempt = null;
    },
  };
}
