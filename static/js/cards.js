// Market card (1.26.0): a live card. One two-way contract shows a big chance with rolling digits, its change for a day,
// a Yes/No bar and two buttons with the price in cents; pointing at a button previews the payout of $10. Several
// contracts keep two compact rows. A match being played right now is marked «Идёт». The light under the pointer follows it.
import { compact, esc, pct, starBtn, thumb, yesNo } from "./core.js";

const STAKE = 10;
const MIN_X = 1.5;                         // the autopilot copies only bets that pay at least ×1.5

function contractName(e, c) {
  const raw = (c.label || c.question || "").trim();
  return raw || e.title;
}
export const centsLabel = (p) => (p == null || !isFinite(p) ? "—" : p > 0 && p < 0.01 ? "<1¢" : Math.round(p * 100) + "¢");

// What $stake on a side at price p returns when it wins (before fees), and the multiple.
export function payout(p, stake = STAKE) {
  if (!(p > 0 && p < 1)) return null;
  const win = stake / p;
  return { stake, win, x: win / stake, ok: win / stake >= MIN_X };
}
const money = (v) => "$" + v.toLocaleString("ru-RU", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
export function payoutText(p, stake = STAKE) {
  const r = payout(p, stake);
  if (!r) return "";
  const x = r.x.toLocaleString("ru-RU", { maximumFractionDigits: 2 });
  return `${money(r.stake)} → <b>${money(r.win)}</b> при выигрыше · ×${x}${r.ok ? "" : ' <span class="low">ниже ×1,5</span>'}`;
}

function changeBadge(ch) {
  if (ch == null || !isFinite(ch) || Math.abs(ch) < 0.005) return "";
  const pts = Math.round(ch * 100);
  return `<span class="delta ${pts > 0 ? "up" : "down"}">${pts > 0 ? "+" : "−"}${Math.abs(pts)} п.</span>`;
}

export function marketCard(e) {
  const open = (e.contracts || []).filter((c) => !c.closed && c.outcomes?.length === 2);
  const single = (e.count || open.length) <= 1 || open.length < 2;
  const first = open[0] || (e.contracts || [])[0];
  const link = (c, i) => `/event/${encodeURIComponent(e.slug)}?contract=${c.condition}&outcome=${i}`;
  let body = "";
  if (first && single) {
    const p = first.outcomes[0].price;
    const names = first.outcomes.slice(0, 2).map((o) => yesNo(o.name));
    body = `${p != null ? `<div class="mc-gauge"><span class="mc-pct" data-roll="${esc(pct(p))}">${esc(pct(p))}</span>
        <div>${changeBadge(first.change24h)}<small>шанс «${esc(names[0])}»${first.change24h != null && Math.abs(first.change24h) >= 0.005 ? " · за сутки" : ""}</small></div></div>
      <div class="mc-split" aria-hidden="true"><i style="width:${(p * 100).toFixed(1)}%"></i></div>` : ""}
      <div class="mc-big">${first.outcomes.slice(0, 2).map((o, i) =>
        `<a class="mc-btn ${i ? "no" : "yes"}" href="${link(first, i)}" data-pay="${o.price ?? ""}" data-side="${esc(names[i])}"><small>${esc(names[i])}</small><b>${centsLabel(o.price)}</b></a>`).join("")}</div>
      <div class="mc-pay" aria-live="polite"></div>`;
  } else if (first) {
    body = `<div class="mc-rows">${open.slice(0, 2).map((c) =>
      `<div class="mc-row"><span title="${esc(c.question)}">${esc(contractName(e, c))}</span><b data-roll="${esc(pct(c.outcomes[0].price))}">${esc(pct(c.outcomes[0].price))}</b><a class="yes" href="${link(c, 0)}" title="Да · ${centsLabel(c.outcomes[0].price)}">Да</a><a class="no" href="${link(c, 1)}" title="Нет · ${centsLabel(c.outcomes[1]?.price)}">Нет</a></div>`).join("")}</div>`;
  }
  const live = e.live ? '<span class="mc-live"><i aria-hidden="true"></i>Идёт</span>' : "";
  return `<article class="mcard">
    <div class="mc-head">${thumb(e.image, 36)}<h3><a href="/event/${encodeURIComponent(e.slug)}">${esc(e.title)}</a></h3>${live}</div>
    ${body}
    <div class="mc-foot"><span>${compact(e.volume)} объём</span>${starBtn("event", e.slug, e.title, e.image, true)}</div>
  </article>`;
}

// One set of listeners for every card on every page.
if (typeof document !== "undefined") {
  document.addEventListener("pointermove", (ev) => {
    const card = ev.target.closest?.(".mcard");
    if (!card || ev.pointerType === "touch") return;
    const r = card.getBoundingClientRect();
    card.style.setProperty("--mx", (ev.clientX - r.left).toFixed(0) + "px");
    card.style.setProperty("--my", (ev.clientY - r.top).toFixed(0) + "px");
  }, { passive: true });
  const show = (ev) => {
    const b = ev.target.closest?.(".mc-btn[data-pay]");
    if (!b) return;
    const box = b.closest(".mcard")?.querySelector(".mc-pay");
    const p = Number(b.dataset.pay);
    if (box) box.innerHTML = p ? `«${esc(b.dataset.side)}»: ${payoutText(p)}` : "";
  };
  document.addEventListener("pointerover", show);
  document.addEventListener("focusin", show);
}
