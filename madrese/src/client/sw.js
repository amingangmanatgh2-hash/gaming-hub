/*
 * سرویس‌ورکر مدرسه — کش سبک برای اینترنت ضعیف.
 * قواعد:
 *  - هیچ درخواست /api کش نمی‌شود (داده‌ها همیشه تازه و خصوصی می‌مانند).
 *  - ناوبری: شبکه اول، در صورت قطعی از کش.
 *  - دارایی‌های نسخه‌دار: کش اول (سرعت بالا).
 */
const VERSION = "__VERSION__";
const CACHE = `madrese-${VERSION}`;
const PRECACHE = [
  "/",
  "/login",
  "/activate",
  "/app",
  "/join",
  "/assets/app.css",
  "/assets/app.js",
  "/assets/fonts/arabic-400-normal.woff2",
  "/assets/fonts/arabic-600-normal.woff2",
  "/assets/fonts/latin-400-normal.woff2",
  "/assets/fonts/latin-600-normal.woff2",
  "/assets/icon.svg",
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches
      .open(CACHE)
      .then((cache) => cache.addAll(PRECACHE.map((url) => new Request(url, { cache: "reload" }))))
      .catch(() => {})
      .then(() => self.skipWaiting()),
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) => Promise.all(keys.filter((key) => key !== CACHE).map((key) => caches.delete(key))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener("message", (event) => {
  if (event.data === "skip-waiting") self.skipWaiting();
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith("/api/")) return;

  if (request.mode === "navigate") {
    event.respondWith(
      fetch(request)
        .then((response) => {
          const copy = response.clone();
          caches.open(CACHE).then((cache) => cache.put(request, copy)).catch(() => {});
          return response;
        })
        .catch(async () => {
          const cached = await caches.match(request);
          return cached || caches.match("/") || Response.error();
        }),
    );
    return;
  }

  event.respondWith(
    caches.match(request).then((cached) => {
      if (cached) return cached;
      return fetch(request)
        .then((response) => {
          if (response.ok) {
            const copy = response.clone();
            caches.open(CACHE).then((cache) => cache.put(request, copy)).catch(() => {});
          }
          return response;
        })
        .catch(() => cached || Response.error());
    }),
  );
});
