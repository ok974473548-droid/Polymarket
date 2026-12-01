// A mounted page owns its requests, timers, charts and refresh callback.
// Kept free of browser globals so navigation races can be tested in Node.
const scopes = new WeakMap();
const signalScopes = new WeakMap();

export function pageScope(element) {
  const root = element.closest?.("#main, main.main") || element;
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

// Match scroll containers by identity rather than their position among unrelated
// strips. A page can insert/remove a chip row without shifting another row's state.
function scrollContainers(root, selector) {
  const occurrences = new Map();
  return [...root.querySelectorAll(selector)].map((element) => {
    const signature = element.dataset?.scrollKey || element.id ||
      `${element.tagName}:${[...element.classList].sort().join(".")}:${element.getAttribute("aria-label") || ""}`;
    const index = occurrences.get(signature) || 0;
    occurrences.set(signature, index + 1);
    return [`${signature}:${index}`, element];
  });
}

export function captureHorizontalScroll(root, selector) {
  return new Map(scrollContainers(root, selector).map(([key, element]) => [key, element.scrollLeft]));
}

export function restoreHorizontalScroll(root, selector, positions, touched = new WeakSet()) {
  for (const [key, element] of scrollContainers(root, selector)) {
    // CSS scroll snapping can give a fresh strip a nonzero initial offset. That
    // is not a user gesture and must not prevent restoring the previous offset.
    if (positions.has(key) && !touched.has(element)) element.scrollLeft = positions.get(key);
  }
}

const activeLink = (element) => element.querySelector('a.cur, a[aria-current="page"]');

export function captureActiveLinks(root, selector) {
  return new Map(scrollContainers(root, selector).map(([key, element]) => [key, activeLink(element)?.getAttribute("href")]));
}

export function revealActiveLinks(root, selector, previous = new Map(), touched = new WeakSet()) {
  for (const [key, element] of scrollContainers(root, selector)) {
    const active = activeLink(element);
    if (!active || touched.has(element) || previous.get(key) === active.getAttribute("href")) continue;
    if (element.scrollWidth <= element.clientWidth) continue;
    const bounds = element.getBoundingClientRect(), link = active.getBoundingClientRect();
    const left = bounds.left + element.clientLeft, right = left + element.clientWidth;
    // Only move the horizontal strip: scrollIntoView can also move the entire page.
    if (link.left < left + 4) element.scrollLeft += link.left - left - 4;
    else if (link.right > right - 4) element.scrollLeft += link.right - right + 4;
  }
}

export function markCurrentLinks(root) {
  for (const strip of root.querySelectorAll(".tabs, .cat-tabs")) {
    for (const link of strip.querySelectorAll("a[href]")) {
      if (link.classList.contains("cur")) link.setAttribute("aria-current", "page");
      else link.removeAttribute("aria-current");
    }
  }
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
