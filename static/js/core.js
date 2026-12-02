// Shared helpers: DOM, formatting, API, routing, dialogs, icons.
import { MutationBarrier, RequestPool } from "./request-pool.js";
import { pageScope, ScrollHistory, trackPageRequest } from "./page-lifecycle.js";
export { pageScope };

export const $ = (sel, root = document) => root.querySelector(sel);
export const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

export const esc = (s) =>
  String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

// ------------------------------------------------------------ formatting
const numberFormats = new Map();
const nf = (digits, min = 0) => {
  const key = digits + ":" + min;
  if (!numberFormats.has(key)) numberFormats.set(key, new Intl.NumberFormat("ru-RU", { maximumFractionDigits: digits, minimumFractionDigits: min }));
  return numberFormats.get(key);
};
const N0 = nf(0), N1 = nf(1), N2 = nf(2, 2);

export function num(v, digits = 0) {
  return v == null || !isFinite(v) ? "—" : nf(digits).format(v);
}
export function usd(v, digits = 2) {
  if (v == null || !isFinite(v)) return "—";
  const s = nf(digits, digits).format(Math.abs(v));
  return (v < 0 ? "-$" : "$") + s;
}
export function compact(v, sign = false) {
  if (v == null || !isFinite(v)) return "—";
  const a = Math.abs(v);
  const [d, suf] = a >= 1e9 ? [1e9, "B"] : a >= 1e6 ? [1e6, "M"] : a >= 1e3 ? [1e3, "K"] : [1, ""];
  const body = suf ? N1.format(a / d) + suf : N0.format(a);
  return (v < 0 ? "-" : sign ? "+" : "") + "$" + body;
}
// 1.30: a short sum that shows the full one in its tip: +$22,1M ↔ +$22 053 933,75
// 1.34: a «?» next to a figure; the text says how the figure is counted (opened by a tap, see ui-lab.js).
export function hint(text) {
  return `<button type="button" class="qh" data-q="${esc(text)}" aria-label="Как считается" aria-expanded="false">?</button>`;
}
export function compactFull(v, sign = false) {
  if (v == null || !isFinite(v)) return "—";
  const full = (v < 0 ? "−$" : sign ? "+$" : "$") + nf(2, 2).format(Math.abs(v));
  return Math.abs(v) < 1e4 ? `<span class="num">${full}</span>` : `<span class="num-full" data-tip="${full}">${compact(v, sign)}</span>`;
}
export function signedUsd(v, digits = 2) {
  if (v == null || !isFinite(v)) return "—";
  return (v < 0 ? "-$" : "+$") + nf(digits, digits).format(Math.abs(v));
}
export function pct(v, digits = 0) {
  if (v == null || !isFinite(v)) return "—";
  const p = v * 100;
  const d = p > 0 && p < 1 ? 1 : digits;
  return nf(d).format(p) + "%";
}
export function pctRaw(v, digits = 1) {
  return v == null || !isFinite(v) ? "—" : nf(digits).format(v) + "%";
}
// Prices of outcome shares, in dollars: $0,34 (three digits near $0 and $1).
export function cents(p) {
  if (p == null || !isFinite(p)) return "—";
  // Polymarket prices step by $0.001 near $0 and $1: show the third digit only when there is one (0,995, not 0,990 or 1,000).
  const r = Math.round(p * 1000) / 1000;
  if (p > 0 && r === 0) return "<$0,001";
  const d = (r < 0.04 || r > 0.96) && Math.round(r * 1000) % 10 !== 0 ? 3 : 2;
  return "$" + nf(d, d).format(r);
}
export const price = cents;
export function shares(v) {
  return v == null ? "—" : nf(v < 100 ? 2 : 0).format(v);
}
const DT = new Intl.DateTimeFormat("ru-RU", { day: "numeric", month: "short", year: "numeric" });
const DTT = new Intl.DateTimeFormat("ru-RU", { day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit", second: "2-digit" });
export function date(v) {
  const t = typeof v === "number" ? v * 1000 : Date.parse(v);
  return isFinite(t) ? DT.format(t) : "—";
}
export function dateTime(ts) {
  return ts ? DTT.format(ts * 1000) : "—";
}
export function ago(ts) {
  if (!ts) return "";
  const s = Math.max(0, Date.now() / 1000 - ts);
  if (s < 60) return "меньше минуты назад";
  if (s < 3600) return Math.floor(s / 60) + " мин назад";
  if (s < 86400) return Math.floor(s / 3600) + " ч назад";
  return Math.floor(s / 86400) + " дн назад";
}
// 1.30: «12 с назад» that keeps itself fresh (ui-lab.js updates [data-ago] every 15 s); the exact time is in the tip
export const agoHtml = (ts) => (ts ? `<time data-ago="${ts}" data-tip="${dateTime(ts)}">${ago(ts)}</time>` : "");
export const short = (w) => (w ? w.slice(0, 6) + "…" + w.slice(-4) : "");
// 1.34.1: Polymarket's default name is the wallet address plus a number («0x4bfb…982e-1717171717»): one long word
// that pushed the phone layout wider than the screen. Such names are shown as the short address.
export const nameOf = (name, wallet) => (!name || /^0x[0-9a-f]{16,}/i.test(name) ? short(wallet || name) : name);
export const yesNo = (s) => ({ yes: "Да", no: "Нет" })[String(s || "").toLowerCase()] || s;

export function img(url) {
  if (!url) return "";
  if (/^https:\/\/(polymarket-upload\.s3[\w.-]*\.amazonaws\.com|[\w-]+\.polymarket\.com)\//.test(url))
    return "/img?u=" + encodeURIComponent(url);
  return "";
}
const HUES = [210, 150, 280, 20, 330, 190, 45, 100];
export function avatar(wallet, image, name, size = 28) {
  const src = img(image);
  if (src) return `<img class="av" src="${esc(src)}" width="${size}" height="${size}" alt="" loading="lazy">`;
  const h = HUES[parseInt((wallet || "0x0").slice(2, 6), 16) % HUES.length];
  const h2 = (h + 60) % 360;
  return `<span class="av av-grad" style="width:${size}px;height:${size}px;background:linear-gradient(135deg,hsl(${h} 70% 55%),hsl(${h2} 75% 45%))" aria-hidden="true"></span>`;
}
export function thumb(url, size = 40, cls = "") {
  const src = img(url);
  return src
    ? `<img class="thumb ${cls}" src="${esc(src)}" width="${size}" height="${size}" alt="" loading="lazy">`
    : `<span class="thumb thumb-empty ${cls}" style="width:${size}px;height:${size}px">${icon("chart", Math.round(size / 2))}</span>`;
}

// ------------------------------------------------------------ icons (lucide-style strokes)
const P = {
  phone: '<rect x="7" y="2.5" width="10" height="19" rx="2.5"/><path d="M11 18.5h2"/>',
  wave: '<path d="M2 12h3l2.5-6 3.5 12 3.5-12 3.5 12 2.5-6h1.5"/>',
  logo: '<circle cx="12" cy="12" r="2.3" fill="currentColor" stroke="none"/><ellipse cx="12" cy="12" rx="9" ry="4.5" transform="rotate(-24 12 12)"/><path d="M17.8 5.3 18.4 7l1.7.6-1.7.6-.6 1.7-.6-1.7-1.7-.6 1.7-.6z" fill="currentColor" stroke="none"/>',
  search: '<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>',
  star: '<path d="m12 3 2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z"/>',
  down: '<path d="m6 9 6 6 6-6"/>', up: '<path d="m18 15-6-6-6 6"/>',
  right: '<path d="m9 6 6 6-6 6"/>', left: '<path d="m15 6-6 6 6 6"/>',
  arrow: '<path d="M5 12h14m-6-6 6 6-6 6"/>', back: '<path d="M19 12H5m6 6-6-6 6-6"/>',
  fire: '<path d="M12 3c1 4 6 5 6 11a6 6 0 0 1-12 0c0-3 2-4 3-6 0 3 2 3 2 3 1-2 1-5 1-8z"/>',
  trend: '<path d="m3 17 6-6 4 4 8-8"/><path d="M15 7h6v6"/>',
  chart: '<path d="M3 3v18h18"/><path d="m7 15 4-4 3 3 5-6"/>',
  bell: '<path d="M6 8a6 6 0 1 1 12 0c0 7 3 8 3 8H3s3-1 3-8"/><path d="M10 20a2 2 0 0 0 4 0"/>',
  user: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>',
  users: '<circle cx="9" cy="8" r="3.5"/><path d="M2.5 20a6.5 6.5 0 0 1 13 0"/><path d="M16 4.5a3.5 3.5 0 0 1 0 7M18 14c2 .8 3.5 2.8 3.5 6"/>',
  copy: '<rect x="8" y="8" width="13" height="13" rx="2"/><path d="M16 8V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h3"/>',
  wallet: '<path d="M3 7a2 2 0 0 1 2-2h13v4"/><path d="M3 7v11a2 2 0 0 0 2 2h15V9H5a2 2 0 0 1-2-2z"/><circle cx="16" cy="14.5" r="1"/>',
  home: '<path d="m3 10 9-7 9 7v10a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z"/>',
  code: '<path d="m8 8-4 4 4 4M16 8l4 4-4 4"/>',
  sparkle: '<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5 18 18M6 18l2.5-2.5M15.5 8.5 18 6"/>',
  menu: '<path d="M4 6h16M4 12h16M4 18h16"/>',
  x: '<path d="M18 6 6 18M6 6l12 12"/>',
  calendar: '<rect x="3" y="5" width="18" height="16" rx="2"/><path d="M16 3v4M8 3v4M3 10h18"/>',
  more: '<circle cx="12" cy="5" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="12" cy="19" r="1"/>',
  filter: '<path d="M4 6h16M7 12h10M10 18h4"/>',
  sliders: '<path d="M4 6h9M17 6h3M4 12h3M11 12h9M4 18h11M19 18h1"/><circle cx="15" cy="6" r="2"/><circle cx="9" cy="12" r="2"/><circle cx="17" cy="18" r="2"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  vol: '<path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/>',
  ext: '<path d="M14 3h7v7"/><path d="M10 14 21 3"/><path d="M21 14v5a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  pause: '<rect x="6" y="5" width="4" height="14" rx="1"/><rect x="14" y="5" width="4" height="14" rx="1"/>',
  play: '<path d="M7 5v14l12-7z"/>',
  eye: '<path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
  eyeoff: '<path d="M3 3l18 18"/><path d="M10.6 5.1A10 10 0 0 1 12 5c6 0 10 7 10 7a17 17 0 0 1-3.1 3.9M6.6 6.6C3.8 8.5 2 12 2 12s4 7 10 7a9.7 9.7 0 0 0 5.4-1.6"/><path d="M9.9 9.9a3 3 0 0 0 4.2 4.2"/>',
  dollar: '<path d="M12 2v20M17 6H9.5a3.5 3.5 0 0 0 0 7h5a3.5 3.5 0 0 1 0 7H6"/>',
  percent: '<path d="M19 5 5 19"/><circle cx="7" cy="7" r="2.5"/><circle cx="17" cy="17" r="2.5"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5v.5"/>',
  check: '<path d="m5 12 5 5 9-10"/>',
  trash: '<path d="M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"/>',
  alert: '<path d="M12 3 2 21h20z"/><path d="M12 10v5M12 18v.5"/>',
  logout: '<path d="M15 4h4a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1h-4"/><path d="M10 17l-5-5 5-5M5 12h11"/>',
  key: '<circle cx="8" cy="15" r="4"/><path d="m11 12 9-9M16 7l3 3"/>',
  news: '<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 8h6v4H7zM16 8h2M16 12h2M7 16h11"/>',
  tag: '<path d="M3 12V4a1 1 0 0 1 1-1h8l9 9-9 9z"/><circle cx="8" cy="8" r="1.5"/>',
  trophy: '<path d="M8 21h8M12 17v4M7 4h10v5a5 5 0 0 1-10 0z"/><path d="M17 6h3a3 3 0 0 1-3 4M7 6H4a3 3 0 0 0 3 4"/>',
  whale: '<path d="M3 13c0 4 4 6 8 6s9-3 10-9c-2 1-3 1-4 0 0 3-3 5-6 5-3 0-5-1-6-2"/><path d="M17 6c1-2 3-2 4-1-1 0-2 1-2 2"/>',
  ball: '<circle cx="12" cy="12" r="9"/><path d="M12 3a15 15 0 0 1 0 18M3 12h18"/>',
  coin: '<circle cx="12" cy="12" r="9"/><path d="M9 9h4.5a2 2 0 0 1 0 4H9V7v10h5a2 2 0 0 0 0-4"/>',
  bank: '<path d="M3 10 12 4l9 6M5 10v8M9 10v8M15 10v8M19 10v8M3 20h18"/>',
  api: '<path d="m8 8-4 4 4 4M16 8l4 4-4 4M14 5l-4 14"/>',
  shield: '<path d="M12 3 4 6v6c0 5 3.5 8 8 9 4.5-1 8-4 8-9V6z"/>',
  pilot: '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="2.5"/><path d="M12 3v6.5M4.5 15.5l5.3-2.2M19.5 15.5l-5.3-2.2"/>',
  swap: '<path d="M7 4 3 8l4 4M3 8h14M17 20l4-4-4-4M21 16H7"/>',
  pin: '<path d="M9 4h6l-1 6 3 3H7l3-3zM12 13v8"/>',
  ban: '<circle cx="12" cy="12" r="9"/><path d="m6 6 12 12"/>',
  bolt: '<path d="M13 3 5 14h6l-1 7 8-11h-6z"/>',
};
export function icon(name, size = 16, cls = "") {
  return `<svg class="ic ${cls}" width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${P[name] || ""}</svg>`;
}

// ------------------------------------------------------------ API
export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}
async function request(path, body, signal) {
  const opts = body === undefined ? { signal } : { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body), signal };
  let res;
  try {
    res = await fetch(path, opts);
  } catch (e) {
    if (e.name === "AbortError") throw e;
    throw new ApiError(0, "Сервер недоступен. Проверьте, что приложение запущено.");
  }
  let data = null;
  try {
    data = await res.json();
  } catch {
    /* empty */
  }
  if (!res.ok) {
    if (res.status === 401 && body === undefined && path !== "/api/session") state.onAuthLost?.();
    throw new ApiError(res.status, (data && data.error) || "Ошибка " + res.status);
  }
  return data;
}
const requests = new RequestPool((path, signal) => request(path, undefined, signal));
const mutations = new MutationBarrier(() => requests.clear({ abort: false }));
let sessionEpoch = 0;
export function api(path, body, { signal, background = false } = {}) {
  if (body === undefined) {
    const owner = signal || (background ? undefined : state.pageSignal);
    return trackPageRequest(owner, mutations.read(() => requests.get(path, { signal: owner }), owner));
  }
  const authChange = path.startsWith("/api/auth/");
  if (authChange) {
    sessionEpoch++;
    requests.clear();
    sessionPending = null;
  }
  // POST is never deduplicated or aborted just because a page changed.
  const send = () => request(path, body, signal);
  // Neither a quote nor a historical simulation changes balances or positions.
  // A long backtest must not hold navigation and every unrelated GET behind it.
  return path === "/api/quote" || path === "/api/autopilot/backtest" ? send() : mutations.write(send);
}
// Many public routes wrap their payload: {data, fetched, stale, error}.
export const unwrap = (r) => (r && "data" in r && "fetched" in r ? r.data : r);

// ------------------------------------------------------------ app state
export const state = {
  user: null,
  sessionKnown: false,   // 1.42: until /api/session answers, nobody is shown as signed out
  account: null,
  setup: false,
  unread: 0,
  watch: new Map(),
  onAuthLost: null,
  pageSignal: null,
};

let sessionPending = null;
async function loadWatchlist(epoch) {
  try {
    const rows = await api("/api/watchlist", undefined, { background: true });
    if (epoch !== sessionEpoch) return;
    state.watch = new Map(rows.map((r) => [r.kind + ":" + r.key, r]));
    state.watchFailed = null;
    for (const button of $$("[data-star]")) {
      const on = state.watch.has(button.dataset.star + ":" + button.dataset.key);
      button.classList.toggle("on", on);
      button.setAttribute("aria-pressed", on);
      button.setAttribute("aria-label", on ? "Убрать из избранного" : "В избранное");
      const label = button.querySelector("span");
      if (label) label.textContent = on ? "В избранном" : "Избранное";
    }
  } catch (e) {
    // A temporary failure must not erase an already loaded list; 1.42: but the page must not call a list it never got empty
    if (epoch === sessionEpoch) state.watchFailed = e;
  }
}
export async function loadSession({ watch = true } = {}) {
  const epoch = sessionEpoch;
  if (!sessionPending) {
    const pending = api("/api/session", undefined, { background: true });
    sessionPending = pending;
    const clear = () => { if (sessionPending === pending) sessionPending = null; };
    pending.then(clear, clear);
  }
  const s = await sessionPending;
  if (epoch !== sessionEpoch) return s;
  const changed = state.user?.id !== s.user?.id;
  state.sessionKnown = true;
  state.user = s.user;
  state.setup = s.setup;
  state.account = s.account || null;
  state.unread = s.unread || 0;
  if (changed) state.watch = new Map();
  if (state.user) {
    if (watch) await loadWatchlist(epoch);
    else if (changed) void loadWatchlist(epoch);
  } else if (!state.user) { state.watch = new Map(); state.watchFailed = null; }
  if (changed && epoch === sessionEpoch) document.dispatchEvent(new CustomEvent("nebula:session", { detail: { user: state.user?.id ?? null } }));
  return s;
}

// ------------------------------------------------------------ routing
const listeners = [];
const scrollHistory = new ScrollHistory();
const scrollPoint = () => ({ x: window.scrollX, y: window.scrollY });
const entryId = () => Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 8);
let historyKey = globalThis.history?.state?.nebulaKey || entryId();
if (globalThis.history) {
  history.replaceState({ ...history.state, nebulaKey: historyKey }, "");
  if ("scrollRestoration" in history) history.scrollRestoration = "manual";
}
addEventListener("scroll", () => scrollHistory.save(historyKey, scrollPoint()), { passive: true });
addEventListener("pagehide", () => history.replaceState({ ...history.state, nebulaKey: historyKey, nebulaScroll: scrollPoint() }, ""));
export function onRoute(fn) {
  listeners.push(fn);
}
// ------------------------------------------------------------ 1.45: the phone's «back» closes what is open first
// Every layer the person opens (a dialog, a sheet, a menu, a turned card, an opened row) adds one step to the history
// with the same address. The system back — the edge swipe or the Back button — closes the top layer and the page stays.
// A layer closed by the page itself (✕, a swipe, Escape) takes its step back out, so no empty «back» is left behind.
const layers = [];
let layerSeq = 0, skipPops = 0, pendingGo = null;
export function pushLayer(close, el = null) {
  if (!globalThis.history) return () => {};   // no history (a test outside the browser): nothing to step back through
  const entry = { id: ++layerSeq, close, alive: true, el };
  layers.push(entry);
  history.pushState({ ...history.state, nebulaLayer: entry.id }, "");
  return () => {
    if (!entry.alive) return;
    entry.alive = false;
    const i = layers.indexOf(entry);
    if (i >= 0) layers.splice(i, 1);
    if (history.state?.nebulaLayer === entry.id) { skipPops++; history.back(); }
  };
}
const dropLayers = () => { for (const l of layers.splice(0)) l.alive = false; };

export function go(url, { replace = false, keepScroll } = {}) {
  // a layer that just closed is still taking its step out of the history: go once that is done
  if (skipPops > 0) { pendingGo = [url, { replace, keepScroll }]; return; }
  // a new page from inside a layer takes the layer's step: «back» then returns to the page under it
  if (history.state?.nebulaLayer) replace = true;
  dropLayers();
  const target = new URL(url, location.href);
  const samePage = target.pathname === location.pathname;
  const keep = keepScroll ?? samePage;
  const point = keep ? scrollPoint() : { x: 0, y: 0 };
  scrollHistory.save(historyKey, scrollPoint());
  history.replaceState({ ...history.state, nebulaKey: historyKey, nebulaScroll: scrollPoint() }, "");
  if (url === location.pathname + location.search) return render({ keepScroll: true, scroll: point });
  historyKey = entryId();
  history[replace ? "replaceState" : "pushState"]({ nebulaKey: historyKey, nebulaScroll: point }, "", url);
  render({ keepScroll: keep, scroll: point, reason: "navigate" });
}
export function render(options = {}) {
  for (const fn of listeners) fn(options);
}
export function route() {
  const parts = location.pathname.split("/").filter(Boolean).map(decodeURIComponent);
  return { parts, q: new URLSearchParams(location.search), path: location.pathname };
}
export function withQuery(changes, base = location.pathname + location.search) {
  const u = new URL(base, location.origin);
  for (const [k, v] of Object.entries(changes)) {
    if (v == null || v === "") u.searchParams.delete(k);
    else u.searchParams.set(k, v);
  }
  return u.pathname + (u.search || "");
}
// Live filters update their own results without replacing the focused input or
// adding one Back-history entry for every pause in typing.
export function replaceQuery(changes) {
  history.replaceState({ ...history.state, nebulaKey: historyKey, nebulaScroll: scrollPoint() }, "", withQuery(changes));
}
document.addEventListener("click", (ev) => {
  const a = ev.target.closest("a[href]");
  if (!a || ev.defaultPrevented || ev.button !== 0 || ev.metaKey || ev.ctrlKey || ev.shiftKey || ev.altKey || (a.target && a.target !== "_self") || a.hasAttribute("download")) return;
  const url = new URL(a.href, location.href);
  if (url.origin !== location.origin || url.pathname.startsWith("/api/") || url.pathname.startsWith("/static/")) return;
  if (url.hash && url.pathname === location.pathname && url.search === location.search) return;
  ev.preventDefault();
  go(url.pathname + url.search, { keepScroll: a.hasAttribute("data-keep-scroll") || url.pathname === location.pathname });
});
addEventListener("popstate", (event) => {
  if (skipPops > 0) {
    skipPops--;
    if (!skipPops && pendingGo) { const [u, o] = pendingGo; pendingGo = null; go(u, o); }
    return;
  }
  // a layer whose element left the page (redrawn by fresh data) has nothing to close: skip it
  let top = layers.pop(), stale = false;
  while (top && top.el && !top.el.isConnected) { top.alive = false; stale = true; top = layers.pop(); }
  if (top) { top.alive = false; top.close(); return; }   // the address did not change: only the layer closes
  if (stale) { history.back(); return; }   // nothing visible was left to close: this «back» goes on to the page before
  historyKey = event.state?.nebulaKey || entryId();
  const point = scrollHistory.get(historyKey, event.state?.nebulaScroll || { x: 0, y: 0 });
  render({ keepScroll: true, scroll: point, reason: "history" });
});

// ------------------------------------------------------------ UI bits
// 1.36 (UI Lab 6): one polite live region for screen readers. Several messages within a second become the last one,
// so a burst of live updates is not read out one by one.
let liveTimer = 0, liveText = "";
export function announce(text) {
  liveText = String(text || "");
  if (liveTimer) return;
  liveTimer = setTimeout(() => {
    liveTimer = 0;
    const el = document.getElementById("a11y-live");
    if (!el) return;
    el.textContent = "";
    requestAnimationFrame(() => { el.textContent = liveText; });
  }, 900);
}

export function toast(text, kind = "", { action, onAction, ms = 4200 } = {}) {
  const box = $("#toasts");
  const el = document.createElement("div");
  el.className = "toast " + kind;
  el.setAttribute("role", "status");
  // 1.36 (M3): a short double buzz for an error on a phone (ui-nav.js decides whether to vibrate)
  if (kind === "bad") document.dispatchEvent(new CustomEvent("nebula:haptic", { detail: [30, 60, 30] }));
  el.innerHTML = '<i class="t-dot" aria-hidden="true"></i><span></span><i class="t-time" aria-hidden="true"></i>';
  el.querySelector("span").textContent = text;
  if (action) {
    // 1.30: «Отменить» while the strip runs — recovery instead of «Вы уверены?»
    const b = document.createElement("button");
    b.type = "button";
    b.className = "t-act";
    b.textContent = action;
    b.onclick = () => { el.classList.add("out"); onAction?.(); };
    el.querySelector("span").after(b);
    el.querySelector(".t-time").style.animationDuration = ms + "ms";
  }
  box.append(el);
  // keep the stack short: the oldest card leaves when a fourth arrives
  const all = box.querySelectorAll(".toast:not(.out)");
  if (all.length > 3) all[0].classList.add("out");
  setTimeout(() => el.classList.add("out"), ms);
  setTimeout(() => el.remove(), ms + 500);
}

export function guardSubmit(form, handle) {
  let pending = false;
  return async (event) => {
    event.preventDefault();
    if (pending) return;
    pending = true;
    const controls = [...form.querySelectorAll('button:not([type]), button[type="submit"], input[type="submit"]')];
    const disabled = controls.map((control) => control.disabled);
    const busy = form.getAttribute("aria-busy");
    form.setAttribute("aria-busy", "true");
    controls.forEach((control) => { control.disabled = true; });
    try { return await handle(event); }
    finally {
      pending = false;
      controls.forEach((control, index) => { control.disabled = disabled[index]; });
      if (busy == null) form.removeAttribute("aria-busy");
      else form.setAttribute("aria-busy", busy);
    }
  };
}

export function fitDialogViewport(dialog) {
  const viewport = window.visualViewport;
  if (!viewport) return;
  const sync = () => {
    dialog.style.setProperty("--dialog-viewport-height", viewport.height + "px");
    dialog.style.setProperty("--dialog-viewport-top", viewport.offsetTop + "px");
    dialog.classList.toggle("is-short-viewport", viewport.height <= 700);
  };
  sync();
  viewport.addEventListener("resize", sync);
  viewport.addEventListener("scroll", sync);
  dialog.addEventListener("close", () => {
    viewport.removeEventListener("resize", sync);
    viewport.removeEventListener("scroll", sync);
  }, { once: true });
}

// 1.27: on a phone a dialog is a sheet from the bottom; pulling its handle down far enough closes it.
export function sheetDrag(sheet, handle, close, canStart = () => true) {
  if (!handle) return;
  let y0 = null, dy = 0, raw0 = 0, trail = [];
  const phone = () => window.matchMedia?.("(max-width: 760px)").matches;
  handle.addEventListener("pointerdown", (e) => {
    if (!phone() || e.button !== 0 || e.target.closest("button, a, input, select") || !canStart(e)) return;
    y0 = e.clientY; dy = 0; trail = [[e.timeStamp, e.clientY]];
    handle.setPointerCapture?.(e.pointerId);
    sheet.classList.add("dragging");
  });
  handle.addEventListener("pointermove", (e) => {
    if (y0 == null) return;
    // 1.37 (UI Lab 7, S4): up past the edge the sheet gives a little, like rubber
    const raw = e.clientY - y0;
    raw0 = raw;
    dy = raw >= 0 ? raw : -Math.min(28, -raw * 0.2);
    sheet.style.translate = `0 ${dy}px`;
    trail.push([e.timeStamp, e.clientY]);
    if (trail.length > 6) trail.shift();
  });
  const end = () => {
    if (y0 == null) return;
    y0 = null;
    sheet.classList.remove("dragging");
    sheet.style.transition = "translate var(--dur-2) var(--ease-spring)";
    const [t0, ya] = trail[0], [t1, yb] = trail[trail.length - 1], v = (yb - ya) / Math.max(1, t1 - t0);
    // 1.44 (Ш3): a sheet with two heights — a tap on the grab or a pull up opens it fully, a tap again folds it back
    if (sheet.dataset.detent && (Math.abs(raw0) < 6 || raw0 < -30)) {
      sheet.dataset.detent = raw0 < -30 || sheet.dataset.detent === "half" ? "full" : "half";
      sheet.style.translate = "";
      setTimeout(() => { sheet.style.transition = ""; }, 240);
      raw0 = 0;
      return;
    }
    raw0 = 0;
    if (dy > Math.min(140, sheet.offsetHeight * 0.25) || (v > 0.7 && dy > 12)) {
      sheet.style.transition = "translate var(--dur-1) var(--ease-in)";
      sheet.style.translate = "0 100%";
      setTimeout(() => { close(); sheet.style.translate = ""; sheet.style.transition = ""; }, 200);
    } else {
      sheet.style.translate = "";
      setTimeout(() => { sheet.style.transition = ""; }, 240);
    }
  };
  handle.addEventListener("pointerup", end);
  handle.addEventListener("pointercancel", end);
}

// 1.43: a bottom sheet follows the finger down from anywhere on it — not only from its head — as long as what is under
// the finger is scrolled to its top (otherwise the finger scrolls the content, as everywhere). Released far enough or
// fast enough, it closes; otherwise it springs back. Charts, sliders and fields keep their own gestures.
export function sheetSwipe(sheet, close, { phoneOnly = true, skip = null } = {}) {
  if (!sheet || sheet._swipe) return;
  sheet._swipe = true;
  let t = null;
  const atTop = (target) => {
    for (let n = target; n && n !== sheet.parentElement; n = n.parentElement) if (n.scrollTop > 0) return false;
    return true;
  };
  sheet.addEventListener("touchstart", (e) => {
    t = null;
    if (e.touches.length !== 1 || (phoneOnly && !window.matchMedia?.("(max-width: 760px)").matches)) return;
    // 1.45.1: only what moves under a finger itself keeps the touch (sliders, charts, a text being selected); a field, a
    // switch or a button may start the pull — a vertical drag on them is never a tap
    if (e.target.closest("input[type=range], textarea, canvas, [data-no-swipe], [data-scrub], .plot, .apf-chart")) return;
    if (!atTop(e.target) || skip?.(e)) return;
    t = { y0: e.touches[0].clientY, x0: e.touches[0].clientX, dy: 0, lock: null, trail: [[e.timeStamp, e.touches[0].clientY]] };
  }, { passive: true });
  sheet.addEventListener("touchmove", (e) => {
    if (!t) return;
    const dy = e.touches[0].clientY - t.y0, dx = e.touches[0].clientX - t.x0;
    if (t.lock == null) {
      if (Math.abs(dy) < 8 && Math.abs(dx) < 8) return;
      t.lock = dy > 0 && Math.abs(dy) > Math.abs(dx) * 1.2 ? "down" : "no";
      if (t.lock === "down") sheet.classList.add("dragging");
    }
    if (t.lock !== "down") { t = null; return; }
    e.preventDefault();
    t.dy = Math.max(0, dy);
    sheet.style.translate = `0 ${t.dy}px`;
    t.trail.push([e.timeStamp, e.touches[0].clientY]);
    if (t.trail.length > 6) t.trail.shift();
  }, { passive: false });
  const end = () => {
    if (!t || t.lock !== "down") { t = null; return; }
    const { dy, trail } = t;
    t = null;
    sheet.classList.remove("dragging");
    const [t0, ya] = trail[0], [t1, yb] = trail[trail.length - 1], v = (yb - ya) / Math.max(1, t1 - t0);
    if (dy > Math.min(140, sheet.offsetHeight * 0.25) || (v > 0.6 && dy > 24)) {
      sheet.style.transition = "translate var(--dur-1) var(--ease-in)";
      sheet.style.translate = "0 100%";
      setTimeout(() => { close(); sheet.style.translate = ""; sheet.style.transition = ""; }, 200);
    } else {
      sheet.style.transition = "translate var(--dur-2) var(--ease-spring)";
      sheet.style.translate = "";
      setTimeout(() => { sheet.style.transition = ""; }, 320);
    }
  };
  sheet.addEventListener("touchend", end);
  sheet.addEventListener("touchcancel", end);
}

let modalSerial = 0;
export function modal(title, html, { wide = false, onClose, tall = false } = {}) {
  const opener = document.activeElement;
  const titleId = "nebula-dialog-title-" + ++modalSerial;
  const d = document.createElement("dialog");
  d.className = "modal" + (wide ? " wide" : "");
  d.setAttribute("aria-labelledby", titleId);
  d.innerHTML = `<div class="modal-head"><h2 id="${titleId}">${esc(title)}</h2><button type="button" class="icon-btn" data-close aria-label="Закрыть">${icon("x", 18)}</button></div><div class="modal-body">${html}</div>`;
  document.body.append(d);
  d.addEventListener("click", (e) => {
    if (e.target === d || e.target.closest("[data-close]")) d.close();
  });
  d.addEventListener("close", () => {
    d.remove();
    onClose?.();
    if (document.activeElement === document.body || document.activeElement === d) {
      (opener?.isConnected ? opener : $("#main"))?.focus({ preventScroll: true });
    }
  });
  fitDialogViewport(d);
  // 1.48 (Д4): a dialog leaves as it came, only faster and accelerating; a swipe that already took it away closes at once
  const nativeClose = d.close;
  const closeNow = (value) => nativeClose?.call(d, value);
  d.closeNow = closeNow;
  d.close = (value) => {
    if (!d.open || d.classList.contains("closing")) return;
    if (!globalThis.window || window.matchMedia?.("(prefers-reduced-motion: reduce)").matches || !d.addEventListener) return closeNow(value);
    d.classList.add("closing");
    const done = (e) => {
      if (e?.target && e.target !== d) return;   // a child's animation ending bubbles up here too
      d.removeEventListener("animationend", done);
      clearTimeout(timer);
      if (d.open) closeNow(value);
    };
    d.addEventListener("animationend", done);
    const timer = setTimeout(done, 450);   // whatever happens to the animation, the dialog closes
  };
  d.addEventListener("cancel", (e) => { e.preventDefault(); d.close(); });   // Escape: the same way out
  sheetDrag(d, $(".modal-head", d), () => d.closeNow());
  sheetSwipe(d, () => d.closeNow());
  d.addEventListener("close", pushLayer(() => d.close()), { once: true });   // 1.45: the phone's back closes it
  // 1.44 (Ш3): a long dialog opens on a phone at half the screen with the page still in sight; the grab opens it fully
  if (tall && window.matchMedia?.("(max-width: 760px)").matches) d.dataset.detent = "half";
  d.showModal();
  return d;
}

export function confirmBox(title, text, okText = "Подтвердить", danger = false, { hold = false } = {}) {
  return new Promise((resolve) => {
    let ok = false;
    const d = modal(title, `<p class="muted">${esc(text)}</p><div class="modal-actions"><button class="btn" data-close>Отмена</button><button class="btn ${danger ? "btn-danger" : "btn-primary"} ${hold ? "hold-btn" : ""}" data-ok>${hold ? '<i class="hold-fill" aria-hidden="true"></i>' : ""}<span>${esc(hold ? "Удерживайте: " + okText.toLowerCase() : okText)}</span></button></div>`, {
      onClose: () => resolve(ok),
    });
    const btn = $("[data-ok]", d);
    const done = () => { ok = true; d.close(); };
    if (!hold) { btn.onclick = done; return; }
    // 1.30: a lasting action is confirmed by holding the button for 0,8 s; Enter on the keyboard still works
    let t0 = 0, raf = 0;
    const fill = $(".hold-fill", btn);
    const tick = () => { const k = Math.min(1, (performance.now() - t0) / 800); fill.style.width = k * 100 + "%"; if (k < 1) raf = requestAnimationFrame(tick); else done(); };
    const stop = () => { cancelAnimationFrame(raf); fill.style.width = "0"; };
    btn.onpointerdown = (e) => { e.preventDefault(); t0 = performance.now(); raf = requestAnimationFrame(tick); };
    btn.onpointerup = btn.onpointerleave = btn.onpointercancel = stop;
    btn.onkeydown = (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); done(); } };
  });
}

export function loading(rows = 3) {
  return `<div class="skeleton">${'<div class="sk-line"></div>'.repeat(rows)}</div>`;
}
// retry: true — the page is drawn again (a whole-page error; the shared countdown presses it by itself);
// a string — an attribute for the block's own retry button (1.42: a part of a page retries only itself); false — none.
export function errorBox(e, retry = true) {
  const button = retry === true ? '<button class="btn btn-sm" data-retry>Повторить</button>'
    : retry ? `<button type="button" class="btn btn-sm" ${esc(retry)}>Повторить</button>` : "";
  return `<div class="error-box" role="alert">${icon("alert", 18)}<div><b>Не удалось загрузить данные</b><p>${esc(e?.message || e)}</p></div>${button}</div>`;
}
// 1.27: an empty state with its own small nebula drawing, one line and, where it helps, an action.
const EMPTY_ART = `<svg class="empty-art" viewBox="0 0 116 84" aria-hidden="true"><defs><radialGradient id="emptyCore"><stop offset="0" stop-color="#f5d0fe"/><stop offset=".45" stop-color="#9f7aea"/><stop offset="1" stop-color="#9f7aea" stop-opacity="0"/></radialGradient></defs>
  <circle class="core" cx="58" cy="42" r="22"/><ellipse class="ring" cx="58" cy="42" rx="46" ry="15" transform="rotate(-16 58 42)"/>
  <g class="orbit"><circle class="star" cx="104" cy="36" r="2.4"/><circle class="star" cx="14" cy="48" r="1.6" opacity=".7"/></g>
  <circle class="star" cx="22" cy="14" r="1.2" opacity=".6"/><circle class="star" cx="96" cy="70" r="1" opacity=".5"/><circle class="star" cx="84" cy="10" r=".9" opacity=".6"/></svg>`;
export function emptyBox(title, text = "", action = "") {
  return `<div class="empty-box">${EMPTY_ART}<b>${esc(title)}</b>${text ? `<p>${esc(text)}</p>` : ""}${action ? `<div class="empty-act">${action}</div>` : ""}</div>`;
}

export function starBtn(kind, key, label = "", image = "", withText = false) {
  const on = state.watch.has(kind + ":" + key);
  return `<button class="star-btn ${on ? "on" : ""}" data-star="${kind}" data-key="${esc(key)}" data-label="${esc(label)}" data-image="${esc(image)}" aria-pressed="${on}" aria-label="${on ? "Убрать из избранного" : "В избранное"}">${icon("star", 15)}${withText ? `<span>${on ? "В избранном" : "Избранное"}</span>` : ""}</button>`;
}
document.addEventListener("click", async (ev) => {
  const b = ev.target.closest("[data-star]");
  if (!b) return;
  ev.preventDefault();
  if (!state.user) return state.requireLogin?.("Войдите, чтобы добавлять в избранное");
  const kind = b.dataset.star, key = b.dataset.key;
  try {
    const r = await api("/api/watchlist", { kind, key, label: b.dataset.label, image: b.dataset.image });
    if (r.on) state.watch.set(kind + ":" + key, { kind, key, label: b.dataset.label, image: b.dataset.image });
    else state.watch.delete(kind + ":" + key);
    for (const el of $$(`[data-star="${kind}"][data-key="${CSS.escape(key)}"]`)) {
      el.classList.toggle("on", r.on);
      el.setAttribute("aria-pressed", r.on);
      const t = el.querySelector("span");
      if (t) t.textContent = r.on ? "В избранном" : "Избранное";
      if (r.on) { el.classList.remove("burst"); void el.offsetWidth; el.classList.add("burst"); }
    }
    // 1.30: removing is undone from the toast instead of being asked about first
    if (!r.on) toast("Убрано из избранного", "", { action: "Вернуть", ms: 5000, onAction: () => b.click() });
  } catch (e) {
    toast(e.message, "bad");
  }
});

export function bar(gains, losses) {
  if (gains == null || losses == null) return '<span class="muted">—</span>';
  const g = Math.max(0, gains), l = Math.abs(losses), t = g + l;
  const share = t ? (g / t) * 100 : 50;
  return `<div class="gl"><div class="gl-track"><i style="width:${share.toFixed(1)}%"></i></div><div class="gl-nums"><span class="up">+${compact(g).slice(1)}</span><span class="down">-${compact(l).slice(1)}</span></div></div>`;
}
// 1.26: a small line of history for a figure tile. points: [[t, value], …]; tone follows the first → last change.
let sparkSerial = 0;
export function spark(points, { tone } = {}) {
  const vs = (points || []).map((p) => (Array.isArray(p) ? p[1] : p)).filter((v) => v != null && isFinite(v));
  if (vs.length < 2) return "";
  const lo = Math.min(...vs), hi = Math.max(...vs), span = hi - lo || 1;
  const step = vs.length > 80 ? Math.ceil(vs.length / 80) : 1;
  const pick = vs.filter((_, i) => i % step === 0 || i === vs.length - 1);
  const xy = pick.map((v, i) => [(i / (pick.length - 1)) * 100, 28 - ((v - lo) / span) * 24 + 1]);
  const line = xy.map(([x, y], i) => (i ? "L" : "M") + x.toFixed(2) + " " + y.toFixed(2)).join("");
  const up = (tone ?? (vs[vs.length - 1] >= vs[0] ? "up" : "down")) === "up";
  const id = "spk" + ++sparkSerial, col = up ? "#5ee7a0" : "#ff7186";
  return `<svg class="kspark ${up ? "up" : "down"}" data-vals="${pick.map((v) => v.toFixed(2)).join(",")}" viewBox="0 0 100 30" preserveAspectRatio="none" aria-hidden="true"><defs><linearGradient id="${id}" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stop-color="${col}" stop-opacity=".32"/><stop offset="1" stop-color="${col}" stop-opacity="0"/></linearGradient></defs><path class="a" d="${line}L100 30L0 30Z" fill="url(#${id})"/><path class="l" d="${line}"/></svg>`;
}
export function minibar(value, max, tone = "green") {
  const w = max > 0 ? Math.max(2, Math.min(100, (value / max) * 100)) : 0;
  return `<div class="mb mb-${tone}"><i style="width:${w}%"></i></div>`;
}
export function delta(v, digits = 1, suffix = "%") {
  if (v == null || !isFinite(v)) return "";
  const cls = v > 0 ? "up" : v < 0 ? "down" : "flat";
  return `<span class="delta dpill ${cls}"><svg width="9" height="9" viewBox="0 0 10 10" aria-hidden="true"><path d="M5 1 9 8H1z" fill="currentColor"/></svg>${nf(digits).format(Math.abs(v))}${suffix}</span>`;
}
export function pager(page, size, total, onUrl) {
  const pages = Math.max(1, Math.ceil(total / size));
  if (total <= size) return `<div class="pager"><span class="muted">Показано ${num(total)} из ${num(total)}</span></div>`;
  const list = [];
  for (let i = 1; i <= pages; i++) if (i === 1 || i === pages || Math.abs(i - page) <= 1) list.push(i);
  let html = "", prev = 0;
  for (const i of list) {
    if (i - prev > 1) html += '<span class="pg-gap">…</span>';
    html += `<a class="pg ${i === page ? "cur" : ""}" href="${onUrl(i)}" data-keep-scroll>${i}</a>`;
    prev = i;
  }
  return `<div class="pager"><span class="muted pg-prog">Показано ${num((page - 1) * size + 1)}–${num(Math.min(total, page * size))} из ${num(total)}<i><b style="width:${Math.min(100, ((page * size) / total) * 100).toFixed(1)}%"></b></i></span><div class="pg-list">${page > 1 ? `<a class="pg" href="${onUrl(page - 1)}" data-keep-scroll aria-label="Назад">${icon("left", 14)}</a>` : ""}${html}${page < pages ? `<a class="pg" href="${onUrl(page + 1)}" data-keep-scroll aria-label="Вперёд">${icon("right", 14)}</a>` : ""}</div></div>`;
}

export const TAG_NAMES = {
  whale: "Кит", sniper: "Снайпер", active: "Активный", rookie: "Новичок", hot: "В ударе", top10: "Топ-10", loser: "Серия убытков", big: "Крупная сделка",
};
export function tagChips(tags) {
  return (tags || []).map((t) => `<span class="ttag ttag-${t}">${esc(TAG_NAMES[t] || t)}</span>`).join("");
}

export const CATEGORY_NAMES = {
  overall: "Все", politics: "Политика", sports: "Спорт", crypto: "Крипто", finance: "Финансы", tech: "Технологии",
  economy: "Экономика", culture: "Культура", weather: "Погода", mentions: "Упоминания", esports: "Киберспорт",
  geopolitics: "Геополитика", ai: "ИИ", elections: "Выборы",
};

// Images come through the local /img proxy; when one cannot be loaded put a neutral placeholder in its place.
document.addEventListener("error", (e) => {
  const el = e.target;
  if (el.tagName !== "IMG" || !(el.classList.contains("thumb") || el.classList.contains("av"))) return;
  const ph = document.createElement("span");
  ph.className = el.className + " broken";
  ph.style.width = el.width + "px";
  ph.style.height = el.height + "px";
  ph.style.display = "inline-block";
  ph.setAttribute("aria-hidden", "true");
  el.replaceWith(ph);
}, true);

// ------------------------------------------------------------ copy delay (leader's fill -> our copy)
export function secs(v) {
  return v < 10 ? v.toFixed(1).replace(".", ",") + " с" : v < 120 ? Math.round(v) + " с" : Math.round(v / 60) + " мин";
}
export function delaySummary(rows) {
  const d = rows.filter((r) => r.leader_ts != null).map((r) => Math.max(0, r.at - r.leader_ts)).sort((a, b) => a - b);
  if (!d.length) return "";
  const live = rows.filter((r) => r.leader_ts != null && r.source === "stream").length;
  return `<span class="muted small">Задержка копии: медиана ${secs(d[Math.floor(d.length / 2)])}, 9 из 10 — быстрее ${secs(d[Math.floor(d.length * 0.9)])} · из живого потока ${Math.round((100 * live) / d.length)}%</span>`;
}
