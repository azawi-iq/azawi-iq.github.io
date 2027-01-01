/* AZAWI · الرئيسي — service worker.
   Lets the site be installed as an app, and shows «طلب دخول» notifications on رسول's phone.
   It caches nothing: every request goes to the network as before, so updates and
   live numbers are never stale. */
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
self.addEventListener('fetch', () => { /* pass through to the network */ });

self.addEventListener('push', e => {
  let d = {}; try { d = e.data.json(); } catch { /* shown with the default words */ }
  e.waitUntil(self.registration.showNotification(d.title || 'طلب دخول جديد', { body: d.body || 'افتح النظام حتى توافق أو ترفض', tag: d.tag || 'door', renotify: true, icon: '/icon-192.png', lang: 'ar', dir: 'rtl' }));
});
self.addEventListener('notificationclick', e => {
  e.notification.close();
  e.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(l => (l[0] ? l[0].focus() : self.clients.openWindow('/'))));
});
