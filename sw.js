/* Guarda o app no celular para abrir mesmo sem internet. */
const VERSAO = 'rv-2.0.0';
const APP = ['./', 'index.html', 'style.css', 'app.js', 'route.js', 'manifest.webmanifest',
  'icons/icon-192.png', 'icons/icon-512.png', 'icons/maskable-512.png', 'icons/apple-180.png',
  'img/mapa-0091.jpg', 'img/ficha-0091.jpg', 'img/mapa-0033.jpg', 'img/ficha-0033.jpg',
  'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.css',
  'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.js'];
const MAX_TILES = 1500;

self.addEventListener('install', e => {
  e.waitUntil(caches.open(VERSAO).then(c => c.addAll(APP)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== VERSAO && k !== 'tiles').map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET') return;
  // Pedaços do mapa: usa o guardado e atualiza por trás (funciona com sinal fraco)
  if (u.hostname.endsWith('tile.openstreetmap.org')) {
    e.respondWith(caches.open('tiles').then(async c => {
      const hit = await c.match(e.request);
      const rede = fetch(e.request).then(async r => {
        if (r.ok) { await c.put(e.request, r.clone()); const ks = await c.keys(); if (ks.length > MAX_TILES) await c.delete(ks[0]); }
        return r;
      }).catch(() => hit);
      return hit || rede;
    }));
    return;
  }
  // Busca de ruas, altitude e endereços: sempre pela internet
  if (/overpass|open-meteo|nominatim/.test(u.hostname)) return;
  // App: rede primeiro (para receber atualizações), guardado se estiver sem internet
  e.respondWith(fetch(e.request).then(r => {
    if (r.ok && (u.origin === location.origin || u.hostname === 'cdnjs.cloudflare.com')) { const cp = r.clone(); caches.open(VERSAO).then(c => c.put(e.request, cp)); }
    return r;
  }).catch(() => caches.match(e.request).then(h => h || caches.match('index.html'))));
});
