// Probe-only service worker: scope /mv-probe/, caches nothing from the application.
self.addEventListener('install', (e) => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()));
