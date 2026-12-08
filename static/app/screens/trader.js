// Профиль трейдера (TraderScreen.kt): сумма, прибыль по периодам, кривая, ставки и сделки, избранное, копирование.
import { api, errorText } from "../lib/api.js";
import { esc, usd, signedUsd, compact, cents, shares, ago, nameOf, signClass, pctPlain } from "../lib/fmt.js";
import { pic, sk, seg, errorRow, empty, on, tell, sheet, busy, haptic } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { probChart } from "../lib/market.js";
import { state, emit } from "../lib/state.js";
import { BASE } from "../main.js";

const PERIODS = [["day", "Сутки"], ["week", "Неделя"], ["month", "Месяц"], ["all", "Всё"]];
const WINDOWS = [["1w", "Неделя"], ["1m", "Месяц"], ["all", "Всё"]];
const yn = (n) => n === "Yes" ? "Да" : n === "No" ? "Нет" : n;

export default async function trader(ctx) {
  const wallet = ctx.arg;
  const { el } = ctx;
  let period = "month", win = "1m", tab = "open", watched = false;
  el.innerHTML = skHead();
  const t = await api(`/api/trader?wallet=${encodeURIComponent(wallet)}`, undefined, { signal: ctx.signal });
  if (!ctx.active()) return;
  const st = t?.stats || {};
  const name = nameOf(st.name, wallet);
  ctx.title(name);
  el.innerHTML = `<div class="row" style="gap:14px">${pic(st.image, name, "lg round")}<div class="grow"><h1 class="h2" style="font:700 22px/1.2 var(--display)">${esc(name)}</h1>
      <div class="tiny muted" style="margin-top:4px">${t?.overall?.rank ? `#${t.overall.rank} по прибыли · ` : ""}${t?.profile?.join_date ? "с " + new Date(t.profile.join_date * 1000).toLocaleDateString("ru-RU", { month: "long", year: "numeric" }) : ""}</div></div>
      <button type="button" class="key white small" data-watch aria-label="В избранное">${icon("star", 18)}</button></div>
    <div class="tile hero"><div class="grid2"><div class="fig"><small>Прибыль всего</small><b class="mid ${signClass(t?.overall?.pnl)}" style="font-size:22px">${compact(t?.overall?.pnl)}</b></div>
      <div class="fig"><small>Сейчас в позициях</small><b class="mid" style="font-size:22px">${compact(t?.networth)}</b></div></div>
      <div data-period style="margin-top:12px">${seg(PERIODS, period)}</div><div class="grid3" data-pfig style="margin-top:10px"></div></div>
    <div class="row"><button type="button" class="key wide" data-copy>${icon("swap", 18)}Копировать сделки</button></div>
    <div class="tile"><b>Прибыль во времени</b><div class="chart-box" data-chart style="min-height:160px;margin-top:6px">${sk(160)}</div><div data-win style="margin-top:8px">${seg(WINDOWS, win)}</div></div>
    <div class="tile"><div class="kv">${[["Ставок решено", (st.positions || 0).toLocaleString("ru-RU")], ["Доля побед", st.win_rate != null ? pctPlain(st.win_rate / 100) : "—"],
      ["Крупнейший выигрыш", compact(t?.profile?.biggest_win)], ["Объём", compact(t?.overall?.volume)], ["Наибольший спад", compact(t?.history?.max_dd)],
      ["Месяцев в плюсе", t?.history?.months ? `${t.history.months_up} из ${t.history.months}` : "—"]].map(([k, v]) => `<div><span>${k}</span><span>${v}</span></div>`).join("")}</div></div>
    <div class="tabs fit" role="tablist" data-tabs>${[["open", "Открытые"], ["closed", "Закрытые"], ["trades", "Сделки"]].map(([v, l]) => `<button type="button" class="tab" role="tab" data-tab="${v}" aria-selected="${v === tab}">${l}</button>`).join("")}</div>
    <div class="tile" data-list>${sk(260)}</div>`;
  const $ = (q) => el.querySelector(q);

  function figs() {
    const p = t?.pstats?.[period] || {};
    $("[data-pfig]").innerHTML = [["Прибыль", `<span class="${signClass(p.pnl)}">${compact(p.pnl)}</span>`], ["Доходность", p.cost ? `<span class="${signClass(p.pnl)}">${(p.pnl >= 0 ? "+" : "−") + Math.abs(p.pnl / p.cost * 100).toFixed(1).replace(".", ",")}%</span>` : "—"],
      ["Побед", p.n ? `${pctPlain(p.wins / p.n)} из ${p.n}` : "—"]].map(([k, v]) => `<div class="fig"><small>${k}</small><b>${v}</b></div>`).join("");
  }
  figs();
  on(el, "click", "[data-period] [data-seg]", (e, b) => { period = b.dataset.seg; el.querySelectorAll("[data-period] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b))); figs(); });

  async function chart() {
    try {
      const r = await api(`/api/trader/pnl?wallet=${encodeURIComponent(wallet)}&window=${win}`);
      if (!ctx.active()) return;
      const pts = (r?.data || []).map((x) => [x.t, x.pnl]);
      const host = $("[data-chart]");
      if (pts.length < 2) { host.innerHTML = `<div class="empty small" style="padding:30px 0">Нет данных</div>`; return; }
      const lo = Math.min(...pts.map((p) => p[1])), hi = Math.max(...pts.map((p) => p[1])), span = Math.max(1, hi - lo);
      probChart(host, [{ name: "Прибыль", color: pts[pts.length - 1][1] >= pts[0][1] ? "#087D4D" : "#CC2C42", points: pts.map(([x, v]) => [x, 0.1 + 0.8 * (v - lo) / span]) }], { height: 160 });
      host.querySelectorAll("svg text").forEach((x) => { if (/%$/.test(x.textContent)) x.remove(); });
      host.querySelector(".chart-tip")?.remove();
      host.insertAdjacentHTML("afterbegin", `<div class="row tiny muted" style="justify-content:space-between"><span>${compact(lo)}</span><span>${compact(hi)}</span></div>`);
    } catch { $("[data-chart]").innerHTML = ""; }
  }
  on(el, "click", "[data-win] [data-seg]", (e, b) => { win = b.dataset.seg; el.querySelectorAll("[data-win] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b))); chart(); });

  async function list() {
    const host = $("[data-list]");
    host.innerHTML = sk(260);
    try {
      if (tab === "trades") {
        const r = await api(`/api/trader/trades?wallet=${encodeURIComponent(wallet)}`);
        if (!ctx.active() || tab !== "trades") return;
        const rows = r?.data?.rows || [];
        host.innerHTML = rows.length ? `<div class="list">${rows.slice(0, 40).map((x) => `<a class="li" href="${BASE}/event/${encodeURIComponent(x.event_slug || "")}">${pic(x.icon, x.title, "sm")}
          <span class="main"><b>${esc(x.title)}</b><small>${x.side === "BUY" ? "купил" : "продал"} «${esc(yn(x.outcome || ""))}» по ${cents(x.price)} · ${ago(x.timestamp)}</small></span>
          <span class="side"><b class="${x.side === "BUY" ? "up" : "down"}">${usd(x.size * x.price)}</b></span></a>`).join("")}</div>` : `<span class="muted small">Сделок нет</span>`;
        return;
      }
      const r = await api(`/api/trader/positions?wallet=${encodeURIComponent(wallet)}&status=${tab}&sort=${tab === "open" ? "CURRENT_VALUE" : "TIMESTAMP"}&limit=50`);
      if (!ctx.active() || tab === "trades") return;
      const rows = r?.data?.rows || [];
      host.innerHTML = rows.length ? `<div class="list">${rows.map((p) => {
        const pnl = tab === "open" ? p.unrealized_pnl ?? (p.current_value - p.total_cost_usdc) : p.realized_pnl;
        return `<a class="li" href="${BASE}/event/${encodeURIComponent(p.event_slug || "")}">${pic(p.icon, p.title, "sm")}
          <span class="main"><b>${esc(p.title)}</b><small>«${esc(yn(p.outcome))}» · ${shares(p.current_size ?? p.total_size)} акц. · вход ${cents(p.avg_price)}${tab === "open" ? " → " + cents(p.current_price) : ""}</small></span>
          <span class="side"><b>${tab === "open" ? compact(p.current_value) : compact(p.total_cost_usdc)}</b><small class="${signClass(pnl)}">${signedUsd(pnl)}</small></span></a>`;
      }).join("")}</div>` : `<span class="muted small">${tab === "open" ? "Открытых ставок нет" : "Закрытых ставок нет"}</span>`;
    } catch (e) { if (ctx.active()) errorRow(host, e, list); }
  }
  on(el, "click", "[data-tab]", (e, b) => { tab = b.dataset.tab; el.querySelectorAll("[data-tab]").forEach((x) => x.setAttribute("aria-selected", String(x === b))); list(); });

  const watchBtn = $("[data-watch]");
  const paint = () => { watchBtn.style.color = watched ? "var(--gold)" : ""; watchBtn.setAttribute("aria-pressed", String(watched)); };
  if (state.user) api("/api/watchlist").then((w) => { watched = (w || []).some((x) => x.kind === "trader" && x.key === wallet); paint(); }).catch(() => {});
  watchBtn.onclick = async () => {
    watched = !watched; paint(); haptic(8);
    try { await api("/api/watchlist", { kind: "trader", key: wallet, on: watched, label: name, image: st.image || "" }); tell(watched ? "Трейдер в избранном" : "Убран из избранного"); }
    catch (x) { watched = !watched; paint(); tell(errorText(x)); }
  };
  $("[data-copy]").onclick = () => copySheet(wallet, name, ctx);

  chart(); list();
}

const skHead = () => `${sk(70)}${sk(170)}${sk(54)}${sk(220)}`;

/** Шторка «Копировать сделки» (CopySheet): профиль копирования, размер копии, лимиты. */
export async function copySheet(wallet, name, ctx) {
  let profiles = [];
  try { profiles = await api("/api/copy/profiles"); } catch (e) { tell(errorText(e)); return; }
  const s = sheet(`Копировать ${name}`, `<p class="small muted" style="margin:0">Новые сделки трейдера повторятся на счёте профиля копирования примерно через секунду, по живым ценам. Деньги виртуальные.</p>
    <label class="field"><span>Профиль</span><select class="input" data-prof>${profiles.map((p) => `<option value="${p.id}">${esc(p.name)} · ${usd(p.cash)}</option>`).join("")}<option value="new">+ Новый профиль</option></select></label>
    <div data-new ${profiles.length ? "hidden" : ""} class="stack tight"><input class="input" data-pname placeholder="Название профиля" value="Копии ${esc(name).slice(0, 24)}">
      <label class="field"><span>Перевести с основного счёта, $</span><input class="input" inputmode="decimal" data-fund value="200"></label></div>
    <div data-sz>${seg([["fixed", "Сумма на сделку"], ["percent", "% от сделки"]], "fixed")}</div>
    <label class="field"><span data-szl>Сумма на одну копию, $</span><input class="input big-in" inputmode="decimal" data-amt value="10"></label>
    <label class="field"><span>Не больше на одну сделку, $ (пусто — без лимита)</span><input class="input" inputmode="decimal" data-max></label>
    <label class="field"><span>Дневной лимит, $ (пусто — без лимита)</span><input class="input" inputmode="decimal" data-day></label>
    <div class="err-line small" hidden></div><button type="button" class="key wide" data-go>${icon("swap", 18)}Начать копировать</button>`);
  const b = s.body, $ = (q) => b.querySelector(q);
  let sizing = "fixed";
  if (!profiles.length) $("[data-prof]").value = "new";
  $("[data-prof]").onchange = (e) => { $("[data-new]").hidden = e.target.value !== "new"; };
  on(b, "click", "[data-sz] [data-seg]", (e, x) => { sizing = x.dataset.seg; b.querySelectorAll("[data-sz] [data-seg]").forEach((y) => y.setAttribute("aria-selected", String(y === x))); $("[data-szl]").textContent = sizing === "fixed" ? "Сумма на одну копию, $" : "Процент от суммы сделки трейдера"; $("[data-amt]").value = sizing === "fixed" ? "10" : "5"; });
  const num = (q) => { const v = parseFloat($(q).value.replace(",", ".")); return Number.isFinite(v) ? v : null; };
  $("[data-go]").onclick = async (e) => {
    const restore = busy(e.currentTarget, "Подключаем…");
    const err = $(".err-line"); err.hidden = true;
    try {
      let account = $("[data-prof]").value;
      if (account === "new") {
        const p = await api("/api/copy/profile", { name: $("[data-pname]").value });
        account = p.id;
        const f = num("[data-fund]");
        if (f) await api("/api/account/transfer", { id: account, amount: f });
      }
      await api("/api/copy/trade", { account: +account, leader: wallet, sizing, [sizing === "fixed" ? "amount" : "percent"]: num("[data-amt]"), max_per_trade: num("[data-max]"), daily_limit: num("[data-day]") });
      haptic(20); s.close(); tell(`Копируем ${name}`); emit("copy", {});
      ctx?.go?.("/copy-trading");
    } catch (x) { restore(); err.textContent = errorText(x); err.hidden = false; }
  };
}
