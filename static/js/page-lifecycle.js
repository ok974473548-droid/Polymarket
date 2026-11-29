// A mounted page owns its requests, timers, charts and refresh callback.
// Kept free of browser globals so navigation races can be tested in Node.
const scopes = new WeakMap();
const signalScopes = new WeakMap();

export function pageScope(element) {
  const root = element.closest?.("#main") || element;
  if (scopes.has(root)) return scopes.get(root);
  const controller = new AbortController();
  const cleanups = new Set();
  const idle = new Set();
  let disposed = false, pending = 0, refresh = null, refreshing = false;
  const notify = () => queueMicrotask(() => {
    if (pending && !disposed) return;
    for (const resolve of idle) resolve();
    idle.clear();
  });
  const scope = {
    signal: controller.signal,
    active: () => !disposed && root.isConnected !== false,
    onDispose(fn) {
      if (disposed) fn();
      else cleanups.add(fn);
      return () => cleanups.delete(fn);
    },
    refresh(fn) { refresh = fn; },
    get refreshable() { return !!refresh; },
    async update() {
      if (!scope.active() || !refresh) return false;
      if (refreshing) return null;
      refreshing = true;
      try {
        await refresh();
        return scope.active();
      } finally {
        refreshing = false;
      }
    },
    track(promise) {
      pending++;
      const done = () => { pending--; notify(); };
      promise.then(done, done);
      return promise;
    },
    settled() {
      return new Promise((resolve) => { idle.add(resolve); notify(); });
    },
    dispose() {
      if (disposed) return;
      disposed = true;
      refresh = null;
      controller.abort();
      for (const cleanup of cleanups) {
        try { cleanup(); } catch (error) { console.error(error); }
      }
      cleanups.clear();
      notify();
    },
  };
  scopes.set(root, scope);
  signalScopes.set(controller.signal, scope);
  return scope;
}

export function trackPageRequest(signal, promise) {
  return signalScopes.get(signal)?.track(promise) || promise;
}

/** Scroll history belongs to history entries, including two visits to one URL. */
export class ScrollHistory {
  constructor(limit = 100) { this.limit = limit; this.positions = new Map(); }
  save(key, point) {
    this.positions.delete(key);
    this.positions.set(key, { x: point.x, y: point.y });
    if (this.positions.size > this.limit) this.positions.delete(this.positions.keys().next().value);
  }
  get(key, fallback = { x: 0, y: 0 }) { return this.positions.get(key) || fallback; }
}
