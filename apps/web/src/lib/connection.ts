// Whether a screen can trust what it shows (GPW-78).
import { useEffect, useState } from 'react';
import { api } from '../api';
import { useLiveStore } from '../stores/live';

let screens = 0;
let stop: (() => void) | undefined;

/** One listener for the whole app (GPW-231): it writes in the `live` store and every screen reads from there. */
function listen(): () => void {
  screens += 1;
  if (screens === 1) stop = api.watchConnection((up) => useLiveStore.getState().setRealtimeUp(up));
  return () => {
    screens -= 1;
    if (screens > 0) return;
    stop?.();
    // Nobody is told about the next change, so the last one says nothing any more.
    useLiveStore.getState().setRealtimeUp(true);
  };
}

/**
 * True while the browser has a network and the realtime connection is up. The browser `offline` event
 * comes at once when the network goes; the realtime drop covers a network that is up but cannot reach
 * the API. It starts as true: a connection still being opened is not a drop.
 */
export function useOnline(): boolean {
  const [browserOnline, setBrowserOnline] = useState(() => navigator.onLine);
  const realtimeUp = useLiveStore((state) => state.realtimeUp);

  useEffect(() => {
    const online = () => setBrowserOnline(true);
    const offline = () => setBrowserOnline(false);
    window.addEventListener('online', online);
    window.addEventListener('offline', offline);
    const leave = listen();
    return () => {
      window.removeEventListener('online', online);
      window.removeEventListener('offline', offline);
      leave();
    };
  }, []);

  return browserOnline && realtimeUp;
}
