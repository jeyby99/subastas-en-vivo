// Why a bid failed, as the room shows it (GPW-76).
import { isApiError } from '../api/types';
import { formatPrice } from './format';

export interface BidErrorView {
  /** Spanish sentence for the buyer. Never carries a status code, a path or a stack trace. */
  text: string;
  /** Lowest valid amount when the server answered BID_TOO_LOW with it; otherwise null. */
  minimum: number | null;
}

/** Shown for anything that is not a contract error: network failure, 5xx, a body we do not know. */
export const GENERIC_BID_ERROR = 'No pudimos enviar tu puja. Intenta de nuevo.';

/**
 * Turns the error of a bid attempt into what the room shows. Contract errors already carry the Spanish
 * text of their code (httpClient.ts); any other error is replaced by one generic sentence, because its
 * message is meant for developers.
 */
export function describeBidError(error: unknown): BidErrorView {
  if (!isApiError(error)) return { text: GENERIC_BID_ERROR, minimum: null };
  const minimum = Number(error.params?.minimum);
  if (error.code === 'BID_TOO_LOW' && error.params?.minimum != null && Number.isFinite(minimum)) {
    return { text: `Tu puja es menor que la puja mínima de ${formatPrice(minimum)}.`, minimum };
  }
  return { text: error.message, minimum: null };
}
