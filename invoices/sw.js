// ماسح الفواتير — يحفظ الصفحة في الجوال بعد أول فتح، فتفتح وتصوّر بدون إنترنت.
// قراءة الفواتير نفسها (طلبات Claude) لا تمر من هنا: الصور تنتظر في الجوال حتى يرجع الاتصال.
const CACHE = 'invoices-v1';
const FILES = ['./', './index.html', './manifest.webmanifest',
  '../alma/icon-192.png', '../alma/icon-512.png', '../alma/icon-maskable-512.png', '../alma/apple-touch-icon.png'];
self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(FILES)));
  self.skipWaiting();
});
self.addEventListener('activate', e => e.waitUntil(
  caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('invoices-') && k !== CACHE).map(k => caches.delete(k))))
    .then(() => self.clients.claim())
));
self.addEventListener('fetch', e => {
  const req = e.request;
  if (req.method !== 'GET' || new URL(req.url).origin !== location.origin) return;
  e.respondWith(
    fetch(req)
      .then(r => { if (r.ok) { const copy = r.clone(); caches.open(CACHE).then(c => c.put(req, copy)); } return r; })
      .catch(() => caches.match(req, {ignoreSearch: true})
        .then(r => r || (req.mode === 'navigate' ? caches.match('./index.html') : Response.error())))
  );
});
