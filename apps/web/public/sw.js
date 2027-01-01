const CACHE_PREFIX = 'live-auctions-static-';
const CACHE_NAME = `${CACHE_PREFIX}v2`; // v2: new logo (GPW-244), so nobody keeps the old one
const STATIC_DESTINATIONS = new Set(['font', 'image', 'script', 'style', 'worker']);

self.addEventListener('install', (event) => {
  event.waitUntil(self.skipWaiting());
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(
        keys
          .filter((key) => key.startsWith(CACHE_PREFIX) && key !== CACHE_NAME)
          .map((key) => caches.delete(key)),
      ),
    ).then(() => self.clients.claim()),
  );
});

self.addEventListener('fetch', (event) => {
  const request = event.request;
  const url = new URL(request.url);

  // Only cache same-origin static files. API calls, navigation, sessions and live events stay network-only.
  if (
    request.method !== 'GET' ||
    url.origin !== self.location.origin ||
    !STATIC_DESTINATIONS.has(request.destination)
  ) {
    return;
  }

  event.respondWith(
    caches.open(CACHE_NAME).then(async (cache) => {
      const cached = await cache.match(request);
      if (cached) return cached;

      const response = await fetch(request);
      if (response.ok && response.type === 'basic') {
        await cache.put(request, response.clone());
      }
      return response;
    }),
  );
});
