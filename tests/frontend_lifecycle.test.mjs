import { test } from "node:test";
import assert from "node:assert/strict";
import { MutationBarrier, RequestPool } from "../static/js/request-pool.js";
import { captureHorizontalScroll, pageScope, restoreHorizontalScroll, ScrollHistory, trackPageRequest } from "../static/js/page-lifecycle.js";

const deferred = () => {
  let resolve, reject;
  const promise = new Promise((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
};
const tick = () => new Promise((resolve) => queueMicrotask(resolve));

const strip = (classes, left) => ({ tagName: "NAV", id: "", dataset: {}, classList: classes.split(" "), scrollLeft: left, getAttribute: () => null });
const stripRoot = (...elements) => ({ querySelectorAll: () => elements });

test("tab navigation restores a strip even when CSS snapping initialized it at a nonzero offset", () => {
  const before = captureHorizontalScroll(stripRoot(strip("tabs ap-tabs", 160), strip("chips", 40)), "strips");
  const tab = strip("ap-tabs tabs", 5);
  restoreHorizontalScroll(stripRoot(strip("cat-tabs", 0), tab), "strips", before);
  assert.equal(tab.scrollLeft, 160, "inserting another strip must not change the saved identity");
});

test("horizontal restoration preserves a user's newer gesture and also restores saved zero", () => {
  const before = captureHorizontalScroll(stripRoot(strip("tabs", 0), strip("chips", 120)), "strips");
  const tabs = strip("tabs", 5), chips = strip("chips", 240);
  restoreHorizontalScroll(stripRoot(tabs, chips), "strips", before, new WeakSet([chips]));
  assert.equal(tabs.scrollLeft, 0);
  assert.equal(chips.scrollLeft, 240);
});

test("concurrent identical GETs share one request; settled balances are never cached", async () => {
  let calls = 0;
  const first = deferred();
  const pool = new RequestPool(() => ++calls === 1 ? first.promise : { balance: 900 });
  const a = pool.get("/api/account"), b = pool.get("/api/account");
  await tick();
  assert.equal(calls, 1);
  first.resolve({ balance: 1000 });
  assert.deepEqual(await a, await b);
  assert.deepEqual(await pool.get("/api/account"), { balance: 900 });
  assert.equal(calls, 2);
});

test("cancelling one page does not cancel another consumer of its GET", async () => {
  const answer = deferred();
  let sharedSignal;
  const pool = new RequestPool((_key, signal) => { sharedSignal = signal; return answer.promise; });
  const page = new AbortController();
  const abandoned = pool.get("/api/autopilot", { signal: page.signal });
  const current = pool.get("/api/autopilot");
  await tick();
  page.abort();
  await assert.rejects(abandoned, { name: "AbortError" });
  assert.equal(sharedSignal.aborted, false);
  answer.resolve({ account: 1 });
  assert.deepEqual(await current, { account: 1 });
});

test("a request without remaining consumers aborts and is not reused on the next page", async () => {
  let calls = 0, firstSignal;
  const oldAnswer = deferred();
  const pool = new RequestPool((_key, signal) => {
    if (++calls === 1) { firstSignal = signal; return oldAnswer.promise; }
    return "new page";
  });
  const controller = new AbortController();
  const old = pool.get("positions", { signal: controller.signal });
  await tick();
  controller.abort();
  await assert.rejects(old, { name: "AbortError" });
  assert.equal(firstSignal.aborted, true);
  assert.equal(await pool.get("positions"), "new page");
  oldAnswer.resolve("stale page");
  await tick();
  assert.equal(await pool.get("positions"), "new page");
});

test("an old response cannot evict a replacement request with the same URL", async () => {
  const oldAnswer = deferred(), newAnswer = deferred();
  let calls = 0;
  const pool = new RequestPool(() => ++calls === 1 ? oldAnswer.promise : newAnswer.promise);
  const controller = new AbortController();
  const abandoned = pool.get("prices", { signal: controller.signal });
  await tick();
  controller.abort();
  await assert.rejects(abandoned);
  const fresh = pool.get("prices");
  await tick();
  oldAnswer.resolve("old");
  await tick(); await tick();
  const alsoFresh = pool.get("prices");
  assert.equal(calls, 2);
  newAnswer.resolve("current");
  assert.deepEqual(await Promise.all([fresh, alsoFresh]), ["current", "current"]);
});

test("failed GETs are removed so retry can make a new request", async () => {
  let calls = 0;
  const pool = new RequestPool(() => { if (++calls === 1) throw new Error("offline"); return "back online"; });
  await assert.rejects(pool.get("markets"), /offline/);
  assert.equal(await pool.get("markets"), "back online");
});

test("a mutation invalidates in-flight reuse without cancelling another submitted operation", async () => {
  const oldAnswer = deferred();
  let calls = 0, oldSignal;
  const pool = new RequestPool((_key, signal) => {
    if (++calls === 1) { oldSignal = signal; return oldAnswer.promise; }
    return 1100;
  });
  const old = pool.get("balance");
  await tick();
  pool.clear({ abort: false });
  assert.equal(oldSignal.aborted, false);
  assert.equal(await pool.get("balance"), 1100);
  oldAnswer.resolve(1000);
  assert.equal(await old, 1000);
});

test("already aborted callers never start a network request", async () => {
  const controller = new AbortController(); controller.abort();
  const pool = new RequestPool(() => assert.fail("unexpected request"));
  await assert.rejects(pool.get("closed page", { signal: controller.signal }), { name: "AbortError" });
});

test("a balance fetched before a deposit cannot overwrite the balance after the deposit", async () => {
  const barrier = new MutationBarrier();
  const before = deferred(), deposit = deferred();
  let reads = 0;
  const reading = barrier.read(() => ++reads === 1 ? before.promise : Promise.resolve(1500));
  const writing = barrier.write(() => deposit.promise);
  before.resolve(1000);
  await tick(); await tick();
  assert.equal(reads, 1, "do not re-read until the deposit has completed");
  deposit.resolve();
  await writing;
  assert.equal(await reading, 1500);
  assert.equal(reads, 2);
});

test("navigation can cancel a read waiting for a write without cancelling the write", async () => {
  const barrier = new MutationBarrier();
  const order = deferred();
  const writing = barrier.write(() => order.promise);
  const controller = new AbortController();
  const reading = barrier.read(() => assert.fail("cancelled read must not load"), controller.signal);
  controller.abort();
  await assert.rejects(reading, { name: "AbortError" });
  order.resolve("order accepted");
  assert.equal(await writing, "order accepted");
});

test("failed writes release waiting reads so an API failure cannot freeze the page", async () => {
  const barrier = new MutationBarrier();
  const mutation = deferred();
  const writing = barrier.write(() => mutation.promise);
  const reading = barrier.read(async () => 1000);
  mutation.reject(new Error("insufficient funds"));
  await assert.rejects(writing, /insufficient funds/);
  assert.equal(await reading, 1000);
});

test("page scope is shared by its descendants and disposes resources exactly once", () => {
  const root = { isConnected: true };
  const child = { closest: () => root };
  const scope = pageScope(root);
  assert.equal(pageScope(child), scope);
  assert.equal(pageScope(root), scope);
  let cleaned = 0;
  scope.onDispose(() => cleaned++);
  scope.dispose(); scope.dispose();
  assert.equal(cleaned, 1);
  assert.equal(scope.active(), false);
  assert.equal(scope.signal.aborted, true);
  scope.onDispose(() => cleaned++);
  assert.equal(cleaned, 2);
});

test("a detached old page is inactive even before its late request resolves", async () => {
  const root = { isConnected: true };
  const scope = pageScope(root);
  const request = deferred();
  const result = trackPageRequest(scope.signal, request.promise).then(() => scope.active());
  root.isConnected = false;
  request.resolve("old data");
  assert.equal(await result, false);
});

test("page settlement waits for requests started by another request continuation", async () => {
  const scope = pageScope({ isConnected: true });
  const first = deferred(), second = deferred();
  const chain = trackPageRequest(scope.signal, first.promise).then(() => trackPageRequest(scope.signal, second.promise));
  let settled = false;
  const waiting = scope.settled().then(() => { settled = true; });
  first.resolve();
  await tick(); await tick();
  assert.equal(settled, false);
  second.resolve();
  await chain; await waiting;
  assert.equal(settled, true);
});

test("leaving a page unblocks its settlement even if an upstream request hangs", async () => {
  const scope = pageScope({ isConnected: true });
  const forever = deferred();
  trackPageRequest(scope.signal, forever.promise);
  const settled = scope.settled();
  scope.dispose();
  await settled;
});

test("background refresh has only one execution per page and cannot commit an abandoned result", async () => {
  const scope = pageScope({ isConnected: true });
  const request = deferred();
  let calls = 0;
  scope.refresh(async () => { calls++; await request.promise; });
  const first = scope.update();
  assert.equal(await scope.update(), null);
  assert.equal(calls, 1);
  scope.dispose();
  request.resolve();
  assert.equal(await first, false);
  assert.equal(await scope.update(), false);
});

test("Back and Forward keep independent scroll positions for repeated visits to one URL", () => {
  const history = new ScrollHistory(2);
  history.save("first-portfolio-visit", { x: 0, y: 1720 });
  history.save("second-portfolio-visit", { x: 80, y: 250 });
  assert.deepEqual(history.get("first-portfolio-visit"), { x: 0, y: 1720 });
  assert.deepEqual(history.get("second-portfolio-visit"), { x: 80, y: 250 });
  history.save("markets", { x: 0, y: 0 });
  assert.deepEqual(history.get("first-portfolio-visit"), { x: 0, y: 0 });
  assert.deepEqual(history.get("second-portfolio-visit"), { x: 80, y: 250 });
});
