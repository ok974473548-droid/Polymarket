// Run via trader-parity.cjs --shared-gestures to reuse its isolated Pixel 7 site and API fixtures.
const assert = require("node:assert/strict");
const { mkdir, writeFile } = require("node:fs/promises");
const { join } = require("node:path");

module.exports = async function sharedGestures(page, context, origin, requests) {
  const dir = join(__dirname, "../../android/docs/parity/nav-shared");
  await mkdir(dir, { recursive: true });
  const shot = name => page.screenshot({path: join(dir, "web-" + name + ".png"), scale: "css"});
  const client = await context.newCDPSession(page);
  const touch = (type, x, y) => client.send("Input.dispatchTouchEvent", {
    type, touchPoints: type === "touchEnd" ? [] : [{id: 1, x, y}],
  });
  const scroll = (target, top) => target.evaluate((el, y) => scrollTo({
    top: scrollY + el.getBoundingClientRect().top - y, behavior: "instant",
  }), top);
  const plot = page.locator("#pplot");
  await plot.locator("canvas").first().waitFor();
  await scroll(plot, 180);
  await page.waitForTimeout(400);
  const b = await plot.boundingBox();
  const tip = plot.locator(".chart-tip");
  const y = b.y + 100;
  const cursor = [];
  const before = requests.length;
  await touch("touchStart", b.x + b.width * .31, y);
  try {
    await tip.waitFor({timeout: 4000});
    for (const [name, fraction] of [["cursor-left", .31], ["cursor-right", .65]]) {
      await touch("touchMove", b.x + b.width * fraction, y);
      await page.waitForTimeout(180);
      assert.ok(await tip.isVisible());
      cursor.push(await tip.innerText());
      await shot(name);
    }
  } finally { await touch("touchEnd"); }
  assert.notEqual(cursor[0], cursor[1]);
  assert.equal(new URL(page.url()).searchParams.get("tab"), null);
  assert.ok(!requests.slice(before).some(([,path]) => path === "trader/positions"));
  await page.goto(origin + "/traders");
  const periods = page.locator(".tr-period");
  const day = periods.getByText("День", {exact:true});
  const all = periods.getByText("Всё время", {exact:true});
  await scroll(periods, 190);
  await page.waitForTimeout(450);
  assert.ok((await all.getAttribute("class")).includes("cur"));
  const center = async el => {
    const r = await el.boundingBox();
    return [r.x + r.width/2, r.y + r.height/2];
  };
  const [start, end] = await Promise.all([center(all),center(day)]);
  await touch("touchStart", ...start);
  try {
    await touch("touchMove", (start[0] + end[0])/2, start[1]);
    await touch("touchMove", end[0]+4, end[1]);
    await periods.locator(".scrub-over").waitFor();
    assert.equal(await periods.locator(".scrub-over").innerText(),"День");
    assert.equal(new URL(page.url()).searchParams.get("period"), null);
    await shot("period-drag");
  } finally { await touch("touchEnd"); }
  await page.waitForURL(url => url.searchParams.get("period") === "day");
  await periods.locator("a.cur").filter({hasText:"День"}).waitFor();
  await page.waitForTimeout(500);
  await scroll(periods, 190);
  await shot("period-day");
  await page.goto(origin + "/settings");
  const vibration = page.locator("button[data-haptics]");
  await scroll(vibration, 210);
  const calls = await page.evaluate(async () => {
    const {haptic, hapticsOn} = await import("/static/js/nav/shared.js");
    const out = [];
    navigator.vibrate = (pattern) => { out.push(pattern); return true; };
    return (window.sharedHaptics = {out, haptic, hapticsOn}, hapticsOn());
  });
  assert.ok(calls);
  const toggle = async enabled => {
    await vibration.click();
    assert.equal(await vibration.locator("em").textContent(),enabled ? "вкл" : "выкл");
    assert.equal(await page.evaluate(() => window.sharedHaptics.hapticsOn()), enabled);
    await shot(enabled ? "vibration-on" : "vibration-off");
  };
  await toggle(false);
  assert.equal(await page.evaluate(() => window.sharedHaptics.haptic()), false);
  await toggle(true);
  assert.ok(await page.evaluate(() => window.sharedHaptics.haptic()));
  const patterns = await page.evaluate(() => window.sharedHaptics.out);
  assert.deepEqual(patterns, [[20],[15]]);
  await writeFile(join(dir,"web-gestures.json"), JSON.stringify({cursor, patterns}, null, 2) + "\n");
};
