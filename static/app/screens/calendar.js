// Календарь (1.51): открытые события, которые закончатся в ближайшие дни, по дням; внутри дня — по времени.
import { api } from "../lib/api.js";
import { esc } from "../lib/fmt.js";
import { sk, seg, errorRow, empty, on } from "../lib/ui.js";
import { calRow } from "./analytics.js";

const SPANS = [["1", "Сутки"], ["3", "3 дня"], ["7", "Неделя"], ["30", "Месяц"]];

const dayTitle = (ts) => {
  const d = new Date(ts * 1000), now = new Date();
  const key = (x) => x.toDateString();
  const tomorrow = new Date(now.getTime() + 86400000);
  if (key(d) === key(now)) return "Сегодня";
  if (key(d) === key(tomorrow)) return "Завтра";
  return d.toLocaleDateString("ru-RU", { weekday: "long", day: "numeric", month: "long" });
};

export default async function calendar(ctx) {
  ctx.title("Календарь");
  const { el } = ctx;
  let days = SPANS.some(([k]) => k === ctx.query.get("days")) ? ctx.query.get("days") : "7";
  el.innerHTML = `<h1 class="h1">Календарь</h1><p class="muted small" style="margin:-6px 0 0">Самые торгуемые события, которые решатся в выбранный срок</p>
    <div data-span>${seg(SPANS, days)}</div><div data-list>${sk(300)}</div>`;
  const host = el.querySelector("[data-list]");
  async function load() {
    host.innerHTML = sk(300);
    try {
      const r = (await api(`/api/calendar?days=${days}`))?.data;
      if (!ctx.active()) return;
      const rows = r?.rows || [];
      if (!rows.length) { host.innerHTML = empty("Ничего не решается", "Попробуйте срок подлиннее.", { ic: "clock" }); return; }
      const groups = new Map();
      for (const x of rows) {
        const t = dayTitle(x.end);
        if (!groups.has(t)) groups.set(t, []);
        groups.get(t).push(x);
      }
      host.innerHTML = [...groups].map(([title, list]) => `<section class="shelf"><div class="section"><h2>${esc(title[0].toUpperCase() + title.slice(1))}</h2><span class="muted small">${list.length}</span></div>
        <div class="tile"><div class="list">${list.map(calRow).join("")}</div></div></section>`).join("");
    } catch (e) { if (ctx.active()) errorRow(host, e, load); }
  }
  on(el, "click", "[data-span] [data-seg]", (e, b) => {
    days = b.dataset.seg; ctx.setQuery({ days });
    el.querySelectorAll("[data-span] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b)));
    load();
  });
  await load();
}
