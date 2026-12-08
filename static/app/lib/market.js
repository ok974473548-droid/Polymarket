// Рынки: плитка события (MarketTile.kt), лидеры исходов, график вероятностей и тикет покупки/продажи (Ticket.kt).
import { api, errorText, SignedOut } from "./api.js";
import { icon } from "./icons.js";
import { esc, usd, cents, chance, compact, shares as fmtShares, signedPct } from "./fmt.js";
import { pic, sheet, busy, tell, haptic, on, seg } from "./ui.js";
import { emit } from "./state.js";

const BASE = "/app";
const known = new Map();                    // slug → событие, чтобы «Да»/«Нет» открывали тикет без нового запроса
export const remember = (ev) => { if (ev?.slug) known.set(ev.slug, ev); return ev; };
export const eventHref = (slug, condition, side) =>
  `${BASE}/event/${encodeURIComponent(slug)}` + (condition ? `?m=${encodeURIComponent(condition)}${side != null ? "&side=" + side : ""}` : "");

const yesPrice = (c) => {
  const p = c?.outcomes?.[0]?.price;
  return Number.isFinite(+p) ? +p : null;
};
export { yesPrice };

/** Открытые вопросы события по цене «Да» — первым лидер (tileOutcomes). */
export function leaders(ev, n = 3) {
  const all = (ev?.contracts || []).filter((c) => !c.closed);
  const list = (all.length ? all : ev?.contracts || []).slice();
  const single = (ev?.contracts || []).length <= 1;
  if (!single) list.sort((a, b) => (yesPrice(b) ?? -1) - (yesPrice(a) ?? -1));
  return { single, rows: list.slice(0, n) };
}
export const outcomeName = (c) => c?.label || c?.question || c?.outcomes?.[0]?.name || "Да";

/** Срок события: «через 3 дн» / «до 12 дек» (tileDeadline). */
export function deadline(end) {
  const t = Date.parse(end || "");
  if (!t) return "";
  const s = (t - Date.now()) / 1000;
  if (s <= 0) return "решается";
  if (s < 86400) { const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60); return h ? `через ${h} ч ${m} мин` : `через ${m} мин`; }
  if (s < 86400 * 14) return `через ${Math.floor(s / 86400)} дн`;
  return "до " + new Date(t).toLocaleDateString("ru-RU", { day: "numeric", month: "short", year: new Date(t).getFullYear() !== new Date().getFullYear() ? "numeric" : undefined }).replace(".", "");
}

/** Плитка события: картинка, объём, вопрос, шанс лидера, «Да»/«Нет». */
export function marketTile(ev, { wide = false, cls = "" } = {}) {
  remember(ev);
  const { single, rows } = leaders(ev, 1);
  const c = rows[0];
  const p = yesPrice(c);
  const ch = c?.change24h;
  const change = Number.isFinite(+ch) && Math.abs(ch) >= 0.005 ? `<span class="pill ${ch > 0 ? "green" : "red"}">${ch > 0 ? "▲" : "▼"} ${Math.round(Math.abs(ch) * 100)} п.</span>` : "";
  const dl = deadline(ev.end);
  return `<div class="tile mtile ${wide ? "wide" : ""} ${cls}" data-slug="${esc(ev.slug)}">
    <a class="cover" href="${eventHref(ev.slug)}" aria-label="${esc(ev.title)}"></a>
    <div class="row">${pic(ev.image, ev.title, "sm")}<span class="tiny muted ell grow">${Number.isFinite(+ev.volume) ? compact(ev.volume) + " объём" : ""}${dl ? " · " + esc(dl) : ""}</span></div>
    <b class="mq clamp2">${esc(ev.title)}</b>
    ${!single && c ? `<span class="small text2 ell lead-name">${esc(outcomeName(c))}</span>` : ""}
    <div class="row"><span class="mid">${chance(p)}</span>${change}</div>
    ${c && !c.closed ? `<div class="yn"><button type="button" class="yes" data-buy="0">Да <small>${cents(p)}</small></button>
      <button type="button" class="no" data-buy="1">Нет <small>${cents(p == null ? null : 1 - p)}</small></button></div>` : `<span class="pill">Закрыт</span>`}
  </div>`;
}

/** Кнопки «Да»/«Нет» плиток внутри root открывают тикет. */
export function bindTiles(root) {
  on(root, "click", "[data-buy]", (e, b) => {
    e.preventDefault();
    const tile = b.closest("[data-slug]");
    const ev = known.get(tile?.dataset.slug);
    if (!ev) return;
    const cond = b.dataset.cond || tile.dataset.cond;
    const c = cond ? ev.contracts.find((x) => x.condition === cond) : leaders(ev, 1).rows[0];
    if (c) openTicket({ event: ev, contract: c, outcome: +b.dataset.buy });
  });
}

// ── график вероятностей (probchart): несколько линий, ось %, наведение ──
export function probChart(host, series, { height = 220 } = {}) {
  const lines = series.filter((s) => s.points?.length > 1);
  if (!lines.length) { host.innerHTML = `<div class="empty small" style="padding:30px 0">Истории цены пока нет</div>`; return; }
  const w = Math.max(280, host.clientWidth || 320), h = height, padR = 44, padT = 10, padB = 22;
  let t0 = Infinity, t1 = -Infinity, lo = 1, hi = 0;
  for (const s of lines) for (const [t, p] of s.points) { t0 = Math.min(t0, t); t1 = Math.max(t1, t); lo = Math.min(lo, p); hi = Math.max(hi, p); }
  // размах не меньше 20 п. п., шаг по круглым процентам
  let span = Math.max(0.2, hi - lo); const mid = (hi + lo) / 2;
  lo = Math.max(0, mid - span / 2 - 0.02); hi = Math.min(1, mid + span / 2 + 0.02);
  if (hi - lo < 0.2) { if (lo === 0) hi = 0.2; else lo = hi - 0.2; }
  const step = [0.05, 0.1, 0.2, 0.25].find((s) => (hi - lo) / s <= 5) || 0.25;
  const X = (t) => ((t - t0) / Math.max(1, t1 - t0)) * (w - padR - 4) + 2;
  const Y = (p) => padT + (1 - (p - lo) / (hi - lo)) * (h - padT - padB);
  let grid = "";
  for (let v = Math.ceil(lo / step) * step; v <= hi + 1e-9; v += step) {
    grid += `<line x1="0" x2="${w - padR}" y1="${Y(v)}" y2="${Y(v)}" stroke="#E0D9ED" stroke-dasharray="3 4"/><text x="${w - padR + 6}" y="${Y(v) + 4}">${Math.round(v * 100)}%</text>`;
  }
  const paths = lines.map((s) => `<path d="${s.points.map(([t, p], i) => (i ? "L" : "M") + X(t).toFixed(1) + " " + Y(p).toFixed(1)).join("")}" fill="none" stroke="${s.color}" stroke-width="2.2" stroke-linejoin="round" stroke-linecap="round"/>`).join("");
  const ends = lines.map((s) => { const [t, p] = s.points[s.points.length - 1]; return `<circle cx="${X(t)}" cy="${Y(p)}" r="4" fill="${s.color}" stroke="#fff" stroke-width="2"/>`; }).join("");
  const fmtT = (t) => new Date(t * 1000).toLocaleString("ru-RU", t1 - t0 > 86400 * 3 ? { day: "numeric", month: "short" } : { hour: "2-digit", minute: "2-digit" });
  host.innerHTML = `<svg class="chart" viewBox="0 0 ${w} ${h}" width="100%" height="${h}" role="img" aria-label="График вероятности">
    ${grid}${paths}${ends}<text x="2" y="${h - 4}">${fmtT(t0)}</text><text x="${w - padR}" y="${h - 4}" text-anchor="end">${fmtT(t1)}</text>
    <g class="cross" visibility="hidden"><line y1="${padT}" y2="${h - padB}" stroke="#605776" stroke-width="1"/></g></svg>
    <div class="chart-tip small" hidden></div>`;
  const svg = host.querySelector("svg"), cross = svg.querySelector(".cross"), line = cross.querySelector("line"), tip = host.querySelector(".chart-tip");
  const move = (e) => {
    const r = svg.getBoundingClientRect();
    const x = ((e.clientX - r.left) / r.width) * w;
    const t = t0 + ((x - 2) / (w - padR - 4)) * (t1 - t0);
    if (t < t0 || t > t1) return leave();
    line.setAttribute("x1", x); line.setAttribute("x2", x); cross.setAttribute("visibility", "visible");
    const vals = lines.map((s) => { let best = s.points[0]; for (const pt of s.points) { if (pt[0] <= t) best = pt; else break; } return [s, best[1]]; });
    tip.hidden = false;
    tip.innerHTML = `<b>${fmtT(t)}</b> ` + vals.map(([s, p]) => `<span style="color:${s.color}">●</span> ${esc(s.name)} ${chance(p)}`).join(" · ");
  };
  const leave = () => { cross.setAttribute("visibility", "hidden"); tip.hidden = true; };
  svg.addEventListener("pointermove", move);
  svg.addEventListener("pointerleave", leave);
}

// ── тикет (Ticket.kt): покупка или продажа, рыночная или лимитная, предпросмотр /api/quote ──
const AMOUNTS = [5, 10, 25, 50, 100];
export function openTicket({ event, contract, outcome = 0, side = "buy", account = null, shares = null, onDone } = {}) {
  let type = "market", accounts = null, quoteSeq = 0;
  let acc = account;
  const tokenOf = () => contract.outcomes?.[outcome]?.token;
  const priceOf = () => { const p = contract.outcomes?.[outcome]?.price; return Number.isFinite(+p) ? +p : null; };
  const multi = (event?.contracts || []).length > 1;
  const s = sheet(side === "buy" ? "Покупка" : "Продажа", `
    <div class="row">${pic(contract.image || event?.image, event?.title, "")}<div class="grow"><b class="clamp2">${esc(event?.title || contract.question)}</b>
      ${multi ? `<div class="small text2 ell">${esc(outcomeName(contract))}</div>` : ""}</div></div>
    <div data-side>${seg([["buy", "Купить"], ["sell", "Продать"]], side)}</div>
    <div class="yn" data-outs>${(contract.outcomes || []).slice(0, 2).map((o, i) =>
      `<button type="button" class="${i ? "no" : "yes"}" data-out="${i}" aria-pressed="${i === outcome}">${esc(o.name === "Yes" ? "Да" : o.name === "No" ? "Нет" : o.name)} <small>${cents(o.price)}</small></button>`).join("")}</div>
    <div data-type>${seg([["market", "Рыночная"], ["limit", "Лимитная"]], type)}</div>
    <label class="field" data-price-f hidden><span>Цена за акцию, ¢</span><input class="input" inputmode="decimal" data-price></label>
    <label class="field"><span data-qty-l>Сумма, $</span><input class="input big-in" inputmode="decimal" data-qty autocomplete="off"></label>
    <div class="chips" data-quick>${AMOUNTS.map((a) => `<button type="button" class="chip" data-add="${a}">+$${a}</button>`).join("")}</div>
    <div class="field" data-acc-f hidden><span>Счёт</span><select class="input" data-acc></select></div>
    <div class="well quote" data-quote><span class="muted small">Введите сумму</span></div>
    <div class="err-line small" role="alert" hidden></div>
    <button type="button" class="key wide" data-go disabled>Купить</button>
    <p class="tiny muted" style="margin:0;text-align:center">Сделки виртуальные: по живым ценам и стаканам Polymarket, с настоящими комиссиями.</p>`, { cls: "ticket" });
  const b = s.body, $ = (q) => b.querySelector(q);
  const qty = $("[data-qty]"), price = $("[data-price]"), go = $("[data-go]"), quote = $("[data-quote]"), errLine = $(".err-line");
  if (shares) qty.value = String(Math.floor(shares * 100) / 100);
  const useAmount = () => type === "market" && side === "buy";
  const sync = () => {
    b.querySelectorAll("[data-out]").forEach((x) => x.setAttribute("aria-pressed", String(+x.dataset.out === outcome)));
    $("[data-price-f]").hidden = type !== "limit";
    $("[data-qty-l]").textContent = useAmount() ? "Сумма, $" : "Акций";
    $("[data-quick]").hidden = !useAmount();
    if (type === "limit" && !price.value) { const p = priceOf(); if (p != null) price.value = String(+(p * 100).toFixed(1)).replace(".", ","); }
    s.el.querySelector("header h2").textContent = side === "buy" ? "Покупка" : "Продажа";
    go.classList.toggle("red", side === "sell");
    refresh();
  };
  const num = (v) => { const n = parseFloat(String(v).replace(",", ".").replace(/\s/g, "")); return Number.isFinite(n) ? n : null; };
  const body = () => {
    const q = num(qty.value);
    const o = { condition: contract.condition, token: tokenOf(), side, type, [useAmount() ? "amount" : "shares"]: q };
    if (acc) o.account = acc;
    if (type === "limit") o.price = (num(price.value) ?? 0) / 100;
    return o;
  };
  let timer = 0;
  function refresh() {
    clearTimeout(timer);
    errLine.hidden = true;
    const q = num(qty.value);
    if (!q || q <= 0) { go.disabled = true; go.textContent = side === "buy" ? "Купить" : "Продать"; quote.innerHTML = `<span class="muted small">${useAmount() ? "Введите сумму" : "Введите число акций"}</span>`; return; }
    timer = setTimeout(async () => {
      const id = ++quoteSeq;
      quote.innerHTML = `<span class="muted small">Считаем…</span>`;
      try {
        const r = await api("/api/quote", body());
        if (id !== quoteSeq) return;
        const rows = side === "buy"
          ? [["Средняя цена", cents(r.avg)], ["Акций", fmtShares(r.shares)], ["Комиссия", usd(r.fees)], ["При выигрыше", `<b class="up">${usd(r.to_win)}</b>`], ["Свободно на счёте", usd(r.balance)]]
          : [["Средняя цена", cents(r.avg)], ["Получите", `<b>${usd(r.cost ?? r.gross)}</b>`], ["Комиссия", usd(r.fees)], ["Есть акций", fmtShares(r.available_shares)]];
        quote.innerHTML = rows.map(([k, v]) => `<div class="qrow"><span class="muted">${k}</span><span>${v}</span></div>`).join("");
        go.disabled = false;
        go.textContent = side === "buy" ? `Купить за ${usd(r.cost ?? q)}` : `Продать ${fmtShares(r.shares ?? q)} акц.`;
      } catch (e) {
        if (id !== quoteSeq) return;
        quote.innerHTML = "";
        errLine.textContent = errorText(e); errLine.hidden = false;
        go.disabled = true;
      }
    }, 280);
  }
  on(b, "click", "[data-side] [data-seg]", (e, x) => { side = x.dataset.seg; b.querySelectorAll("[data-side] [data-seg]").forEach((y) => y.setAttribute("aria-selected", String(y === x))); fillAccounts(); sync(); });
  // 1.51.1: the autopilot's money is only for its copies — its account is offered for selling, never for buying
  let pilotId = null;
  const fillAccounts = () => {
    if (!accounts) return;
    const shown = accounts.filter((a) => side === "sell" || a.id !== pilotId);
    if (acc && !shown.some((a) => a.id === acc)) { acc = shown.find((a) => a.kind === "main")?.id || null; refresh(); }
    $("[data-acc-f]").hidden = shown.length < 2;
    if (shown.length < 2) return;
    $("[data-acc]").innerHTML = shown.map((a) => `<option value="${a.id}" ${a.id === acc ? "selected" : ""}>${esc(a.kind === "main" ? "Собственные ставки" : a.id === pilotId ? "Автопилот" : a.name)} · ${usd(a.cash)}</option>`).join("");
  };
  on(b, "click", "[data-type] [data-seg]", (e, x) => { type = x.dataset.seg; b.querySelectorAll("[data-type] [data-seg]").forEach((y) => y.setAttribute("aria-selected", String(y === x))); sync(); });
  on(b, "click", "[data-out]", (e, x) => { outcome = +x.dataset.out; price.value = ""; sync(); });
  on(b, "click", "[data-add]", (e, x) => { qty.value = String((num(qty.value) || 0) + +x.dataset.add); haptic(4); refresh(); });
  qty.addEventListener("input", refresh);
  price.addEventListener("input", refresh);
  $("[data-acc]").addEventListener("change", (e) => { acc = +e.target.value || null; refresh(); });
  const submit = async () => {
    const restore = busy(go, side === "buy" ? "Покупаем…" : "Продаём…");
    try {
      const r = await api("/api/order", body());
      haptic(20);
      s.close();
      const st = r?.status || r?.order?.status;
      tell(st === "open" ? "Заявка выставлена" : side === "buy" ? "Куплено" : "Продано");
      emit("account", {});
      onDone?.(r);
    } catch (e) {
      restore();
      if (e instanceof SignedOut) return;
      errLine.textContent = errorText(e); errLine.hidden = false;
    }
  };
  // крупная покупка (от $100) — удержанием, как ticketNeedsHold
  const needsHold = () => side === "buy" && useAmount() && (num(qty.value) || 0) >= 100;
  let holdTimer = 0, held = false;
  go.classList.add("hold");
  go.style.setProperty("--hold", "700ms");
  go.addEventListener("pointerdown", (e) => {
    if (go.disabled || !needsHold() || e.button > 0) return;
    held = false; go.classList.add("holding"); haptic(6);
    holdTimer = setTimeout(() => { held = true; go.classList.remove("holding"); haptic(20); submit(); }, 700);
  });
  for (const t of ["pointerup", "pointerleave", "pointercancel"]) go.addEventListener(t, () => { clearTimeout(holdTimer); go.classList.remove("holding"); });
  go.addEventListener("click", () => {
    if (go.disabled) return;
    if (needsHold()) { if (!held) tell("Удерживайте кнопку, чтобы купить на $100 и больше"); return; }
    submit();
  });
  api("/api/accounts/summary").then((d) => {
    accounts = (d?.accounts || []).filter((a) => a.kind === "main" || a.id === d.autopilot_account_id || a.kind === "copy");
    pilotId = d?.autopilot_account_id ?? null;
    if (!acc) acc = accounts.find((a) => a.kind === "main")?.id || null;
    fillAccounts();
  }).catch(() => {});
  sync();
  setTimeout(() => qty.focus({ preventScroll: true }), 300);
  return s;
}

export { signedPct };
