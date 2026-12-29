import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
// Precache only build assets and the check-in shell. Never cache API responses.
export function checkinPwa() {
  return {
    name: 'gate-keep-checkin-pwa',
    enforce: 'post',
    // F8-21: the asset list must be read AFTER the other plugins' generateBundle hooks (the CSS plugin drops empty JS chunks
    // there). Reading it earlier precached files that were never written, cache.addAll() rejected, and the worker never installed.
    generateBundle: { order: 'post', handler(_, bundle) {
      const assets = Object.keys(bundle).filter((name) => /\.(js|css|woff2?)$/.test(name)).map((name) => `/${name}`);
      const version = assets.join('|');
      let hash = 0;
      for (const char of version) hash = (Math.imul(31, hash) + char.charCodeAt(0)) | 0;
      const cache = `gate-keep-gate-${hash >>> 0}`;
      this.emitFile({ type: 'asset', fileName: 'checkin-sw.js', source: `
const CACHE = ${JSON.stringify(cache)};
const ASSETS = ${JSON.stringify(['/checkin', '/checkin-icon.svg', '/checkin.webmanifest', ...assets])};
self.addEventListener('install', event => { event.waitUntil(caches.open(CACHE).then(cache => cache.addAll(ASSETS))); });
self.addEventListener('activate', event => { event.waitUntil(caches.keys().then(keys => Promise.all(keys.filter(key => (key.startsWith('gate-keep-gate-') || key.startsWith('eventhub-gate-')) && key !== CACHE).map(key => caches.delete(key)))).then(() => self.clients.claim())); });
self.addEventListener('fetch', event => {
  const url = new URL(event.request.url);
  if (event.request.method !== 'GET' || url.origin !== self.location.origin) return;
  if (event.request.mode === 'navigate' && (url.pathname === '/checkin' || url.pathname === '/checkin/')) {
    event.respondWith(fetch(event.request).catch(() => caches.open(CACHE).then(cache => cache.match('/checkin'))));
  } else if (ASSETS.includes(url.pathname) && url.pathname !== '/checkin') {
    event.respondWith(caches.open(CACHE).then(async cache => (await cache.match(url.pathname, { ignoreVary: true })) || fetch(event.request)));
  }
});` });
    } },
    // Build guard: every precached URL must exist in the written output, otherwise the install would fail in production.
    writeBundle(options) {
      const dir = options.dir; if (!dir) return;
      const sw = readFileSync(join(dir, 'checkin-sw.js'), 'utf8');
      const list = JSON.parse(/const ASSETS = (\[.*?\]);/s.exec(sw)[1]);
      const missing = list.filter((url) => url !== '/checkin' && !existsSync(join(dir, url.slice(1))));
      if (missing.length) throw new Error(`checkin-sw.js precache lists files that were not written: ${missing.join(', ')}`);
    },
  };
}

