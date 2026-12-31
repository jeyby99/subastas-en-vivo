import { isApiError } from '../api/types';

/**
 * Text for a screen that could not load its data. Over the request limit (GPW-226) nothing is broken:
 * the message of the API client says how many seconds to wait. A whole classroom shares one address and
 * its limit, so this happens to people who did nothing wrong.
 */
export function loadErrorText(error: unknown, fallback: string): string {
  return isApiError(error) && error.code === 'TOO_MANY_REQUESTS' ? error.message : fallback;
}

/** When a failed load may be asked again: at once, or after the wait that the API gives over the limit. */
export function retryAt(error: unknown, failedAt: number): number {
  const seconds = isApiError(error) && error.code === 'TOO_MANY_REQUESTS' ? Number(error.params?.retryAfterSeconds) : 0;
  return seconds > 0 ? failedAt + seconds * 1000 : failedAt;
}

/** The API already answered: the same request gives the same error, and it also counts for the limit. */
export function retryLoad(failures: number, error: unknown): boolean {
  return failures < 3 && !isApiError(error);
}
