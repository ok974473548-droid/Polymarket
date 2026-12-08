// The server's JSON API for the web app: the same answers the Android app reads (android/…/Api.kt).
export class SignedOut extends Error {
  constructor() { super("Войдите снова"); this.name = "SignedOut"; }
}
export class ApiError extends Error {
  constructor(message, status) { super(message); this.name = "ApiError"; this.status = status; }
}

const inflight = new Map();        // identical GETs in flight share one request
const listeners = new Set();       // told when the server says the session is gone

export const onSignedOut = (fn) => (listeners.add(fn), () => listeners.delete(fn));

/** The words for a failure, as the app says them (networkErrorText / serverErrorText). */
export function errorText(e) {
  if (e instanceof SignedOut) return "Войдите снова";
  if (e instanceof ApiError) return e.status >= 500 ? "Сервер не ответил как нужно. Попробуйте ещё раз" : e.message;
  if (e?.name === "AbortError") return "Запрос отменён";
  if (!navigator.onLine) return "Нет сети";
  return "Нет связи с сервером";
}

async function send(path, init) {
  let r;
  try {
    r = await fetch(path, { credentials: "same-origin", cache: "no-store", ...init });
  } catch (e) {
    if (e?.name === "AbortError") throw e;
    throw new TypeError(errorText(e));
  }
  if (r.status === 401) {
    listeners.forEach((fn) => fn());
    throw new SignedOut();
  }
  let data = null;
  const text = await r.text();
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }
  if (!r.ok) throw new ApiError((data && data.error) || `Ошибка ${r.status}`, r.status);
  return data;
}

/** GET (merged with an identical one in flight) or POST when a body is given. */
export function api(path, body, { signal } = {}) {
  if (body !== undefined) {
    return send(path, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body), signal });
  }
  if (!signal && inflight.has(path)) return inflight.get(path);
  const p = send(path, { signal }).finally(() => inflight.delete(path));
  if (!signal) inflight.set(path, p);
  return p;
}

/** Query string from an object, skipping empty values. */
export function qs(params) {
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(params || {})) if (v !== undefined && v !== null && v !== "") q.set(k, v);
  const s = q.toString();
  return s ? "?" + s : "";
}
