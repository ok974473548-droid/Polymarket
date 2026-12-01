import assert from "node:assert/strict";
import { test } from "node:test";
import { pageScope } from "../static/js/page-lifecycle.js";

let serial = 0;
const deferred = () => {
  let resolve;
  const promise = new Promise((done) => { resolve = done; });
  return { promise, resolve };
};
const response = (data) => ({ ok: true, status: 200, json: async () => data });
const flush = () => new Promise((resolve) => setImmediate(resolve));
const freshCore = () => import(new URL(`../static/js/core.js?api-test=${++serial}`, import.meta.url));

function environment(t) {
  const names = ["document", "window", "addEventListener", "fetch", "location", "setInterval", "setTimeout"];
  const previous = names.map((name) => [name, Object.getOwnPropertyDescriptor(globalThis, name)]);
  globalThis.document = {
    addEventListener() {}, dispatchEvent() {}, querySelectorAll: () => [],
    querySelector(selector) { throw new Error("Unexpected global page selector: " + selector); },
  };
  globalThis.window = {};
  globalThis.location = { origin: "https://fixture.invalid", pathname: "/api", search: "" };
  globalThis.addEventListener = () => {};
  t.after(() => {
    for (const [name, descriptor] of previous) {
      if (descriptor) Object.defineProperty(globalThis, name, descriptor);
      else delete globalThis[name];
    }
  });
}

test("a slow historical simulation does not hold unrelated navigation GETs", async (t) => {
  environment(t);
  const backtest = deferred(), calls = [];
  globalThis.fetch = (url) => {
    calls.push(url);
    return url === "/api/autopilot/backtest" ? backtest.promise : Promise.resolve(response({ markets: [] }));
  };
  const { api } = await freshCore();
  const writingResult = api("/api/autopilot/backtest", {});
  const readingMarkets = api("/api/markets");
  try {
    await flush();
    assert.deepEqual(calls, ["/api/autopilot/backtest", "/api/markets"]);
    assert.deepEqual(await readingMarkets, { markets: [] });
  } finally {
    backtest.resolve(response({ result: "complete" }));
    await writingResult;
  }
});

test("balance-changing POSTs still hold reads until the write has completed", async (t) => {
  environment(t);
  const deposit = deferred(), calls = [];
  globalThis.fetch = (url) => {
    calls.push(url);
    return url === "/api/account/deposit" ? deposit.promise : Promise.resolve(response({ balance: 1100 }));
  };
  const { api } = await freshCore();
  const writing = api("/api/account/deposit", { amount: 100 });
  const reading = api("/api/account");
  try {
    await flush();
    assert.deepEqual(calls, ["/api/account/deposit"]);
  } finally { deposit.resolve(response({ done: true })); }
  await writing;
  assert.deepEqual(await reading, { balance: 1100 });
  assert.deepEqual(calls, ["/api/account/deposit", "/api/account"]);
});

function apiHost() {
  const nodes = {
    "#try-box": { hidden: true, scrollIntoView() {} },
    "#try-url": { textContent: "" }, "#try-out": { textContent: "" }, "#try-close": {},
  };
  const main = { isConnected: true, innerHTML: "", querySelector: (selector) => nodes[selector] };
  return { main, nodes, click: (url) => main.onclick({ target: { closest: () => ({ dataset: { try: url } }) } }) };
}

test("API runner aborts on navigation and ignores a late result even if transport ignores abort", async (t) => {
  environment(t);
  const pending = deferred();
  let signal;
  globalThis.fetch = (_url, options) => { signal = options.signal; return pending.promise; };
  const { apiPage } = await import("../static/js/pages/api.js");
  const { main, nodes, click } = apiHost();
  apiPage(main);
  const operation = click("/api/markets");
  pageScope(main).dispose();
  main.isConnected = false;
  assert.equal(signal.aborted, true);
  pending.resolve(response({ old: "result" }));
  await operation;
  assert.equal(nodes["#try-out"].textContent, "Загрузка…");
});

test("API runner keeps the latest selected example when an older response arrives last", async (t) => {
  environment(t);
  const first = deferred(), second = deferred(), signals = [];
  globalThis.fetch = (url, options) => {
    signals.push(options.signal);
    return url === "/api/markets" ? first.promise : second.promise;
  };
  const { apiPage } = await import("../static/js/pages/api.js");
  const { main, nodes, click } = apiHost();
  apiPage(main);
  const older = click("/api/markets"), newer = click("/api/hot");
  assert.equal(signals[0].aborted, true);
  second.resolve(response({ latest: true }));
  await newer;
  first.resolve(response({ stale: true }));
  await older;
  assert.equal(nodes["#try-url"].textContent, "/api/hot");
  assert.deepEqual(JSON.parse(nodes["#try-out"].textContent), { latest: true });
  nodes["#try-close"].onclick();
  assert.equal(signals[1].aborted, true);
  assert.equal(nodes["#try-box"].hidden, true);
  pageScope(main).dispose();
});

test("finishing an invitation after leaving admin does not redraw the abandoned page or load its lists", async (t) => {
  environment(t);
  // Importing the shared shell registers schedulers. They are unrelated to this
  // DOM race and must not start background work in this isolated test.
  globalThis.setInterval = () => 0;
  globalThis.setTimeout = () => 0;
  const invitation = deferred(), calls = [];
  globalThis.fetch = (url) => {
    calls.push(url);
    return url === "/api/admin/invite" ? invitation.promise : Promise.resolve(response([]));
  };
  const form = { note: { value: "Example" }, days: { value: "7" }, isConnected: true };
  const dialogNodes = { "#inv-form": form, "#inv-url": { select() {} }, "#inv-copy": {} };
  const attributes = new Map();
  const dialog = { isConnected: false, addEventListener() {}, showModal() {}, querySelector: (selector) => dialogNodes[selector],
    setAttribute: (name, value) => attributes.set(name, value), getAttribute: (name) => attributes.get(name) ?? null };
  document.createElement = () => dialog;
  document.body = { append: (element) => { element.isConnected = true; } };
  const nodes = { "#inv-new": {}, "#inv-list": {}, "#usr-list": {}, "#svc-money": {}, "#svc-box": {}, "#rum-box": {} };
  let renders = 0;
  const main = { isConnected: true, querySelector: (selector) => nodes[selector], set innerHTML(_html) { renders++; } };
  const { state } = await import("../static/js/core.js");
  const { adminPage } = await import("../static/js/pages/admin.js");
  state.user = { id: 1, is_admin: true };
  await adminPage(main);
  nodes["#inv-new"].onclick();
  const submission = form.onsubmit({ preventDefault() {} });
  await flush();
  pageScope(main).dispose();
  main.isConnected = false;
  invitation.resolve(response({ token: "fixture-token", expires: 2000000000 }));
  await submission;
  assert.equal(renders, 1);
  assert.deepEqual(calls, ["/api/admin/health", "/api/admin/rum", "/api/admin/invites", "/api/admin/users", "/api/admin/invite"]);
  assert.equal(typeof dialogNodes["#inv-copy"].onclick, "function", "a still-open invitation dialog keeps its result");
  state.user = null;
});

test("form submission admits one write while pending and preserves disabled controls", async (t) => {
  environment(t);
  const { guardSubmit } = await freshCore();
  const write = deferred();
  const controls = [{ disabled: false }, { disabled: true }];
  const attributes = new Map();
  const form = { querySelectorAll: () => controls, getAttribute: (key) => attributes.get(key) ?? null,
    setAttribute: (key, value) => attributes.set(key, value), removeAttribute: (key) => attributes.delete(key) };
  let calls = 0, prevented = 0;
  const submit = guardSubmit(form, async () => { calls++; await write.promise; return "saved"; });
  const event = { preventDefault() { prevented++; } };
  const first = submit(event);
  assert.equal(attributes.get("aria-busy"), "true");
  assert.deepEqual(controls.map((button) => button.disabled), [true, true]);
  await submit(event);
  assert.equal(calls, 1, "a second submit must not create a second write");
  write.resolve();
  assert.equal(await first, "saved");
  assert.equal(prevented, 2);
  assert.equal(attributes.has("aria-busy"), false);
  assert.deepEqual(controls.map((button) => button.disabled), [false, true]);
});

test("a failed form submission releases pending state and allows a deliberate retry", async (t) => {
  environment(t);
  const { guardSubmit } = await freshCore();
  const controls = [{ disabled: false }], attributes = new Map([["aria-busy", "false"]]);
  const form = { querySelectorAll: () => controls, getAttribute: (key) => attributes.get(key) ?? null,
    setAttribute: (key, value) => attributes.set(key, value), removeAttribute: (key) => attributes.delete(key) };
  let calls = 0;
  const submit = guardSubmit(form, async () => { if (++calls === 1) throw new Error("insufficient funds"); return "saved"; });
  await assert.rejects(submit({ preventDefault() {} }), /insufficient funds/);
  assert.equal(controls[0].disabled, false);
  assert.equal(attributes.get("aria-busy"), "false");
  assert.equal(await submit({ preventDefault() {} }), "saved");
  assert.equal(calls, 2);
});
