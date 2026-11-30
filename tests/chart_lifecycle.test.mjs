import assert from 'node:assert/strict';
import { test } from 'node:test';

const chartModule = new URL('../static/js/chart.js', import.meta.url);
let serial = 0;

function environment(t) {
  const names = ['window', 'document', 'ResizeObserver'];
  const previous = names.map((name) => [name, Object.getOwnPropertyDescriptor(globalThis, name)]);
  const scripts = [], charts = [], observers = [];
  globalThis.window = { innerWidth: 1280, innerHeight: 800 };
  globalThis.document = {
    head: { append: (script) => scripts.push(script) },
    createElement: (tag) => ({ tag, style: {}, remove() { this.removed = true; } }),
  };
  globalThis.ResizeObserver = class {
    constructor(fn) { this.fn = fn; observers.push(this); }
    observe() {}
    disconnect() { this.disconnected = true; }
  };
  const library = {
    ColorType: { Solid: 'solid' }, CrosshairMode: { Magnet: 'magnet' }, LineSeries: {}, AreaSeries: {},
    createChart() {
      const chart = {
        lines: [], removes: 0,
        addSeries(_kind, opts) {
          const line = { opts, setData() {}, options() { return this.opts; }, applyOptions(next) { Object.assign(this.opts, next); } };
          this.lines.push(line);
          return line;
        },
        timeScale: () => ({ fitContent() {} }), subscribeCrosshairMove() {}, applyOptions() {},
        remove() { this.removes++; },
      };
      charts.push(chart);
      return chart;
    },
  };
  const host = () => ({
    innerHTML: '', style: {}, isConnected: true, clientWidth: 640,
    classList: { add() {} }, append() {},
  });
  t.after(() => {
    for (const [name, descriptor] of previous) {
      if (descriptor) Object.defineProperty(globalThis, name, descriptor);
      else delete globalThis[name];
    }
  });
  return { scripts, charts, observers, library, host };
}
const series = [{ name: 'Результат', points: [[1, 1], [2, 2]] }];
const flush = () => new Promise((resolve) => setImmediate(resolve));
const freshModule = () => import(chartModule.href + '?case=' + ++serial);

test('an empty chart never downloads the vendor library', async (t) => {
  const e = environment(t), { lineChart } = await freshModule();
  const host = e.host(), chart = lineChart(host, [{ name: 'Пусто', points: [] }]);
  assert.equal(e.scripts.length, 0);
  assert.match(host.innerHTML, /Нет истории/);
  chart.destroy();
});

test('concurrent charts share one load and a disposed page cannot mount a late chart', async (t) => {
  const e = environment(t), { lineChart } = await freshModule();
  const first = lineChart(e.host(), series);
  const second = lineChart(e.host(), series);
  second.setVisible(0, false);
  first.destroy();
  assert.equal(e.scripts.length, 1);
  window.LightweightCharts = e.library;
  e.scripts[0].onload();
  await flush();
  assert.equal(e.charts.length, 1);
  assert.equal(e.charts[0].lines[0].opts.visible, false);
  second.destroy();
  second.destroy();
  assert.equal(e.charts[0].removes, 1, 'chart destruction is idempotent');
  assert.equal(e.observers[0].disconnected, true);
});

test('a detached host is ignored when the vendor arrives', async (t) => {
  const e = environment(t), { lineChart } = await freshModule();
  const host = e.host();
  lineChart(host, series);
  host.isConnected = false;
  window.LightweightCharts = e.library;
  e.scripts[0].onload();
  await flush();
  assert.equal(e.charts.length, 0);
});

test('a failed vendor request is recoverable on the next chart', async (t) => {
  const e = environment(t), { lineChart } = await freshModule();
  const host = e.host();
  lineChart(host, series);
  e.scripts[0].onerror();
  await flush();
  assert.match(host.innerHTML, /Не удалось загрузить/);
  assert.equal(e.scripts[0].removed, true);
  const chart = lineChart(e.host(), series);
  assert.equal(e.scripts.length, 2);
  window.LightweightCharts = e.library;
  e.scripts[1].onload();
  await flush();
  assert.equal(e.charts.length, 1);
  chart.destroy();
});
