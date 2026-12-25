/* AZAWI · الرئيسي — service worker.
   Only here so Chrome can install the site as an app (full screen, no address bar).
   It caches nothing: every request goes to the network as before, so updates and
   live numbers are never stale. */
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
self.addEventListener('fetch', () => { /* pass through to the network */ });
