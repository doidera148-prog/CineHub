/* Cache apenas do shell estático do mesmo domínio. Nunca cacheia APIs, addons,
 * respostas personalizadas, credenciais, streams ou mídia. */
const CACHE_PREFIX = 'cinehub-pwa-shell-';
const CACHE_NAME = `${CACHE_PREFIX}v1`;
const SHELL_ASSETS = [
  './',
  './index.html',
  './style.css',
  './accessibility.css',
  './remote-navigation.css',
  './google-tv.css',
  './vendor/video-js.min.css',
  './vendor/video.min.js',
  './lib.js',
  './telemetry.js',
  './pwa.js',
  './app.js',
  './torrent-playback.js',
  './kodi.js',
  './tv-mode.js',
  './remote-navigation.js',
  './accessibility.js',
  './icons/pwa-icon.svg',
];

self.addEventListener('install', (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE_NAME);
    await cache.addAll(SHELL_ASSETS);
    await self.skipWaiting();
  })());
});

self.addEventListener('activate', (event) => {
  event.waitUntil((async () => {
    const keys = await caches.keys();
    await Promise.all(keys.filter((key) => key.startsWith(CACHE_PREFIX) && key !== CACHE_NAME)
      .map((key) => caches.delete(key)));
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;

  if (request.mode === 'navigate') {
    event.respondWith((async () => {
      try {
        const response = await fetch(request);
        if (response.ok) {
          const cache = await caches.open(CACHE_NAME);
          await cache.put('./index.html', response.clone());
        }
        return response;
      } catch {
        return (await caches.match('./index.html')) || Response.error();
      }
    })());
    return;
  }

  const isShellAsset = ['script', 'style', 'font', 'image'].includes(request.destination);
  if (!isShellAsset) return;

  event.respondWith((async () => {
    const cache = await caches.open(CACHE_NAME);
    const cached = await cache.match(request);
    if (cached) return cached;
    try {
      const response = await fetch(request);
      if (response.ok && response.type === 'basic') await cache.put(request, response.clone());
      return response;
    } catch {
      return Response.error();
    }
  })());
});
