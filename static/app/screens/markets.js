// Рынки (BrowseCatalog / MarketTile): каталог по теме с порядком, подгрузка при прокрутке, «Да»/«Нет» открывают тикет.
import { api } from "../lib/api.js";
import { esc } from "../lib/fmt.js";
import { sk, seg, errorRow, empty, on, staleNote } from "../lib/ui.js";
import { marketTile, bindTiles } from "../lib/market.js";
import { BASE } from "../main.js";

const ORDERS = [["volume", "Объём за сутки"], ["oi", "Ставки"], ["new", "Новые"], ["liquidity", "Ликвидность"]];
const TOPICS = [["", "Все"], ["politics", "Политика"], ["crypto", "Крипто"], ["sports", "Спорт"], ["economy", "Экономика"], ["tech", "Технологии"], ["geopolitics", "Геополитика"], ["culture", "Культура"]];

export default async function markets(ctx) {
  const tag = ctx.arg || "";
  const label = ctx.query.get("l") || TOPICS.find(([s]) => s === tag)?.[1] || tag;
  let order = ctx.query.get("order") || "volume", offset = 0, loading = false, done = false;
  ctx.title(tag ? label : "Рынки");
  const { el } = ctx;
  el.innerHTML = `<h1 class="h1">${esc(tag ? label : "Рынки")}</h1>
    ${tag ? `<a class="link small" href="${BASE}/tags">← все темы</a>` : `<div class="chips">${TOPICS.map(([s, l]) => `<a class="chip ${s === tag ? "on" : ""}" href="${BASE}${s ? `/tags/${s}?l=${encodeURIComponent(l)}` : "/markets"}">${l}</a>`).join("")}<a class="chip" href="${BASE}/tags">Ещё темы…</a></div>`}
    <div data-order>${seg(ORDERS, order)}</div>
    <div data-stale></div>
    <div class="mgrid" data-list>${sk(210)}${sk(210)}${sk(210)}</div>
    <div class="pager" data-pager></div>`;
  const list = el.querySelector("[data-list]"), pager = el.querySelector("[data-pager]");
  bindTiles(el);

  async function load(reset = false) {
    if (loading || (done && !reset)) return;
    loading = true;
    if (reset) { offset = 0; done = false; list.innerHTML = sk(210) + sk(210) + sk(210); }
    pager.innerHTML = reset ? "" : `<span class="spin" style="color:var(--brand)"></span>`;
    try {
      const r = await api(`/api/markets?order=${order}&tag=${encodeURIComponent(tag)}&offset=${offset}`);
      if (!ctx.active()) return;
      const rows = (r?.data || []).filter((e) => e?.contracts?.length && !e.closed);
      if (reset) list.innerHTML = "";
      list.insertAdjacentHTML("beforeend", rows.map((e) => marketTile(e)).join(""));
      offset += (r?.data || []).length;
      done = (r?.data || []).length < 20;
      el.querySelector("[data-stale]").innerHTML = r?.stale && r?.fetched ? staleNote(r.fetched) : "";
      if (!list.children.length) list.innerHTML = empty("Здесь пока пусто", "Активных рынков в этой теме нет.", { ic: "chart" });
      pager.innerHTML = done ? "" : `<button type="button" class="key white small" data-more>Показать ещё</button>`;
    } catch (e) {
      if (!ctx.active()) return;
      if (reset || !list.children.length) errorRow(list, e, () => load(true));
      else errorRow(pager, e, () => load());
    } finally { loading = false; }
  }
  on(el, "click", "[data-order] [data-seg]", (e, b) => {
    order = b.dataset.seg;
    el.querySelectorAll("[data-order] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b)));
    ctx.setQuery({ order: order === "volume" ? null : order });
    load(true);
  });
  on(el, "click", "[data-more]", () => load());
  // подгрузка, когда низ списка близко
  const io = new IntersectionObserver((es) => { if (es.some((x) => x.isIntersecting)) load(); }, { rootMargin: "600px" });
  io.observe(pager);
  ctx.onDispose(() => io.disconnect());
  await load(true);
}
