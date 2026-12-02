// Market card (1.26.0): a live card. One two-way contract shows a big chance with rolling digits, its change for a day,
// a Yes/No bar and two buttons with the price in cents; pointing at a button previews the payout of $10. Several
// contracts keep two compact rows. A match being played right now is marked «Идёт». The light under the pointer follows it.
import { api, compact, esc, icon, loadSession, pct, starBtn, state, thumb, toast, yesNo } from "./core.js";
import { morphFrom, slideConfirm, untilText } from "./ui-nav.js";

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

// 1.30: a ring that empties towards the end date, for markets that end within a week
export function countdown(end) {
  const t = end ? Date.parse(end) / 1000 : NaN;
  const left = t - Date.now() / 1000;
  if (!(left > 0 && left < 7 * 86400)) return "";
  const share = left / (7 * 86400), L = 2 * Math.PI * 7;
  const txt = left < 3600 ? Math.max(1, Math.round(left / 60)) + " мин" : left < 86400 ? Math.round(left / 3600) + " ч" : Math.round(left / 86400) + " дн";
  const live = left < 2 * 86400 ? `<span class="mc-tick" data-until="${Math.round(t)}">${untilText(t)}</span>` : txt;
  return `<span class="mc-cd" data-tip="До окончания: ${txt}"><svg width="18" height="18" viewBox="0 0 18 18" aria-hidden="true"><circle cx="9" cy="9" r="7" fill="none" stroke="rgba(255,255,255,.12)" stroke-width="2.5"/><circle cx="9" cy="9" r="7" fill="none" stroke="${left < 86400 ? "#f5c96a" : "#9f7aea"}" stroke-width="2.5" stroke-linecap="round" stroke-dasharray="${L.toFixed(1)}" stroke-dashoffset="${(L * (1 - share)).toFixed(1)}" transform="rotate(-90 9 9)"/></svg>${live}</span>`;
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
        `<a class="mc-btn ${i ? "no" : "yes"}" style="flex:${Math.max(18, Math.round((o.price ?? 0.5) * 100))}" href="${link(first, i)}" data-pay="${o.price ?? ""}" data-side="${esc(names[i])}"
          data-cond="${esc(first.condition)}" data-token="${esc(o.token || "")}" data-o="${i}"><small>${esc(names[i])}</small><b data-roll="${centsLabel(o.price)}">${centsLabel(o.price)}</b></a>`).join("")}</div>
      <div class="mc-pay" aria-live="polite"></div>`;
  } else if (first) {
    // 1.30: all outcomes as one bar (top four and the rest)
    const top = open.slice().sort((a, b) => (b.outcomes[0].price || 0) - (a.outcomes[0].price || 0));
    const COLORS = ["#9f7aea", "#ec4899", "#67e8f9", "#f5c96a"];
    const shares = top.slice(0, 4).map((c, i) => [contractName(e, c), c.outcomes[0].price || 0, COLORS[i]]);
    const rest = Math.max(0, 1 - shares.reduce((a, x) => a + x[1], 0));
    const stack = e.neg_risk && shares.length > 1 ? `<div class="mc-stack" aria-hidden="true">${shares.map(([n, p, c]) => `<i style="flex:${(p * 100).toFixed(1)};background:${c}" data-tip="${esc(n)} · ${pct(p)}"></i>`).join("")}${rest > 0.01 ? `<i style="flex:${(rest * 100).toFixed(1)};background:#3a3448" data-tip="Остальные · ${pct(rest)}"></i>` : ""}</div>` : "";
    body = stack + `<div class="mc-rows">${open.slice(0, 2).map((c) =>
      `<div class="mc-row"><span title="${esc(c.question)}">${esc(contractName(e, c))}</span><b data-roll="${esc(pct(c.outcomes[0].price))}">${esc(pct(c.outcomes[0].price))}</b><a class="yes" href="${link(c, 0)}" title="Да · ${centsLabel(c.outcomes[0].price)}">Да</a><a class="no" href="${link(c, 1)}" title="Нет · ${centsLabel(c.outcomes[1]?.price)}">Нет</a></div>`).join("")}</div>`;
  }
  const live = e.live ? '<span class="mc-live"><i aria-hidden="true"></i>Идёт</span>' : countdown(e.end);
  const thin = thinMarket(e);
  // 1.44 (П3): a one-question market turns over to its order book — best prices and the spread without opening the page
  const token = first && single ? first.outcomes[0]?.token : "";
  const head = `<div class="mc-head">${thumb(e.image, 36)}<h3><a href="/event/${encodeURIComponent(e.slug)}">${esc(e.title)}</a></h3>${live}</div>`;
  const foot = `<div class="mc-foot"><span>${compact(e.volume)} объём</span>${thin ? `<span class="thin-badge" data-tip="${esc(thin)}">мало сделок</span>` : ""}${token ? `<button type="button" class="flip-btn" data-flip aria-label="Стакан: лучшие цены">${icon("chart", 13)}</button>` : ""}${starBtn("event", e.slug, e.title, e.image, true)}</div>`;
  if (!token) return `<article class="mcard">${head}${body}${foot}</article>`;
  return `<article class="mcard flip-card"><div class="flip-in"><div class="flip-face">${head}${body}${foot}</div>
    <div class="flip-back" inert aria-hidden="true" data-book="${esc(token)}">${head}<div class="mc-book"><div class="sk-line"></div><div class="sk-line"></div></div>
      <div class="mc-foot"><span>Стакан «${esc(yesNo(first.outcomes[0].name))}»</span><button type="button" class="flip-btn" data-flip aria-label="Назад к карточке">${icon("swap", 13)}</button></div></div></div></article>`;
}

/** 1.36 (UI Lab 6, T4): a market where few people trade — its price can be far from the real chance. The reason, or "". */
export function thinMarket(e) {
  if (!e || e.closed) return "";
  const v = e.volume24h, l = e.liquidity;
  if (v != null && v < 500) return `За сутки сделок на ${compact(v)}: цена могла давно не обновляться и бывает далека от настоящих шансов`;
  if (l != null && l < 1000) return `В стакане всего ~${compact(l)}: даже небольшая ставка сдвинет цену`;
  return "";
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

// ------------------------------------------------------------------ C3: a mini ticket right in the card (1.35)
// A tap on «Да» or «Нет» of a signed-in user opens a small ticket under the buttons: $10 / $50 / $100 and one Buy
// button with the payout (on a touch screen — a slide). It is the interface's own node: a background refresh of the
// card keeps it. The link still opens the event with a modifier key, for a guest, or with «Подробнее».
const AMOUNTS = [10, 50, 100];
function tkHtml(b, amount) {
  const p = Number(b.dataset.pay), side = b.dataset.side;
  const win = p > 0 && p < 1 ? amount / p : null;
  return `<div class="mc-tk-chips" role="group" aria-label="Сумма">${AMOUNTS.map((v) => `<button type="button" class="chip" data-amt="${v}" aria-pressed="${v === amount}">$${v}</button>`).join("")}</div>
    <button type="button" class="btn btn-block mc-tk-go ${b.classList.contains("no") ? "no" : "yes"}">Купить «${esc(side)}» · $${amount} → $${win ? win.toLocaleString("ru-RU", { minimumFractionDigits: 2, maximumFractionDigits: 2 }) : "—"}</button>
    <a class="mc-tk-more" href="${b.getAttribute("href")}">Подробнее о рынке ${icon("right", 12)}</a>`;
}
if (typeof document !== "undefined") {
  document.addEventListener("click", async (ev) => {
    const chip = ev.target.closest?.(".mc-tk [data-amt]");
    if (chip) {
      const tk = chip.closest(".mc-tk"), b = tk.closest(".mcard").querySelector(`.mc-btn[data-o="${tk.dataset.o}"]`);
      tk.dataset.amount = chip.dataset.amt;
      tk.innerHTML = tkHtml(b, Number(chip.dataset.amt));
      slideConfirm(tk.querySelector(".mc-tk-go"));
      return;
    }
    const go = ev.target.closest?.(".mc-tk-go");
    if (go) {
      const tk = go.closest(".mc-tk"), card = tk.closest(".mcard"), b = card.querySelector(`.mc-btn[data-o="${tk.dataset.o}"]`);
      if (go.disabled) return;
      go.disabled = true;
      go.classList.add("is-loading");
      try {
        const o = await api("/api/order", { condition: b.dataset.cond, token: b.dataset.token, side: "buy", type: "market", amount: Number(tk.dataset.amount) });
        toast(o.status === "filled" ? `Куплено: ${Number(o.filled || 0).toLocaleString("ru-RU", { maximumFractionDigits: 2 })} акц. «${b.dataset.side}» по ${centsLabel(o.avg)}` : "Заявка: " + o.status, "good");
        go.classList.remove("is-loading");
        go.classList.add("is-done");
        go.innerHTML = `${icon("check", 15)} Готово`;
        loadSession();
        setTimeout(() => { tk.remove(); card.querySelectorAll(".mc-btn").forEach((x) => x.classList.remove("picked")); card.classList.remove("has-tk"); }, 1100);
      } catch (err) {
        toast(err.message, "bad");
        go.disabled = false;
        go.classList.remove("is-loading");
      }
      return;
    }
    const b = ev.target.closest?.(".mcard .mc-btn[data-token]");
    if (!b || !state.user || !b.dataset.token || ev.metaKey || ev.ctrlKey || ev.shiftKey || ev.altKey || ev.button) return;
    ev.preventDefault();
    ev.stopPropagation();
    const card = b.closest(".mcard");
    let tk = card.querySelector(".mc-tk");
    if (tk && tk.dataset.o === b.dataset.o) {
      tk.remove();
      b.classList.remove("picked");
      card.classList.remove("has-tk");
      return;
    }
    if (!tk) {
      tk = document.createElement("div");
      tk.className = "mc-tk";
      tk.setAttribute("data-ui-own", "");
      card.querySelector(".mc-big").after(tk);
    }
    card.querySelectorAll(".mc-btn").forEach((x) => x.classList.toggle("picked", x === b));
    card.classList.add("has-tk");
    tk.dataset.o = b.dataset.o;
    tk.dataset.amount = tk.dataset.amount || "10";
    tk.innerHTML = tkHtml(b, Number(tk.dataset.amount));
    slideConfirm(tk.querySelector(".mc-tk-go"));
  }, true); // capture: the router follows links on the way up, the card decides first
}

// 1.37 (UI Lab 7, R2): a tap on a card's title or picture remembers the picture, so it can flow into the event page
document.addEventListener("click", (ev) => {
  const a = ev.target.closest?.(".mcard .mc-head a[href^='/event/'], .mcard .mc-head .thumb");
  if (!a || ev.defaultPrevented || ev.button || ev.metaKey || ev.ctrlKey || ev.shiftKey) return;
  morphFrom(a.closest(".mcard").querySelector(".mc-head .thumb"));
}, true);

// 1.44 (П3): the back of a market card — the best three levels each side and the spread, read once when turned
document.addEventListener("flip-open", async (e) => {
  const back = e.detail?.back, token = back?.dataset.book, box = back?.querySelector(".mc-book");
  if (!token || !box) return;
  try {
    const b = await api("/api/book?token=" + encodeURIComponent(token));
    const lv = (rows, cls) => rows.slice(0, 3).map(([p, n]) => `<div class="mcb-row ${cls}"><b>${String(Math.round(p * 1000) / 10).replace(".", ",")}¢</b><span>${Math.round(n).toLocaleString("ru-RU")} акц.</span></div>`).join("");
    const bid = b.bids?.[0]?.[0], ask = b.asks?.[0]?.[0];
    box.innerHTML = `<div class="mcb-cols"><div><small>Продают</small>${lv(b.asks || [], "ask") || '<p class="muted small">нет</p>'}</div><div><small>Покупают</small>${lv(b.bids || [], "bid") || '<p class="muted small">нет</p>'}</div></div>
      <p class="mcb-spread">${bid != null && ask != null ? `Спред ${(Math.round((ask - bid) * 1000) / 10).toString().replace(".", ",")}¢ · середина ${pct((ask + bid) / 2)}` : "Стакан пуст с одной стороны"}</p>`;
  } catch (err) { box.innerHTML = `<p class="muted small">${esc(err.message)}</p>`; }
});
