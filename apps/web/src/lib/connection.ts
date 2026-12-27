// Whether the room can trust what it shows (GPW-78).
import { useEffect, useState } from 'react';
import { api } from '../api';

/**
 * True while the browser has a network and the realtime connection is up. The browser `offline` event
 * comes at once when the network goes; the realtime drop covers a network that is up but cannot reach
 * the API. It starts as true: a connection still being opened is not a drop.
 */
export function useOnline(): boolean {
  const [browserOnline, setBrowserOnline] = useState(() => navigator.onLine);
  const [realtimeUp, setRealtimeUp] = useState(true);

  useEffect(() => {
    const online = () => setBrowserOnline(true);
    const offline = () => setBrowserOnline(false);
    window.addEventListener('online', online);
    window.addEventListener('offline', offline);
    const stop = api.watchConnection(setRealtimeUp);
    return () => {
      window.removeEventListener('online', online);
      window.removeEventListener('offline', offline);
      stop();
    };
  }, []);

  return browserOnline && realtimeUp;
}
