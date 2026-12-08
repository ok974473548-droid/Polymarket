// Автопилот (AutopilotScreen.kt): вкладки Обзор / Ставки / Команда / Журнал / Правила; включение с переводом денег,
// пауза на время, пополнение и вывод, действия с игроками, правила из того же описания, что у Android (autopilot-rules.json).
import { api, errorText } from "../lib/api.js";
import { esc, usd, signedUsd, signedPct, cents, shares, ago, until, nameOf, signClass, cleanNames, pctPlain } from "../lib/fmt.js";
import { pic, sk, seg, errorRow, empty, on, tell, sheet, busy, haptic, holdTo, hint } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { probChart, openTicket } from "../lib/market.js";
import { emit } from "../lib/state.js";
import { BASE } from "../main.js";

const TABS = [["overview", "Обзор"], ["bets", "Ставки"], ["team", "Команда"], ["journal", "Журнал"], ["rules", "Правила"]];
const PERIODS = [["1d", "Сутки"], ["7d", "Неделя"], ["30d", "Месяц"], ["all", "Всё время"]];
const STATES = [["active", "В составе"], ["bench", "Скамейка"], ["retired", "На отдыхе"], ["banned", "Убраны"]];
const yn = (n) => n === "Yes" ? "Да" : n === "No" ? "Нет" : n;
let rulesCache = null;

export default async function autopilot(ctx) {
  ctx.title("Автопилот");
  const { el } = ctx;
  let tab = ctx.query.get("tab") || "overview", period = "7d", ov = null, sum = null;
  el.innerHTML = `<h1 class="h1">Автопилот</h1><div data-state>${sk(170)}</div>
    <div class="tabs fit" role="tablist" data-tabs>${TABS.map(([v, l]) => `<button type="button" class="tab" role="tab" data-tab="${v}" aria-selected="${v === tab}">${l}</button>`).join("")}</div>
    <div data-body>${sk(300)}</div>`;
  const $ = (q) => el.querySelector(q);

  async function load() {
    try {
      [ov, sum] = await Promise.all([api("/api/autopilot"), api("/api/autopilot/summary").catch(() => null)]);
      if (!ctx.active()) return;
      drawState();
      if (!ov?.account) { $("[data-tabs]").hidden = true; $("[data-body]").innerHTML = intro(); return; }
      $("[data-tabs]").hidden = false;
      body();
    } catch (e) { if (ctx.active()) errorRow($("[data-state]"), e, load); }
  }

  // ── шапка: капитал, состояние, кнопки ──
  function drawState() {
    const a = ov?.account;
    if (!a) { $("[data-state]").innerHTML = ""; return; }
    const on = ov.enabled, resume = ov.resume_at;
    const p = sum?.periods?.[period];
    $("[data-state]").innerHTML = `<div class="tile hero">
      <div class="row"><span class="pill ${on ? "green" : ""}" style="${on ? "background:rgba(79,223,156,.16);color:var(--hero-green)" : ""}">${on ? "● Работает" : resume ? `Пауза до ${new Date(resume * 1000).toLocaleString("ru-RU", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" })}` : "Выключен"}</span>
        <span class="grow"></span><span class="muted small">${ov.players?.active?.length || 0} игроков</span></div>
      <div class="muted small" style="margin-top:10px">Капитал автопилота</div>
      <div class="big money" style="margin:4px 0">${usd(a.total)}</div>
      <div class="row" style="gap:6px;flex-wrap:wrap"><span class="${signClass(p?.total)} money" style="font-weight:600">${p ? signedUsd(p.total) : "—"}${p?.pct != null ? " · " + signedPct(p.pct) : ""}</span>
        <span class="muted small">${PERIODS.find((x) => x[0] === period)[1].toLowerCase()}</span></div>
      <div data-period style="margin-top:10px">${seg(PERIODS, period)}</div>
      <div class="grid3" style="margin-top:12px">
        <div class="fig"><small>Свободно</small><b class="money">${usd(a.cash)}</b></div>
        <div class="fig"><small>В ставках</small><b class="money">${usd(a.positions)}</b></div>
        <div class="fig"><small>Побед</small><b>${p?.wr != null ? pctPlain(p.wr) : "—"}</b></div></div>
      <div class="grid3" style="margin-top:12px">
        ${on ? `<button type="button" class="key small white" data-pause>${icon("pause", 16)}Пауза</button>` : `<button type="button" class="key small green" data-on>${icon("play", 16)}Включить</button>`}
        <button type="button" class="key small white" data-fund="in">${icon("plus", 16)}Пополнить</button>
        <button type="button" class="key small white" data-fund="out">${icon("minus", 16)}Вывести</button></div></div>`;
  }
  on(el, "click", "[data-period] [data-seg]", (e, b) => { period = b.dataset.seg; drawState(); if (tab === "overview") body(); });

  function intro() {
    return `<div class="tile stack"><span class="eyebrow">Автопилот</span><b style="font:700 22px/1.25 var(--display)">Сам подберёт игроков и будет копировать их сделки</b>
      <p class="text2" style="margin:0">Ищет трейдеров Polymarket, у которых выигрыш — умение, а не удача; копирует их покупки на отдельном счёте, держит пределы риска и меняет тех, кто перестал приносить прибыль. Деньги виртуальные.</p>
      <label class="field"><span>Сколько перевести с основного счёта, $</span><input class="input big-in" inputmode="decimal" data-budget value="500"></label>
      <div class="chips">${[200, 500, 1000, 2500].map((v) => `<button type="button" class="chip" data-b="${v}">$${v}</button>`).join("")}</div>
      <div class="err-line small" hidden></div>
      <button type="button" class="key wide green" data-start>${icon("play", 18)}Включить автопилот</button></div>`;
  }
  on(el, "click", "[data-b]", (e, b) => { el.querySelector("[data-budget]").value = b.dataset.b; });
  on(el, "click", "[data-start]", async (e, b) => {
    const v = parseFloat(el.querySelector("[data-budget]").value.replace(",", "."));
    const restore = busy(b, "Включаем…");
    try { await api("/api/autopilot/enable", { on: true, budget: v > 0 ? v : null }); haptic(20); tell("Автопилот включён — подбирает игроков"); emit("autopilot", {}); load(); }
    catch (x) { restore(); const er = el.querySelector(".err-line"); er.textContent = errorText(x); er.hidden = false; }
  });
  on(el, "click", "[data-on]", async (e, b) => {
    const restore = busy(b);
    try { await api("/api/autopilot/enable", { on: true }); tell("Автопилот включён"); emit("autopilot", {}); load(); } catch (x) { restore(); tell(errorText(x)); }
  });
  on(el, "click", "[data-pause]", () => {
    const s = sheet("Пауза автопилота", `<p class="muted small" style="margin:0">Новые копии не покупаются; открытые ставки продаются вслед за игроками и погашаются как обычно.</p>
      ${[[1, "На час"], [6, "На 6 часов"], [24, "На сутки"], [168, "На неделю"]].map(([h, l]) => `<button type="button" class="menu-item" data-h="${h}">${icon("clock", 18)}<span class="grow">${l}</span></button>`).join("")}
      <button type="button" class="key wide white danger-text" data-off>Выключить совсем</button>`);
    on(s.body, "click", "[data-h]", async (e, b) => { try { await api("/api/autopilot/enable", { on: false, hours: +b.dataset.h }); s.close(); tell("Пауза включена"); load(); } catch (x) { tell(errorText(x)); } });
    holdTo(s.body.querySelector("[data-off]"), async () => { try { await api("/api/autopilot/enable", { on: false }); s.close(); tell("Автопилот выключен"); load(); } catch (x) { tell(errorText(x)); } }, { say: "Удерживайте, чтобы выключить" });
  });
  on(el, "click", "[data-fund]", (e, b) => {
    const into = b.dataset.fund === "in";
    const s = sheet(into ? "Пополнить автопилот" : "Вывести из автопилота", `<p class="muted small" style="margin:0">${into ? "Перевод с основного счёта." : `Свободно: <b class="money">${usd(ov.account.cash)}</b> — вернётся на основной счёт.`}</p>
      <label class="field"><span>Сумма, $</span><input class="input big-in" inputmode="decimal" data-amt></label>
      <div class="err-line small" hidden></div><button type="button" class="key wide" data-ok>${into ? "Перевести" : "Вывести"}</button>`);
    s.body.querySelector("[data-ok]").onclick = async (ev) => {
      const v = parseFloat(s.body.querySelector("[data-amt]").value.replace(",", "."));
      const restore = busy(ev.currentTarget);
      try {
        await api(into ? "/api/account/transfer" : "/api/account/withdraw", { id: ov.account.id, amount: v });
        s.close(); tell("Готово"); emit("account", {}); load();
      } catch (x) { restore(); const er = s.body.querySelector(".err-line"); er.textContent = errorText(x); er.hidden = false; }
    };
  });

  on(el, "click", "[data-tab]", (e, b) => {
    tab = b.dataset.tab; ctx.setQuery({ tab: tab === "overview" ? null : tab });
    el.querySelectorAll("[data-tab]").forEach((x) => x.setAttribute("aria-selected", String(x === b)));
    body();
  });

  function body() {
    const host = $("[data-body]");
    if (tab === "overview") return overview(host);
    host.innerHTML = sk(300);
    if (tab === "bets") return betsTab(host);
    if (tab === "team") return team(host);
    if (tab === "journal") return journal(host);
    return rules(host);
  }

  // ── обзор: кривая результата, требует внимания, открытые ставки, по дням ──
  function overview(host) {
    if (!sum) { host.innerHTML = empty("Пока нечего показать", "Итоги появятся после первых копий."); return; }
    const att = sum.attention || [];
    const risk = ov.risk || {};
    host.innerHTML = `${risk.buy_paused ? `<div class="tile warn"><b>Покупки остановлены защитой</b><div class="small text2" style="margin-top:4px">${esc(cleanNames(risk.reason || ""))}</div></div>` : ""}
      ${att.length ? `<div class="well attn"><b>Требует внимания</b>${att.map((r) => `<div class="row"><span class="clamp2">${esc(nameOf(r.player, r.wallet))} вышел из «${esc(r.title)}»</span><a class="key white small" href="${BASE}/event/${encodeURIComponent(r.event_slug)}">Смотреть</a></div>`).join("")}</div>` : ""}
      <div class="tile"><div class="row"><b class="grow">Результат без переводов</b>${hint("Изменение капитала автопилота за вычетом пополнений и выводов.")}</div><div class="chart-box" data-curve style="min-height:170px;margin-top:6px"></div></div>
      <section class="shelf"><div class="section"><h2>Открытые ставки</h2><span class="muted small">${(sum.open || []).length}</span></div>
        ${(sum.open || []).length ? `<div class="tile"><div class="list">${sum.open.slice(0, 8).map(betRow).join("")}</div>${sum.open.length > 8 ? `<button type="button" class="link small" data-tabgo="bets" style="margin-top:6px">Все ставки →</button>` : ""}</div>` : `<div class="tile muted small">Открытых ставок нет — автопилот ждёт новых покупок игроков.</div>`}</section>
      <section class="shelf"><div class="section"><h2>По дням</h2></div><div class="tile">${days(sum.daily || [])}</div></section>
      <div class="grid2"><div class="tile tight"><span class="muted small">Закрыто копий</span><div class="mid" style="font-size:19px">${ov.stats?.closed ?? 0}</div><span class="tiny muted">побед ${ov.stats?.wins ?? 0}</span></div>
        <div class="tile tight"><span class="muted small">Ждут исполнения</span><div class="mid" style="font-size:19px">${ov.stats?.waiting ?? 0}</div><span class="tiny muted">лимитных заявок</span></div></div>`;
    const pts = sum.curve || [];
    const box = host.querySelector("[data-curve]");
    if (pts.length > 1) {
      const lo = Math.min(0, ...pts.map((p) => p[1])), hi = Math.max(0, ...pts.map((p) => p[1])), span = Math.max(1, hi - lo);
      probChart(box, [{ name: "Результат", color: pts[pts.length - 1][1] >= 0 ? "#087D4D" : "#CC2C42", points: pts.map(([t, v]) => [t, 0.1 + 0.8 * (v - lo) / span]) }], { height: 170 });
      box.querySelectorAll("svg text").forEach((t) => { if (/%$/.test(t.textContent)) t.remove(); });
      box.querySelector(".chart-tip")?.remove();
      box.insertAdjacentHTML("afterbegin", `<div class="row tiny muted" style="justify-content:space-between"><span class="money">${signedUsd(lo)}</span><span class="money">${signedUsd(hi)}</span></div>`);
    } else box.innerHTML = `<div class="empty small" style="padding:30px 0">Кривая появится через несколько часов работы</div>`;
  }
  const betRow = (b) => `<div class="li"><a href="${BASE}/event/${encodeURIComponent(b.event_slug || "")}">${pic(b.image, b.title, "")}</a>
    <a class="main" href="${BASE}/event/${encodeURIComponent(b.event_slug || "")}"><b>${esc(b.title)}</b><small>«${esc(yn(b.outcome))}» · ${esc(nameOf(b.player, b.wallet))}${b.end ? " · " + until(b.end) : ""}${b.leader_out ? " · игрок вышел" : ""}</small></a>
    <span class="side"><b class="money">${b.status === "open" ? usd(b.value) : signedUsd(b.pnl)}</b><small class="${signClass(b.status === "open" ? b.result : b.pnl)} money">${b.status === "open" ? signedUsd(b.result) : b.resolved ? "по итогу" : "продано"}</small></span>
    ${b.status === "open" ? `<button type="button" class="key white small" data-sellbet="${esc(b.event_slug)}" data-cond="${esc(b.condition_id)}" data-tok="${esc(b.token_id)}" data-sh="${b.shares}" aria-label="Продать">${icon("down", 14)}</button>` : ""}</div>`;
  function days(rows) {
    if (!rows.length) return `<span class="muted small">Пока нет полных дней</span>`;
    const max = Math.max(1, ...rows.map((r) => Math.abs(r[1])));
    return `<div class="list">${rows.slice(-10).reverse().map(([t, v]) => `<div class="li" style="padding:7px 0"><span class="small text2" style="width:62px">${new Date(t * 1000).toLocaleDateString("ru-RU", { day: "numeric", month: "short" })}</span>
      <span class="grow"><span style="display:block;height:8px;border-radius:9px;width:${Math.max(2, Math.abs(v) / max * 100)}%;background:${v >= 0 ? "var(--green)" : "var(--red)"};opacity:.75"></span></span>
      <b class="${signClass(v)} money small" style="min-width:70px;text-align:right">${signedUsd(v)}</b></div>`).join("")}</div>`;
  }
  on(el, "click", "[data-tabgo]", (e, b) => el.querySelector(`[data-tab="${b.dataset.tabgo}"]`)?.click());
  on(el, "click", "[data-sellbet]", async (e, b) => {
    const restore = busy(b, "");
    try {
      const ev = (await api(`/api/event?slug=${encodeURIComponent(b.dataset.sellbet)}`))?.data;
      const c = ev?.contracts?.find((x) => x.condition === b.dataset.cond);
      if (!c) { tell("Рынок не найден"); return; }
      openTicket({ event: ev, contract: c, outcome: Math.max(0, c.outcomes.findIndex((o) => o.token === b.dataset.tok)), side: "sell", account: ov.account.id, shares: +b.dataset.sh, onDone: load });
    } catch (x) { tell(errorText(x)); } finally { restore(); }
  });

  // ── ставки ──
  let betsStatus = "open";
  async function betsTab(host) {
    try {
      const rows = await api(`/api/autopilot/bets?status=${betsStatus}`);
      if (!ctx.active() || tab !== "bets") return;
      host.innerHTML = `<div data-bs>${seg([["open", "Открытые"], ["closed", "Закрытые"]], betsStatus)}</div>
        ${rows?.length ? `<div class="tile" style="margin-top:12px"><div class="list">${rows.map(betRow).join("")}</div></div>` : `<div style="margin-top:12px">${empty(betsStatus === "open" ? "Открытых ставок нет" : "Закрытых ставок пока нет", "")}</div>`}`;
    } catch (e) { if (ctx.active()) errorRow(host, e, () => betsTab(host)); }
  }
  on(el, "click", "[data-bs] [data-seg]", (e, b) => { betsStatus = b.dataset.seg; betsTab($("[data-body]")); });

  // ── команда: состав, скамейка, отдых, убранные; действия ──
  function team(host) {
    const p = ov.players || {};
    host.innerHTML = STATES.map(([k, l]) => {
      const rows = p[k] || [];
      if (!rows.length && k !== "active") return "";
      return `<section class="shelf"><div class="section"><h2>${l}</h2><span class="muted small">${rows.length}</span></div>
        <div class="tile">${rows.length ? `<div class="list">${rows.map((c) => `<button type="button" class="li" data-player="${esc(c.wallet)}" data-st="${k}">${pic(c.image, nameOf(c.name, c.wallet), "round")}
          <span class="main"><b>${esc(nameOf(c.name, c.wallet))}${c.pinned ? " 📌" : ""}</b><small>${esc(c.kind_label || "")}${c.risk?.buy_paused ? " · покупки на паузе" : ""}${c.frozen ? " · только продажи" : ""}${k === "retired" && c.until ? " · вернётся " + until(c.until) : ""}${k === "bench" && c.probation ? " · испытание" : ""}</small></span>
          <span class="side">${c.score != null ? `<b>${Math.round(c.score)}</b><small class="muted">оценка</small>` : ""}</span>${icon("next", 14)}</button>`).join("")}</div>`
          : `<span class="muted small">Автопилот ещё подбирает игроков — это занимает несколько минут.</span>`}</div></section>`;
    }).join("") + `<button type="button" class="key white wide" data-review>${icon("refresh", 16)}Пересмотреть состав сейчас</button>`;
  }
  on(el, "click", "[data-review]", async (e, b) => { const r = busy(b); try { await api("/api/autopilot/review", {}); tell("Состав пересмотрен"); load(); } catch (x) { r(); tell(errorText(x)); } });
  on(el, "click", "[data-player]", (e, b) => {
    const w = b.dataset.player, st = b.dataset.st;
    const c = (ov.players[st] || []).find((x) => x.wallet === w);
    const acts = st === "active" ? [[c?.pinned ? "unpin" : "pin", c?.pinned ? "Открепить" : "Закрепить", "shield"], ["bench", "На скамейку", "pause"], ["replace", "Заменить", "swap"], ["ban", "Убрать совсем", "trash"]]
      : st === "bench" ? [["promote", "В состав", "up"], ["ban", "Убрать совсем", "trash"]]
      : [["restore", "Вернуть", "refresh"]];
    const pr = c?.profile || {};
    const s = sheet(nameOf(c?.name, w), `<div class="row">${pic(c?.image, nameOf(c?.name, w), "lg round")}<div class="grow"><b>${esc(nameOf(c?.name, w))}</b><div class="small muted">${esc(c?.kind_label || "")}</div></div></div>
      <div class="kv">${[["Оценка", c?.score != null ? Math.round(c.score) : "—"], ["Ставок в истории", pr.n ?? pr.bets ?? "—"], ["Доля побед", pr.wr != null ? pctPlain(pr.wr) : "—"],
        ["Умение против цены", c?.skill?.edge != null ? signedPct(c.skill.edge) : "—"], ["В составе с", c?.active_since ? ago(c.active_since) : "—"]].map(([k, v]) => `<div><span>${k}</span><span>${v}</span></div>`).join("")}</div>
      ${c?.reason ? `<p class="small text2" style="margin:0">${esc(cleanNames(c.reason))}</p>` : ""}
      ${acts.map(([a, l, ic]) => `<button type="button" class="menu-item" data-act="${a}">${icon(ic, 18)}<span class="grow">${l}</span></button>`).join("")}
      <a class="key white wide" href="${BASE}/traders/${esc(w)}">Профиль трейдера</a>`);
    on(s.body, "click", "[data-act]", async (ev, x) => {
      const r = busy(x);
      try { await api("/api/autopilot/action", { wallet: w, action: x.dataset.act }); s.close(); tell("Готово"); load(); } catch (er) { r(); tell(errorText(er)); }
    });
  });

  // ── журнал ──
  async function journal(host) {
    try {
      const rows = await api("/api/autopilot/log");
      if (!ctx.active() || tab !== "journal") return;
      if (!rows?.length) { host.innerHTML = empty("Журнал пуст", "Здесь появятся замены, паузы и решения автопилота."); return; }
      let day = "";
      host.innerHTML = `<div class="tile"><div class="list">${rows.map((r) => {
        const d = new Date(r.at * 1000).toLocaleDateString("ru-RU", { day: "numeric", month: "long" }), h = d !== day ? `<div class="day-h">${d}</div>` : "";
        day = d;
        return h + `<div class="li">${r.wallet ? pic(r.image, nameOf(r.name, r.wallet), "sm round") : `<span class="mic">${icon("pilot", 16)}</span>`}
          <span class="main"><span class="small" style="white-space:normal">${esc(cleanNames(r.text))}</span><small>${new Date(r.at * 1000).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" })}</small></span></div>`;
      }).join("")}</div></div>`;
    } catch (e) { if (ctx.active()) errorRow(host, e, () => journal(host)); }
  }

  // ── правила: группы полей, изменённые сохраняются одним запросом ──
  async function rules(host) {
    try {
      rulesCache = rulesCache || await (await fetch("/static/app/data/autopilot-rules.json")).json();
      if (!ctx.active() || tab !== "rules") return;
      const s = { ...(ov.settings || {}) }, draft = {};
      const val = (k) => (k in draft ? draft[k] : s[k]);
      const applies = (f) => {
        const d = f.dependency;
        if ((f.key === "loss_streak" || f.key === "recent_min_wr") && val("retention_mode") !== "legacy") return false;
        if (d === "skill" || d === "winrate") return val("selection") === d;
        if (d === "limit" || d === "market") return val("copy_mode") === d;
        if (d === "early") return !!val("allow_early");
        if (d === "rotation") return !!val("rotation");
        if (d === "category") return val("cat_mode") !== "off";
        return true;
      };
      const field = (f) => {
        const v = val(f.key);
        if (f.unit === "bool") return `<div class="li"><span class="main"><b style="white-space:normal">${esc(f.label)}</b><small style="white-space:normal">${esc(f.hint)}</small></span>
          <button type="button" class="switch" role="switch" aria-checked="${!!v}" data-k="${f.key}" aria-label="${esc(f.label)}"></button></div>`;
        if (f.unit === "select") return `<div class="field" style="padding:10px 0"><span>${esc(f.label)}</span><select class="input" data-k="${f.key}">${(f.choices || []).map(([k, l]) => `<option value="${esc(k)}" ${k === v ? "selected" : ""}>${esc(l)}</option>`).join("")}</select>
          <small class="muted tiny">${esc((f.choices || []).find((c) => c[0] === v)?.[2] || f.hint)}</small></div>`;
        return `<label class="field" style="padding:10px 0"><span>${esc(f.label)}${f.unit && f.unit !== "x" ? `, ${f.unit}` : f.unit === "x" ? ", ×" : ""}</span>
          <input class="input" inputmode="decimal" data-k="${f.key}" value="${esc(String(v ?? "").replace(".", ","))}">
          <small class="muted tiny">${esc(f.hint)}${f.range ? ` Допустимо ${f.range[0]}–${f.range[1]}.` : ""}</small></label>`;
      };
      const draw = () => {
        host.innerHTML = rulesCache.map((g) => `<details class="tile" ${g === rulesCache[0] ? "open" : ""}><summary class="row" style="cursor:pointer;list-style:none"><span class="mic">${icon(g.icon === "shield" ? "shield" : "sliders", 18)}</span><span class="grow"><b>${esc(g.label)}</b><div class="tiny muted">${esc(g.note || "")}</div></span>${icon("down", 14)}</summary>
          <p class="small muted" style="margin:10px 0 0">${esc(g.description || "")}</p><div class="list">${g.fields.filter(applies).map(field).join("")}</div></details>`).join("")
          + `<div class="err-line small" hidden></div><button type="button" class="key wide" data-save ${Object.keys(draft).length ? "" : "disabled"}>Сохранить${Object.keys(draft).length ? ` (${Object.keys(draft).length})` : ""}</button>`;
      };
      const set = (k, v) => { if (v === s[k]) delete draft[k]; else draft[k] = v; };
      host.oninput = (e) => {
        const k = e.target.dataset.k;
        if (!k || e.target.tagName !== "INPUT") return;
        const n = parseFloat(e.target.value.replace(",", ".").replace(/\s/g, ""));
        set(k, Number.isFinite(n) ? n : e.target.value);
        const btn = host.querySelector("[data-save]"); btn.disabled = !Object.keys(draft).length; btn.textContent = `Сохранить${Object.keys(draft).length ? ` (${Object.keys(draft).length})` : ""}`;
      };
      host.onchange = (e) => { const k = e.target.dataset.k; if (k && e.target.tagName === "SELECT") { set(k, e.target.value); draw(); } };
      host.onclick = async (e) => {
        const sw = e.target.closest(".switch[data-k]");
        if (sw) { set(sw.dataset.k, !val(sw.dataset.k)); draw(); return; }
        const save = e.target.closest("[data-save]");
        if (!save || save.disabled) return;
        const r = busy(save, "Сохраняем…");
        try { await api("/api/autopilot/settings", draft); tell("Правила сохранены"); Object.assign(s, draft); ov.settings = { ...s }; for (const k of Object.keys(draft)) delete draft[k]; draw(); }
        catch (x) { r(); const er = host.querySelector(".err-line"); er.textContent = errorText(x); er.hidden = false; }
      };
      draw();
    } catch (e) { if (ctx.active()) errorRow(host, e, () => rules(host)); }
  }

  await load();
  let t = 0;
  ctx.live(["autopilot", "copy", "fill", "account"], () => { clearTimeout(t); t = setTimeout(async () => {
    try { [ov, sum] = await Promise.all([api("/api/autopilot"), api("/api/autopilot/summary").catch(() => null)]); if (!ctx.active()) return; drawState(); if (tab === "overview" || tab === "team") body(); } catch { /* следующий раз */ }
  }, 1200); });
  void cents; void shares;
}
