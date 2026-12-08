// Мои кошельки (1.51): портфели на других площадках по публичному адресу — Polymarket и Limitless.
// Только чтение: ключи не нужны и не хранятся; Kalshi без ключа API свой портфель не отдаёт.
import { api } from "../lib/api.js";
import { esc, usd, signedUsd, cents, shares, ago, signClass } from "../lib/fmt.js";
import { pic, sk, seg, errorRow, empty, on, tell, busy, offerOrCommit } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { BASE } from "../main.js";

export default async function wallets(ctx) {
  ctx.title("Мои кошельки");
  const { el } = ctx;
  let venue = "polymarket", data = null;
  el.innerHTML = `<h1 class="h1">Мои кошельки</h1><div data-body>${sk(140)}${sk(220)}</div>`;
  const body = el.querySelector("[data-body]");

  function draw() {
    const ws = data.wallets || [];
    body.innerHTML = `${ws.length ? "" : empty("Нет подключённых кошельков", "Добавьте адрес своего кошелька Polymarket или Limitless — позиции появятся рядом с виртуальными счетами.", { ic: "bank" })}
      ${ws.length ? `<div class="tile stack"><div class="row" style="justify-content:space-between"><small class="muted">На всех площадках</small><small class="muted">${ws.length} кошел.</small></div>
        <div class="grid3"><div class="fig"><small>Стоимость</small><b>${usd(data.total.value)}</b></div><div class="fig"><small>Вложено</small><b>${usd(data.total.cost)}</b></div>
        <div class="fig"><small>Итог</small><b class="${signClass(data.total.pnl)}">${signedUsd(data.total.pnl)}</b></div></div></div>` : ""}
      ${ws.map((w) => `<section class="shelf" data-w="${w.id}"><div class="section"><h2>${esc(w.label || w.venue_name)}</h2><span class="pill">${esc(w.venue_name)}</span>
          <button type="button" class="key white small" data-del aria-label="Отключить кошелёк">${icon("trash", 16)}</button></div>
        <div class="tile stack"><div class="row" style="justify-content:space-between"><span class="mono tiny muted">${esc(w.address.slice(0, 8) + "…" + w.address.slice(-6))}</span>
          ${w.venue === "polymarket" ? `<a class="link small" href="${BASE}/traders/${esc(w.address)}">Профиль ${icon("next", 12)}</a>` : ""}</div>
          ${w.error && w.value == null ? `<span class="muted small">Не удалось прочитать: ${esc(w.error)}</span>` : `<div class="grid3"><div class="fig"><small>Стоимость</small><b>${usd(w.value)}</b></div>
            <div class="fig"><small>Вложено</small><b>${usd(w.cost)}</b></div><div class="fig"><small>Итог</small><b class="${signClass(w.pnl)}">${signedUsd(w.pnl)}</b></div></div>`}
          ${w.rows?.length ? `<div class="list">${w.rows.slice(0, 20).map((p) => `<a class="li" ${p.url ? `href="${p.slug ? `${BASE}/event/${encodeURIComponent(p.slug)}` : esc(p.url)}"${p.slug ? "" : ' target="_blank" rel="noopener noreferrer"'}` : ""}>${pic(p.image, p.title, "sm")}
              <span class="main"><b>${esc(p.title)}</b><small>«${esc(p.outcome)}» · ${shares(p.shares)} акц. по ${cents(p.avg)} → ${cents(p.price)}${p.closed ? " · решён" : ""}</small></span>
              <span class="side"><b>${usd(p.value)}</b><small class="${signClass(p.pnl)}">${signedUsd(p.pnl)}</small></span></a>`).join("")}</div>`
            : w.value != null ? `<span class="muted small">Открытых позиций нет</span>` : ""}
          ${w.at ? `<span class="tiny muted">Обновлено ${esc(ago(w.at))}</span>` : ""}</div></section>`).join("")}
      <section class="shelf"><div class="section"><h2>Подключить кошелёк</h2></div><form class="tile stack" data-add>
        <div data-venue>${seg((data.venues || []).map((v) => [v.id, v.name]), venue)}</div>
        <label class="input-wrap"><input class="input" name="address" placeholder="Адрес кошелька 0x…" autocomplete="off" spellcheck="false" required pattern="0x[0-9a-fA-F]{40}" aria-label="Адрес кошелька"></label>
        <label class="input-wrap"><input class="input" name="label" placeholder="Название, необязательно" maxlength="60" aria-label="Название"></label>
        <button type="submit" class="key">${icon("plus", 18)} Подключить</button>
        <small class="muted">${esc(data.note || "")}</small></form></section>
      `;
  }
  async function load() {
    try { data = await api("/api/external"); if (ctx.active()) draw(); }
    catch (e) { if (ctx.active()) errorRow(body, e, load); }
  }
  on(el, "click", "[data-venue] [data-seg]", (e, b) => {
    venue = b.dataset.seg;
    el.querySelectorAll("[data-venue] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b)));
  });
  on(el, "submit", "[data-add]", async (e, form) => {
    e.preventDefault();
    const btn = form.querySelector("[type=submit]"), done = busy(btn, "Читаем позиции…");
    try {
      data = await api("/api/external/add", { venue, address: form.address.value.trim(), label: form.label.value.trim() });
      if (!ctx.active()) return;
      draw(); tell("Кошелёк подключён");
    } catch (x) { done(); tell(x.message); }
  });
  on(el, "click", "[data-del]", (e, b) => {
    const sec = b.closest("[data-w]"), id = +sec.dataset.w;
    offerOrCommit("Кошелёк отключён", {
      apply: () => { sec.hidden = true; },
      revert: () => { sec.hidden = false; },
      commit: async () => { try { data = await api("/api/external/remove", { id }); if (ctx.active()) draw(); } catch (x) { sec.hidden = false; tell(x.message); } },
    });
  });
  await load();
}
