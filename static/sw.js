// Nebula service worker {{VERSION}} (1.36): install to the home screen, a page without the network, pushes.
// Nothing is cached: pages and data always come fresh from the server; only when the network is gone a small
// «нет связи» page is shown. A push carries no data — the worker asks the site for the newest notification.
const OFFLINE = `<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Nebula — нет связи</title><style>body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0b0712;color:#eee8ff;font:16px/1.5 system-ui,sans-serif;text-align:center;padding:24px}
b{display:block;font-size:22px;margin-bottom:6px}p{color:#a89cc4;margin:0 0 18px}button{font:inherit;font-weight:650;color:#0b0712;background:linear-gradient(90deg,#9f7aea,#ec4899);border:0;border-radius:14px;padding:12px 22px}</style></head>
<body><div><b>Нет связи</b><p>Nebula откроется, когда интернет вернётся.</p><button onclick="location.reload()">Попробовать снова</button></div></body></html>`;

self.addEventListener("install", () => self.skipWaiting());
self.addEventListener("activate", (e) => e.waitUntil(self.clients.claim()));

self.addEventListener("fetch", (e) => {
  if (e.request.mode !== "navigate") return;
  e.respondWith(fetch(e.request).catch(() => new Response(OFFLINE, { headers: { "Content-Type": "text/html; charset=utf-8" } })));
});

self.addEventListener("push", (e) => {
  e.waitUntil((async () => {
    let title = "Nebula", body = "Новые события на ваших счетах", link = "/";
    try {
      const r = await fetch("/api/push/latest", { credentials: "same-origin", cache: "no-store" });
      const d = r.ok ? await r.json() : null;
      if (d?.note) {
        title = d.note.title || title;
        body = (d.note.body || "") + (d.unread > 1 ? ` · и ещё ${d.unread - 1}` : "");
        link = d.note.link || "/";
      }
    } catch { /* offline or signed out: the plain text above */ }
    await self.registration.showNotification(title, {
      body, tag: "nebula", renotify: true, lang: "ru",
      icon: "/static/icons/icon-192.png", vibrate: [40, 30, 40], data: { link },
    });
  })());
});

self.addEventListener("notificationclick", (e) => {
  e.notification.close();
  const url = new URL(e.notification.data?.link || "/", self.location.origin).href;
  e.waitUntil((async () => {
    const all = await self.clients.matchAll({ type: "window", includeUncontrolled: true });
    for (const c of all) {
      if (new URL(c.url).origin === self.location.origin) {
        await c.focus();
        c.postMessage({ nav: url });     // the open site moves there without reloading
        return undefined;
      }
    }
    // 1.50: nothing open — start the app (/app), the installed icon opens it too
    const u = new URL(url);
    if (u.origin === self.location.origin && !u.pathname.startsWith("/app")) u.pathname = "/app" + (u.pathname === "/" ? "/" : u.pathname);
    return self.clients.openWindow(u.href);
  })());
});
