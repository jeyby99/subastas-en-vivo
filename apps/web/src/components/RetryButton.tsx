import { retryAt } from '../lib/loadError';
import { useNow } from '../lib/queries';

interface RetryButtonProps {
  /** The error of the query, and when it failed (`errorUpdatedAt`). */
  error: unknown;
  failedAt: number;
  small?: boolean;
  onRetry: () => void;
}

/** "Reintentar" for a load that failed. Over the request limit (GPW-226) it waits as long as the API asks. */
export function RetryButton({ error, failedAt, small = false, onRetry }: RetryButtonProps) {
  const waiting = useNow() < retryAt(error, failedAt);
  return (
    <button className={`btn btn-secondary${small ? ' btn-sm' : ''}`} type="button" disabled={waiting} onClick={onRetry}>
      Reintentar
    </button>
  );
}
