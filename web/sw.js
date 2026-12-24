/* Cache apenas do shell estático explicitamente listado e do mesmo domínio.
 * Nunca cacheia imagens dinâmicas, APIs, addons, credenciais, streams ou mídia. */
const CACHE_PREFIX = "cinehub-pwa-shell-";
const CACHE_NAME = `${CACHE_PREFIX}v4`;
const SHELL_ASSETS = [
    "./",
    "./index.html",
    "./style.css",
    "./accessibility.css",
    "./remote-navigation.css",
    "./google-tv.css",
    "./vendor/video-js.min.css",
    "./vendor/video.min.js",
    "./lib.js",
    "./telemetry.js",
    "./pwa.js",
    "./pwa-local.js",
    "./app.js",
    "./torrent-playback.js",
    "./kodi.js",
    "./tv-mode.js",
    "./remote-navigation.js",
    "./accessibility.js",
    "./icons/Cinehub.svg",
];
const SHELL_ASSET_URLS = new Set(
    SHELL_ASSETS.map((asset) => new URL(asset, self.location.href).href),
);

self.addEventListener("install", (event) => {
    event.waitUntil(
        (async () => {
            const cache = await caches.open(CACHE_NAME);
            await cache.addAll(SHELL_ASSETS);
            await self.skipWaiting();
        })(),
    );
});

self.addEventListener("activate", (event) => {
    event.waitUntil(
        (async () => {
            const keys = await caches.keys();
            await Promise.all(
                keys
                    .filter(
                        (key) =>
                            key.startsWith(CACHE_PREFIX) && key !== CACHE_NAME,
                    )
                    .map((key) => caches.delete(key)),
            );
            await self.clients.claim();
        })(),
    );
});

self.addEventListener("fetch", (event) => {
    const request = event.request;
    if (request.method !== "GET") return;
    const url = new URL(request.url);
    if (url.origin !== self.location.origin) return;

    if (request.mode === "navigate") {
        event.respondWith(
            (async () => {
                try {
                    const response = await fetch(request);
                    if (response.ok) {
                        const cache = await caches.open(CACHE_NAME);
                        await cache.put("./index.html", response.clone());
                    }
                    return response;
                } catch {
                    return (
                        (await caches.match("./index.html")) || Response.error()
                    );
                }
            })(),
        );
        return;
    }

    // Imagens dinâmicas do catálogo e outros recursos same-origin não são shell.
    if (!SHELL_ASSET_URLS.has(url.href)) return;

    event.respondWith(
        (async () => {
            const cache = await caches.open(CACHE_NAME);
            const cached = await cache.match(request);
            if (cached) return cached;
            try {
                const response = await fetch(request);
                if (response.ok && response.type === "basic")
                    await cache.put(request, response.clone());
                return response;
            } catch {
                return Response.error();
            }
        })(),
    );
});
