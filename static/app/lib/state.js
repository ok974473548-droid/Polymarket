// Сессия и живой канал (/api/stream) веб-приложения. Экраны слушают события через live(kinds, fn).
import { api } from "./api.js";

export const state = { user: null, unread: 0, account: null, setup: false, known: false };

const bus = new EventTarget();
export function emit(kind, detail) { bus.dispatchEvent(new CustomEvent(kind, { detail })); }
/** Подписка на события канала: account, prices, copy, fill, autopilot, notify, resync, session. Возвращает отписку. */
export function listen(kinds, fn) {
  const list = Array.isArray(kinds) ? kinds : [kinds];
  const h = (e) => fn(e.type, e.detail);
  list.forEach((k) => bus.addEventListener(k, h));
  return () => list.forEach((k) => bus.removeEventListener(k, h));
}

export async function loadSession() {
  const s = await api("/api/session");
  state.user = s.user || null;
  state.setup = !!s.setup;
  state.account = s.account || null;
  state.unread = s.unread || 0;
  state.known = true;
  emit("session", s);
  connect();
  return s;
}
export function setUnread(n) { state.unread = Math.max(0, n | 0); emit("unread", state.unread); }

// ── живой канал ──
let source = null, lastId = "", liveUser = null;
const KINDS = ["notify", "copy", "fill", "account", "prices", "autopilot", "resync", "resumed", "hello"];
export const liveOpen = () => source?.readyState === 1;
function close() { source?.close(); source = null; }
export function connect() {
  const user = state.user?.id ?? null;
  if (liveUser !== user) { close(); liveUser = user; lastId = ""; }
  if (source || !user || document.hidden || !window.EventSource) return;
  source = new EventSource("/api/stream" + (lastId ? "?last=" + encodeURIComponent(lastId) : ""));
  for (const kind of KINDS) {
    source.addEventListener(kind, (e) => {
      if (e.lastEventId) lastId = e.lastEventId;
      let detail = {};
      try { detail = JSON.parse(e.data || "{}"); } catch { /* пусто */ }
      if (kind === "notify") refreshUnread();
      emit(kind, detail);
    });
  }
  source.onerror = () => { if (!state.user || document.hidden) close(); };
}
document.addEventListener("visibilitychange", () => {
  if (document.hidden) close();
  else { connect(); if (!lastId) emit("resync", {}); }
});
addEventListener("pagehide", close);
setInterval(() => { if (!document.hidden) connect(); }, 30000);

async function refreshUnread() {
  try {
    const s = await api("/api/session");
    setUnread(s.unread || 0);
  } catch { /* потом */ }
}
