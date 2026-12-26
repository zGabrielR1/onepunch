/**
 * The worker keeps the app itself for offline use: page, script, style and font.
 * API answers and personal records never go through it.
 */
export const workerSource = (assets, version) => `
const PREFIX = "onepunch-shell-";
const CACHE = PREFIX + ${JSON.stringify(version)};
const ASSETS = ${JSON.stringify(["/", ...assets])};

self.addEventListener("install", (event) => {
  event.waitUntil(caches.open(CACHE).then((cache) => cache.addAll(ASSETS)));
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) => Promise.all(keys.filter((key) => key.startsWith(PREFIX) && key !== CACHE).map((key) => caches.delete(key))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener("fetch", (event) => {
  const { request } = event;
  const url = new URL(request.url);
  if (request.method !== "GET" || url.origin !== self.location.origin || url.pathname.startsWith("/api/")) return;
  const saved = (path) => caches.open(CACHE).then((cache) => cache.match(path));
  if (request.mode === "navigate") event.respondWith(fetch(request).catch(() => saved("/")));
  else if (ASSETS.includes(url.pathname)) event.respondWith(saved(url.pathname).then((hit) => hit || fetch(request)));
});
`;
