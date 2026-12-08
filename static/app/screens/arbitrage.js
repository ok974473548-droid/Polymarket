// Вилки (1.51): тот же вопрос на Polymarket и Kalshi (и у букмекеров с ключом The Odds API) — расхождения цен и
// пары, где «Да» на одной площадке и «Нет» на другой вместе стоят меньше $1 с комиссиями.
import { api } from "../lib/api.js";
import { esc, ago, cents } from "../lib/fmt.js";
import { sk, seg, errorRow, empty, on, hint } from "../lib/ui.js";
import { BASE } from "../main.js";
import { pairRow } from "./event.js";

const MODES = [["arb", "Вилки"], ["gap", "Расхождения"], ["", "Все пары"]];

export default async function arbitrage(ctx) {
  ctx.title("Вилки");
  const { el } = ctx;
  let only = MODES.some(([k]) => k === ctx.query.get("only")) ? ctx.query.get("only") : "arb";
  el.innerHTML = `<h1 class="h1">Вилки и расхождения</h1>
    <div class="tile stack small">
      <span>Ищем тот же вопрос на <b>Kalshi</b> и сравниваем цены. <b>Вилка</b> — когда «Да» на одной площадке и «Нет» на другой вместе дешевле $1 с комиссиями обеих: один из исходов заплатит $1.</span>
      <span class="muted">Пары подбираются по словам вопроса — правила площадок могут отличаться (даты, источник). Проверьте обе страницы, прежде чем верить вилке. Сделки здесь не совершаются.</span>
    </div>
    <div data-mode>${seg(MODES, only)}</div><div data-meta class="tiny muted"></div><div data-list>${sk(320)}</div>`;
  const host = el.querySelector("[data-list]"), meta = el.querySelector("[data-meta]");
  async function load() {
    host.innerHTML = sk(320);
    try {
      const a = (await api(`/api/arbitrage?only=${only}`)) || {};
      if (!ctx.active()) return;
      const counts = a.counts || {};
      meta.innerHTML = (a.at ? `Обновлено ${esc(ago(a.at))} · сравнили ${counts.polymarket || 0} рынков Polymarket с ${counts.kalshi || 0} Kalshi${counts.bookmaker ? ` и ${counts.bookmaker} у букмекеров` : ""} · пар ${a.total ?? 0}, вилок ${a.arbs ?? 0}` : "Сравнение ещё не готово")
        + (a.bookmakers ? "" : ` · букмекеры — с ключом KONTUR_ODDS_API_KEY ${hint("Котировки букмекеров берутся из The Odds API: нужен ключ в переменной KONTUR_ODDS_API_KEY на сервере. Без него сравниваем только с Kalshi.")}`)
        + ((a.notes || []).length ? ` · ${esc(a.notes.join(" · "))}` : "");
      const rows = a.rows || [];
      if (!rows.length) {
        host.innerHTML = empty(only === "arb" ? "Вилок сейчас нет" : "Пар пока нет", only === "arb" ? "Это нормально: площадки быстро выравнивают цены. Посмотрите расхождения." : (a.notes || [])[0] || "", { ic: "bolt" });
        return;
      }
      host.innerHTML = `<div class="tile"><div class="list">${rows.map((x) => `<div class="pair-block">
        <a class="tiny muted clamp1" href="${BASE}/event/${encodeURIComponent(x.pm.slug || "")}">Polymarket: ${esc(x.pm.title)}${x.pm.label && !x.pm.title.includes(x.pm.label) ? ` · ${esc(x.pm.label)}` : ""}</a>
        ${pairRow(x)}
        ${x.arb ? `<div class="tiny arb-how">Купить «${x.arb.side === "yes_pm" ? "Да" : "Нет"}» на Polymarket и «${x.arb.side === "yes_pm" ? "Нет" : "Да"}» на ${x.other.venue === "kalshi" ? "Kalshi" : "у букмекера"}: $${x.arb.cost.toFixed(3)} за пару, выплата $1 → +${cents(x.arb.profit)} с пары${x.arb.days ? ` · деньги заняты ${x.arb.days < 2 ? "до суток" : `≈${Math.round(x.arb.days)} дн.`}` : ""}${x.arb.annual != null ? ` · ≈${(x.arb.annual * 100).toFixed(1).replace(".", ",")}% годовых` : ""}</div>` : ""}
      </div>`).join("")}</div></div>`;
    } catch (e) { if (ctx.active()) errorRow(host, e, load); }
  }
  on(el, "click", "[data-mode] [data-seg]", (e, b) => {
    only = b.dataset.seg; ctx.setQuery({ only: only || "all" });
    el.querySelectorAll("[data-mode] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b)));
    load();
  });
  ctx.every(60, load);
  await load();
}
