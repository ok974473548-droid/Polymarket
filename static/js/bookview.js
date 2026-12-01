// 1.36 (UI Lab 6, D2): the order book of an outcome — depth on both sides and a price ladder. A tap on a level
// hands its price to the ticket as a limit price. Sizes are in shares; the depth is the running total in dollars.
import { compact } from "./core.js";

const fmt = (v) => (v >= 1000 ? compact(v).replace("$", "") : Math.round(v).toLocaleString("ru-RU"));

function depthSvg(bk, W = 320, H = 92) {
  const bids = bk.bids || [], asks = bk.asks || [];
  if (!bids.length && !asks.length) return "";
  const cum = (rows) => { let t = 0; return rows.map(([p, s]) => [p, (t += p * s)]); };
  const B = cum(bids), A = cum(asks);
  const lo = Math.max(0, Math.min(B.at(-1)?.[0] ?? 1, (A[0]?.[0] ?? 1) - 0.15));
  const hi = Math.min(1, Math.max(A.at(-1)?.[0] ?? 0, (B[0]?.[0] ?? 0) + 0.15));
  const top = Math.max(B.at(-1)?.[1] || 0, A.at(-1)?.[1] || 0) || 1;
  const x = (p) => ((p - lo) / Math.max(0.01, hi - lo)) * W, y = (v) => H - 4 - (v / top) * (H - 12);
  const steps = (rows, dir) => {
    if (!rows.length) return "";
    let d = `M${x(rows[0][0]).toFixed(1)},${H}`;
    let prev = 0;
    for (const [p, v] of rows) d += `L${x(p).toFixed(1)},${y(prev).toFixed(1)}L${x(p).toFixed(1)},${y(v).toFixed(1)}`, prev = v;
    d += `L${(dir < 0 ? 0 : W).toFixed(1)},${y(prev).toFixed(1)}L${(dir < 0 ? 0 : W).toFixed(1)},${H}Z`;
    return d;
  };
  const mid = B[0] && A[0] ? (B[0][0] + A[0][0]) / 2 : null;
  return `<svg class="tkb-depth" viewBox="0 0 ${W} ${H}" preserveAspectRatio="none" role="img" aria-label="Глубина стакана: покупатели слева, продавцы справа">
    <path d="${steps(B, -1)}" fill="rgba(94,231,160,.18)" stroke="#5ee7a0" stroke-width="1.5" vector-effect="non-scaling-stroke"/>
    <path d="${steps(A, 1)}" fill="rgba(255,113,134,.16)" stroke="#ff7186" stroke-width="1.5" vector-effect="non-scaling-stroke"/>
    ${mid != null ? `<line x1="${x(mid).toFixed(1)}" x2="${x(mid).toFixed(1)}" y1="0" y2="${H}" stroke="#c4a5ff" stroke-dasharray="3 4" vector-effect="non-scaling-stroke"/>` : ""}</svg>
    <div class="tkb-axis"><span>${Math.round(lo * 100)}¢</span>${mid != null ? `<span>середина ${(mid * 100).toFixed(1).replace(".0", "")}¢</span>` : ""}<span>${Math.round(hi * 100)}¢</span></div>`;
}

/** The whole block for a book from /api/book; `limit` marks the ticket's limit price on the ladder. */
export function bookHtml(bk, limit = null) {
  const asks = (bk.asks || []).slice(0, 7).reverse(), bids = (bk.bids || []).slice(0, 7);
  if (!asks.length && !bids.length) return '<p class="muted small">Стакан пуст: сейчас никто не ставит заявки.</p>';
  const max = Math.max(1, ...asks.map((r) => r[1]), ...bids.map((r) => r[1]));
  const spread = asks.length && bids.length ? bk.asks[0][0] - bk.bids[0][0] : null;
  const row = ([p, s], kind) => `<button type="button" class="tkb-row ${kind} ${limit != null && Math.abs(limit - p) < 1e-6 ? "cur" : ""}" data-book-price="${p}" data-kind="${kind}"
      aria-label="${kind === "ask" ? "Продают" : "Покупают"} ${fmt(s)} акций по ${(p * 100).toFixed(1).replace(".0", "")}¢: поставить эту цену">
      <i style="width:${((s / max) * 100).toFixed(1)}%"></i><span>${(p * 100).toFixed(1).replace(".0", "")}¢</span><span>${fmt(s)}</span><span>${compact(p * s).replace("$", "$")}</span></button>`;
  return `${depthSvg(bk)}
    <div class="tkb-ladder" role="group" aria-label="Уровни цены"><div class="tkb-hd"><span>Цена</span><span>Акций</span><span>Сумма</span></div>
      ${asks.map((r) => row(r, "ask")).join("")}
      <div class="tkb-spread">${spread != null ? `спред ${(spread * 100).toFixed(1).replace(".0", "")}¢` : "—"}</div>
      ${bids.map((r) => row(r, "bid")).join("")}</div>
    <small class="muted">Нажмите на уровень — его цена встанет в лимитную заявку.</small>`;
}
