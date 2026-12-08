// Аналитика (1.51): индекс страха и жадности крипторынка, ближайшие развязки, расхождения с Kalshi,
// внешние портфели — входы в разделы «Календарь», «Вилки», «Мои кошельки».
import { api } from "../lib/api.js";
import { esc, compact, cents, until } from "../lib/fmt.js";
import { pic, sk, hint } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { BASE } from "../main.js";
import { pairRow } from "./event.js";

const TONE = (v) => v < 25 ? "#CC2C42" : v < 45 ? "#D9792B" : v <= 55 ? "#A17517" : v <= 75 ? "#3E9B5F" : "#087D4D";

export function fngCard(f) {
  if (!f) return "";
  const angle = -90 + f.value * 1.8;
  const pts = f.history || [];
  const lo = 0, hi = 100, w = 280, h = 44;
  const line = pts.map((p, i) => `${(i / Math.max(1, pts.length - 1) * w).toFixed(1)},${(h - (p.value - lo) / (hi - lo) * h).toFixed(1)}`).join(" ");
  const diff = (old, label) => old == null ? "" : `<div class="fig"><small>${label}</small><b>${old} <span class="tiny ${f.value - old >= 0 ? "up" : "down"}">${f.value - old >= 0 ? "+" : "−"}${Math.abs(f.value - old)}</span></b></div>`;
  return `<div class="tile stack fng">
    <div class="row" style="justify-content:space-between"><b>Страх и жадность</b>${hint(f.about + " Источник — alternative.me; это настроение крипторынка, не Polymarket.")}</div>
    <div class="fng-top"><svg viewBox="0 0 120 68" class="gauge" aria-hidden="true">
        <defs><linearGradient id="fg" x1="0" x2="1"><stop offset="0" stop-color="#CC2C42"/><stop offset=".5" stop-color="#A17517"/><stop offset="1" stop-color="#087D4D"/></linearGradient></defs>
        <path d="M10 62 A50 50 0 0 1 110 62" fill="none" stroke="url(#fg)" stroke-width="10" stroke-linecap="round"/>
        <line x1="60" y1="62" x2="60" y2="22" stroke="currentColor" stroke-width="3" stroke-linecap="round" transform="rotate(${angle} 60 62)"/>
        <circle cx="60" cy="62" r="5" fill="currentColor"/></svg>
      <div><span class="big" style="color:${TONE(f.value)}">${f.value}</span><div><b>${esc(f.mood)}</b></div><small class="muted">крипторынок · из 100</small></div></div>
    <div class="grid3">${diff(f.day, "Вчера")}${diff(f.week, "Неделю назад")}${diff(f.month, "Месяц назад")}</div>
    ${pts.length > 2 ? `<svg viewBox="0 0 ${w} ${h}" class="spark" preserveAspectRatio="none" aria-label="Индекс за 30 дней"><polyline points="${line}" fill="none" stroke="var(--brand)" stroke-width="2" vector-effect="non-scaling-stroke"/></svg>` : ""}
  </div>`;
}

export default async function analytics(ctx) {
  ctx.title("Аналитика");
  const { el } = ctx;
  el.innerHTML = `<h1 class="h1">Аналитика</h1>
    <div data-fng>${sk(230)}</div>
    <div class="grid2 hub">
      <a class="tile hub-card" href="${BASE}/calendar">${icon("clock", 22)}<b>Календарь</b><small>Что решится в ближайшие дни</small></a>
      <a class="tile hub-card" href="${BASE}/arbitrage">${icon("bolt", 22)}<b>Вилки</b><small data-arb-count>Polymarket против Kalshi</small></a>
      <a class="tile hub-card" href="${BASE}/wallets">${icon("bank", 22)}<b>Мои кошельки</b><small>Позиции на Polymarket и Limitless</small></a>
      <a class="tile hub-card" href="${BASE}/search">${icon("search", 22)}<b>Любой кошелёк</b><small>Профиль и связи по адресу 0x…</small></a>
    </div>
    <section class="shelf"><div class="section"><h2>Решится в ближайшие 24 часа</h2><a class="more" href="${BASE}/calendar?days=1">Все ${icon("next", 14)}</a></div><div class="tile" data-soon>${sk(200)}</div></section>
    <section class="shelf"><div class="section"><h2>Самые большие расхождения</h2><a class="more" href="${BASE}/arbitrage">Все ${icon("next", 14)}</a></div><div class="tile" data-gaps>${sk(160)}</div></section>`;
  const $ = (q) => el.querySelector(q);
  api("/api/fear-greed").then((r) => { if (ctx.active()) $("[data-fng]").innerHTML = fngCard(r?.data) || `<div class="tile muted small">Индекс сейчас недоступен</div>`; })
    .catch(() => { if (ctx.active()) $("[data-fng]").innerHTML = `<div class="tile muted small">Индекс сейчас недоступен</div>`; });
  api("/api/calendar?days=1").then((r) => {
    if (!ctx.active()) return;
    const rows = (r?.data?.rows || []).slice().sort((a, b) => b.volume24h - a.volume24h).slice(0, 6);
    $("[data-soon]").innerHTML = rows.length ? `<div class="list">${rows.map(calRow).join("")}</div>` : `<span class="muted small">В ближайшие сутки ничего не решается</span>`;
  }).catch(() => { if (ctx.active()) $("[data-soon]").closest("section").remove(); });
  api("/api/arbitrage?only=gap&min_match=0.6").then((r) => {
    if (!ctx.active()) return;
    const a = r || {};
    if (a.arbs) $("[data-arb-count]").textContent = `${a.arbs} вилок сейчас`;
    const rows = (a.rows || []).slice().sort((x, y) => Math.abs(y.gap) - Math.abs(x.gap)).slice(0, 4);
    $("[data-gaps]").innerHTML = rows.length ? `<div class="list">${rows.map(pairRow).join("")}</div>` : `<span class="muted small">${esc((a.notes || [])[0] || "Заметных расхождений нет")}</span>`;
  }).catch(() => { if (ctx.active()) $("[data-gaps]").closest("section").remove(); });
}

export function calRow(x) {
  const top = (x.top || []).find((t) => t.price != null);
  return `<a class="li" href="${BASE}/event/${encodeURIComponent(x.slug)}">${pic(x.image, x.title, "sm")}
    <span class="main"><b>${esc(x.title)}</b><small>${top ? `${esc(top.name)} ${cents(top.price)} · ` : ""}${compact(x.volume24h)} за сутки</small></span>
    <span class="side"><b>${esc(until(x.end))}</b><small class="muted">${new Date(x.end * 1000).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" })}</small></span></a>`;
}
