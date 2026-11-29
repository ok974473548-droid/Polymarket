// Share only requests currently in flight. Settled responses are never cached:
// balances, permissions and quotes must not survive a mutation or account change.
export class RequestPool {
  constructor(load) { this.load = load; this.pending = new Map(); }
  get(key, { signal } = {}) {
    if (signal?.aborted) return Promise.reject(new DOMException("Request cancelled", "AbortError"));
    let entry = this.pending.get(key);
    if (!entry) {
      const controller = new AbortController();
      entry = { controller, consumers: new Set() };
      this.pending.set(key, entry);
      entry.promise = Promise.resolve().then(() => this.load(key, controller.signal));
      const remove = () => { if (this.pending.get(key) === entry) this.pending.delete(key); };
      entry.promise.then(remove, remove);
    }
    return new Promise((resolve, reject) => {
      const consumer = {};
      entry.consumers.add(consumer);
      let done = false;
      const finish = (fn, value) => {
        if (done) return;
        done = true;
        signal?.removeEventListener("abort", abort);
        entry.consumers.delete(consumer);
        fn(value);
      };
      const abort = () => {
        finish(reject, new DOMException("Request cancelled", "AbortError"));
        if (!entry.consumers.size) {
          if (this.pending.get(key) === entry) this.pending.delete(key);
          entry.controller.abort();
        }
      };
      signal?.addEventListener("abort", abort, { once: true });
      entry.promise.then((value) => finish(resolve, value), (error) => finish(reject, error));
    });
  }
  clear({ abort = true } = {}) {
    if (abort) for (const entry of this.pending.values()) entry.controller.abort();
    this.pending.clear();
  }
}

function waitFor(promise, signal) {
  if (!signal) return promise;
  if (signal.aborted) return Promise.reject(new DOMException("Request cancelled", "AbortError"));
  return new Promise((resolve, reject) => {
    const abort = () => reject(new DOMException("Request cancelled", "AbortError"));
    signal.addEventListener("abort", abort, { once: true });
    promise.then(resolve, reject).finally(() => signal.removeEventListener("abort", abort));
  });
}

/** A read overlapping a local write must re-read after that write settles. */
export class MutationBarrier {
  constructor(onChange = () => {}) {
    this.revision = 0;
    this.writes = new Set();
    this.onChange = onChange;
  }
  write(fn) {
    this.revision++;
    this.onChange();
    const pending = Promise.resolve().then(fn);
    this.writes.add(pending);
    const finish = () => {
      this.writes.delete(pending);
      this.revision++;
      this.onChange();
    };
    pending.then(finish, finish);
    return pending;
  }
  async read(fn, signal) {
    for (;;) {
      if (this.writes.size) await waitFor(Promise.allSettled([...this.writes]), signal);
      if (signal?.aborted) throw new DOMException("Request cancelled", "AbortError");
      if (this.writes.size) continue;
      const revision = this.revision;
      const result = await fn();
      if (revision === this.revision) return result;
    }
  }
}
