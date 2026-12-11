/**
 * TermuxDock AI Gateway Service Worker (Workbox + Offline Air-Gapped Fallback)
 *
 * Caching & Sync Strategies:
 * - Static Assets (CSS/JS/Icons/Manifest): Cache-First
 * - API Calls (/api/*, /v1/*, /health*): Stale-While-Revalidate
 * - Document Navigation Offline Fallback: Precached ./offline.html
 * - Generation Queue (POST /api/generate, /api/text-to-image, etc.): Background Sync (24h retention)
 * - Model Weights (up to 2 GB): Cached in IndexedDB via ./model-cache-idb.js
 * - Version Updates: Supports instant activation via `{ type: 'SKIP_WAITING' }`
 */

const SW_VERSION = 'termuxdock-pwa-v1.3.0';
const STATIC_CACHE = `td-static-${SW_VERSION}`;
const API_CACHE = `td-api-${SW_VERSION}`;
const OFFLINE_URL = './offline.html';
const GENERATION_SYNC_TAG = 'ai-generation-queue';

const PRECACHE_URLS = [
  './',
  './index.html',
  './offline.html',
  './manifest.json',
  './styles.css',
  './ai-router-runtime.js',
  './model-cache-idb.js',
  './pwa-client.js',
  './app.js',
  './icons/icon-192.png',
  './icons/icon-512.png',
  './icons/icon-maskable-192.png',
  './icons/icon-maskable-512.png',
];

// Load shared IndexedDB model & queue helper inside Service Worker scope
try {
  importScripts('./model-cache-idb.js');
} catch (err) {
  // Handled gracefully if unavailable
}

// Attempt to load Workbox CDN when online; seamlessly fall back to native SW strategies if offline/air-gapped
let workboxLoaded = false;
try {
  importScripts('https://storage.googleapis.com/workbox-cdn/releases/7.3.0/workbox-sw.js');
  if (typeof workbox !== 'undefined' && workbox) {
    workbox.setConfig({ debug: false });
    workboxLoaded = true;
  }
} catch (_err) {
  workboxLoaded = false;
}

// Precache app shell & offline fallback page during install
self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(STATIC_CACHE).then((cache) => cache.addAll(PRECACHE_URLS))
  );
});

// Clean old cache versions on activate and claim open clients
self.addEventListener('activate', (event) => {
  event.waitUntil(
    (async () => {
      const keys = await caches.keys();
      await Promise.all(
        keys
          .filter((key) => key !== STATIC_CACHE && key !== API_CACHE && key.startsWith('td-'))
          .map((key) => caches.delete(key))
      );
      await self.clients.claim();
    })()
  );
});

// Listen for update acceptance or manual queue flush from open PWA pages
self.addEventListener('message', (event) => {
  const data = event.data || {};
  if (data.type === 'SKIP_WAITING') {
    self.skipWaiting();
  } else if (data.type === 'FLUSH_GENERATION_QUEUE') {
    event.waitUntil(replayIndexedDbGenerationQueue());
  } else if (data.type === 'GET_SW_VERSION' && event.ports && event.ports[0]) {
    event.ports[0].postMessage({ version: SW_VERSION, workboxLoaded });
  }
});

// Helper: Notify all open browser tabs / WebViews of background sync progress
async function broadcastToClients(message) {
  const clients = await self.clients.matchAll({ includeUncontrolled: true, type: 'window' });
  for (const client of clients) {
    client.postMessage(message);
  }
}

// Replay queued generation requests stored in IndexedDB (ensures Chrome, Firefox & WebView compatibility)
async function replayIndexedDbGenerationQueue() {
  if (!self.TermuxDockModelCache) return { replayed: 0, remaining: 0 };
  const jobs = await self.TermuxDockModelCache.listQueuedJobs();
  let replayed = 0;
  for (const job of jobs) {
    try {
      const response = await fetch(job.endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          task: job.task,
          prompt: job.prompt,
          preference: job.preference,
        }),
      });
      if (response.ok) {
        await self.TermuxDockModelCache.removeQueuedJob(job.id);
        replayed++;
        await broadcastToClients({
          type: 'GENERATION_SYNC_COMPLETED',
          jobId: job.id,
          prompt: job.prompt,
        });
      }
    } catch {
      // Remain queued until next sync event
      break;
    }
  }
  const remaining = (await self.TermuxDockModelCache.listQueuedJobs()).length;
  return { replayed, remaining };
}

self.addEventListener('sync', (event) => {
  if (event.tag === GENERATION_SYNC_TAG) {
    event.waitUntil(replayIndexedDbGenerationQueue());
  }
});

if (workboxLoaded) {
  // 1. Cache-First for static assets (CSS, JS, images, fonts, manifest)
  workbox.routing.registerRoute(
    ({ request, url }) =>
      request.destination === 'style' ||
      request.destination === 'script' ||
      request.destination === 'image' ||
      request.destination === 'font' ||
      url.pathname.endsWith('/manifest.json'),
    new workbox.strategies.CacheFirst({
      cacheName: STATIC_CACHE,
      plugins: [
        new workbox.cacheableResponse.CacheableResponsePlugin({ statuses: [0, 200] }),
        new workbox.expiration.ExpirationPlugin({
          maxEntries: 80,
          maxAgeSeconds: 30 * 24 * 60 * 60, // 30 days
        }),
      ],
    })
  );

  // 2a. Live Docker Engine telemetry (/api/docker/*) -> Network-Only so metrics are never stale
  workbox.routing.registerRoute(
    ({ request, url }) => request.method === 'GET' && url.pathname.startsWith('/api/docker/'),
    new workbox.strategies.NetworkOnly()
  );

  // 2b. Stale-While-Revalidate for GET API calls (/api/*, /v1/*, /health*)
  workbox.routing.registerRoute(
    ({ request, url }) =>
      request.method === 'GET' &&
      !url.pathname.startsWith('/api/docker/') &&
      (url.pathname.startsWith('/api/') ||
        url.pathname.startsWith('/v1/') ||
        url.pathname.includes('/health')),
    new workbox.strategies.StaleWhileRevalidate({
      cacheName: API_CACHE,
      plugins: [
        new workbox.cacheableResponse.CacheableResponsePlugin({ statuses: [200] }),
        new workbox.expiration.ExpirationPlugin({
          maxEntries: 60,
          maxAgeSeconds: 24 * 60 * 60, // 24 hours
        }),
      ],
    })
  );

  // 3. Background Sync for POST generation queue endpoints (24h retention)
  const bgSyncPlugin = new workbox.backgroundSync.BackgroundSyncPlugin(GENERATION_SYNC_TAG, {
    maxRetentionTime: 24 * 60, // 24 hours in minutes
    onSync: async ({ queue }) => {
      await queue.replayRequests();
      await replayIndexedDbGenerationQueue();
    },
  });

  workbox.routing.registerRoute(
    ({ request, url }) =>
      request.method === 'POST' &&
      (url.pathname.startsWith('/api/generate') ||
        url.pathname.startsWith('/api/text-to-image') ||
        url.pathname.startsWith('/api/image-to-image') ||
        url.pathname.startsWith('/api/edit-image') ||
        url.pathname.startsWith('/api/chat')),
    new workbox.strategies.NetworkOnly({
      plugins: [bgSyncPlugin],
    }),
    'POST'
  );

  // 4. Network-First for HTML navigations with Offline Fallback Page (./offline.html)
  workbox.routing.registerRoute(
    ({ request }) => request.mode === 'navigate',
    new workbox.strategies.NetworkFirst({
      cacheName: STATIC_CACHE,
      networkTimeoutSeconds: 4,
    })
  );

  workbox.routing.setCatchHandler(async ({ event }) => {
    if (event.request.destination === 'document' || event.request.mode === 'navigate') {
      const cachedFallback = await caches.match(OFFLINE_URL);
      if (cachedFallback) return cachedFallback;
    }
    return Response.error();
  });
} else {
  // Air-gapped native Service Worker fallback mirroring exact Workbox strategies
  self.addEventListener('fetch', (event) => {
    const req = event.request;
    const url = new URL(req.url);

    // Only intercept same-origin http/https requests
    if (url.origin !== self.location.origin) return;

    // 1. POST generation calls -> try network, queue in IndexedDB + Background Sync on failure
    if (
      req.method === 'POST' &&
      (url.pathname.startsWith('/api/generate') ||
        url.pathname.startsWith('/api/text-to-image') ||
        url.pathname.startsWith('/api/chat'))
    ) {
      event.respondWith(
        fetch(req.clone()).catch(async () => {
          let body = {};
          try {
            body = await req.clone().json();
          } catch {}
          if (self.TermuxDockModelCache) {
            await self.TermuxDockModelCache.enqueueGenerationJob({
              endpoint: url.pathname,
              task: body.task || 'textToImage',
              prompt: body.prompt || '',
              preference: body.preference || 'balanced',
            });
          }
          if (self.registration && self.registration.sync) {
            try {
              await self.registration.sync.register(GENERATION_SYNC_TAG);
            } catch {}
          }
          return new Response(
            JSON.stringify({ queued: true, offline: true, message: 'Queued for background sync.' }),
            { status: 202, headers: { 'Content-Type': 'application/json' } }
          );
        })
      );
      return;
    }

    if (req.method !== 'GET') return;

    // 2. HTML navigation -> Network-First with ./offline.html fallback
    if (req.mode === 'navigate') {
      event.respondWith(
        fetch(req)
          .then((res) => {
            const copy = res.clone();
            caches.open(STATIC_CACHE).then((c) => c.put(req, copy));
            return res;
          })
          .catch(async () => (await caches.match(req)) || (await caches.match(OFFLINE_URL)))
      );
      return;
    }

    // 3a. Live Docker container metrics -> Network-Only
    if (url.pathname.startsWith('/api/docker/')) {
      event.respondWith(
        fetch(req).catch(
          () =>
            new Response(
              JSON.stringify({ daemonReachable: false, error: 'Offline — loopback Docker proxy unreachable', containers: [] }),
              { status: 503, headers: { 'Content-Type': 'application/json' } }
            )
        )
      );
      return;
    }

    // 3b. API calls -> Stale-While-Revalidate
    if (url.pathname.startsWith('/api/') || url.pathname.startsWith('/v1/') || url.pathname.includes('/health')) {
      event.respondWith(
        caches.open(API_CACHE).then(async (cache) => {
          const cached = await cache.match(req);
          const networkPromise = fetch(req)
            .then((res) => {
              if (res && res.status === 200) cache.put(req, res.clone());
              return res;
            })
            .catch(() => null);
          return cached || (await networkPromise) || new Response(JSON.stringify({ offline: true }), { status: 503, headers: { 'Content-Type': 'application/json' } });
        })
      );
      return;
    }

    // 4. Static assets -> Cache-First
    event.respondWith(
      caches.open(STATIC_CACHE).then(async (cache) => {
        const cached = await cache.match(req);
        if (cached) return cached;
        const fresh = await fetch(req);
        if (fresh && fresh.status === 200) cache.put(req, fresh.clone());
        return fresh;
      })
    );
  });
}
