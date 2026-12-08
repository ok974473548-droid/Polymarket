// Трейдеры (TradersScreen.kt): рейтинг с видами «Прибыль» / «В форме» / «Объём», период и тема, подгрузка страниц.
import { api } from "../lib/api.js";
import { esc, compact, nameOf, signClass, pctPlain } from "../lib/fmt.js";
import { pic, sk, seg, errorRow, empty, on } from "../lib/ui.js";
import { BASE } from "../main.js";

const VIEWS = [["pnl", "Прибыль"], ["pnl_15d", "В форме"], ["roi", "Доходность"], ["volume", "Объём"]];
const PERIODS = [["all", "Всё время"], ["month", "Месяц"], ["week", "Неделя"], ["day", "Сутки"]];
const CATS = [["overall", "Все"], ["politics", "Политика"], ["sports", "Спорт"], ["crypto", "Крипто"], ["economics", "Экономика"], ["culture", "Культура"]];

export default async function traders(ctx) {
  ctx.title("Трейдеры");
  const { el } = ctx;
  let sort = ctx.query.get("sort") || "pnl", period = ctx.query.get("period") || "all", category = ctx.query.get("category") || "overall";
  let page = 1, done = false, loading = false, tags = {};
  el.innerHTML = `<h1 class="h1">Трейдеры</h1>
    <div class="chips" data-cats>${CATS.map(([v, l]) => `<button type="button" class="chip ${v === category ? "on" : ""}" data-cat="${v}">${l}</button>`).join("")}</div>
    <div data-sort>${seg(VIEWS, sort)}</div>
    <div data-period ${sort === "roi" ? "" : "hidden"}>${seg(PERIODS, period)}</div>
    <div class="tile" data-list>${sk(500, "border-radius:14px")}</div><div class="pager" data-pager></div>`;
  const list = el.querySelector("[data-list]"), pager = el.querySelector("[data-pager]");

  const figure = (t) => {
    if (sort === "pnl_15d") return [t.pct_15d != null ? (t.pct_15d >= 0 ? "+" : "−") + Math.abs(t.pct_15d).toLocaleString("ru-RU", { maximumFractionDigits: 1 }) + "%" : compact(t.pnl_15d), "за 15 дней", signClass(t.pnl_15d)];
    if (sort === "roi") return [t.roi != null ? (t.roi >= 0 ? "+" : "−") + Math.abs(t.roi * 100).toLocaleString("ru-RU", { maximumFractionDigits: 1 }) + "%" : "—", "доходность", signClass(t.roi)];
    if (sort === "volume") return [compact(t.volume), "объём", ""];
    return [compact(t.pnl), "прибыль", signClass(t.pnl)];
  };
  const row = (t) => {
    const [v, l, c] = figure(t);
    return `<a class="li" href="${BASE}/traders/${esc(t.wallet)}"><span class="muted small" style="width:26px;text-align:right">${t.rank}</span>${pic(t.image, nameOf(t.name, t.wallet), "round")}
      <span class="main"><b>${esc(nameOf(t.name, t.wallet))}</b><small>${t.pwin != null ? "побед " + pctPlain(t.pwin / 100) : ""}${t.settled ? " · " + t.settled.toLocaleString("ru-RU") + " ставок" : ""}${(t.tags || []).filter((x) => x !== "top10").slice(0, 2).map((x) => " · " + esc(tags[x] || x)).join("")}</small></span>
      <span class="side"><b class="${c}">${v}</b><small class="muted">${l}</small></span></a>`;
  };
  async function load(reset) {
    if (loading || (done && !reset)) return;
    loading = true;
    if (reset) { page = 1; done = false; list.innerHTML = sk(500, "border-radius:14px"); }
    try {
      const r = await api(`/api/traders?sort=${sort}&dir=desc&period=${period}&category=${category}&page=${page}&size=25`);
      if (!ctx.active()) return;
      tags = r?.tags || tags;
      const rows = r?.rows || [];
      if (reset) list.innerHTML = rows.length ? `<div class="list"></div>` : empty("Здесь пока никого", "Рейтинг этой темы ещё собирается.");
      list.querySelector(".list")?.insertAdjacentHTML("beforeend", rows.map(row).join(""));
      done = rows.length < 25 || page * 25 >= (r?.total || 0);
      page += 1;
      pager.innerHTML = done ? "" : `<button type="button" class="key white small" data-more>Показать ещё</button>`;
    } catch (e) { if (ctx.active()) errorRow(reset ? list : pager, e, () => load(reset)); }
    finally { loading = false; }
  }
  const pick = (attr, b) => el.querySelectorAll(`[${attr}] [data-seg]`).forEach((x) => x.setAttribute("aria-selected", String(x === b)));
  on(el, "click", "[data-sort] [data-seg]", (e, b) => { sort = b.dataset.seg; pick("data-sort", b); el.querySelector("[data-period]").hidden = sort !== "roi"; ctx.setQuery({ sort: sort === "pnl" ? null : sort }); load(true); });
  on(el, "click", "[data-period] [data-seg]", (e, b) => { period = b.dataset.seg; pick("data-period", b); ctx.setQuery({ period: period === "all" ? null : period }); load(true); });
  on(el, "click", "[data-cat]", (e, b) => { category = b.dataset.cat; el.querySelectorAll("[data-cat]").forEach((x) => x.classList.toggle("on", x === b)); ctx.setQuery({ category: category === "overall" ? null : category }); load(true); });
  on(el, "click", "[data-more]", () => load(false));
  const io = new IntersectionObserver((es) => { if (es.some((x) => x.isIntersecting)) load(false); }, { rootMargin: "600px" });
  io.observe(pager);
  ctx.onDispose(() => io.disconnect());
  await load(true);
}
