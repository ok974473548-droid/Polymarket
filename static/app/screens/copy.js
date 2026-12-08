// Копирование (CopyScreen.kt): профили копирования со счётом, кого копирует каждый, пауза, удаление, новый профиль.
import { api, errorText } from "../lib/api.js";
import { esc, usd, signedUsd, nameOf, signClass, ago } from "../lib/fmt.js";
import { pic, sk, errorRow, empty, on, tell, sheet, busy, holdTo } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { emit } from "../lib/state.js";
import { BASE } from "../main.js";

export default async function copy(ctx) {
  ctx.title("Копирование");
  const { el } = ctx;
  el.innerHTML = `<h1 class="h1">Копирование</h1><p class="text2" style="margin:0">Новые сделки выбранных трейдеров повторяются на отдельном счёте профиля примерно через секунду.</p>
    <div data-list>${sk(200)}${sk(200)}</div>
    <button type="button" class="key white wide" data-newprof>${icon("plus", 18)}Новый профиль</button>`;
  const host = el.querySelector("[data-list]");
  async function load() {
    try {
      const profiles = await api("/api/copy/profiles");
      if (!ctx.active()) return;
      if (!profiles?.length) { host.innerHTML = empty("Пока никого не копируете", "Откройте трейдера в рейтинге и нажмите «Копировать сделки».", { ic: "swap", action: `<a class="key small" href="${BASE}/traders">К трейдерам</a>` }); return; }
      const lists = await Promise.all(profiles.map((p) => api(`/api/copy/trades?account=${p.id}`).catch(() => [])));
      if (!ctx.active()) return;
      host.innerHTML = profiles.map((p, i) => `<section class="tile stack" style="margin-top:12px">
        <div class="row"><div class="grow"><b style="font-size:17px">${esc(p.name)}</b><div class="tiny muted">${p.paused ? "на паузе · " : ""}свободно ${usd(p.cash)} · в ставках ${usd(p.positions)}</div></div>
          <a class="key white small" href="${BASE}/portfolio?acc=${p.id}">Счёт</a><button type="button" class="key white small" data-pmenu="${p.id}" data-pp="${p.paused ? 1 : 0}" aria-label="Действия">${icon("more", 16)}</button></div>
        <div class="grid2"><div class="fig"><small>Всего</small><b class="money">${usd(p.total)}</b></div><div class="fig"><small>Прибыль</small><b class="${signClass(p.profit)} money">${signedUsd(p.profit)}</b></div></div>
        ${lists[i]?.length ? `<div class="list">${lists[i].map((c) => `<div class="li">${pic(c.leader_image, nameOf(c.leader_name || c.nickname, c.leader), "round")}
          <a class="main" href="${BASE}/traders/${esc(c.leader)}"><b>${esc(c.nickname || nameOf(c.leader_name, c.leader))}</b><small>${c.sizing === "fixed" ? usd(c.amount) + " на сделку" : c.percent + "% от сделки"} · копий ${c.filled}${c.last_error ? " · " + esc(c.last_error) : ""}</small></a>
          <span class="side"><small class="muted">${c.paused ? "пауза" : c.last_check ? ago(c.last_check) : ""}</small></span>
          <button type="button" class="key white small" data-cpause="${c.id}" data-p="${c.paused ? 0 : 1}" aria-label="${c.paused ? "Продолжить" : "Пауза"}">${icon(c.paused ? "play" : "pause", 14)}</button>
          <button type="button" class="key white small" data-cdel="${c.id}" aria-label="Перестать копировать">${icon("trash", 14)}</button></div>`).join("")}</div>` : `<span class="muted small">В профиле пока нет трейдеров.</span>`}
      </section>`).join("");
      host.querySelectorAll("[data-cdel]").forEach((b) => holdTo(b, async () => {
        try { await api("/api/copy/trade/delete", { id: +b.dataset.cdel }); tell("Копирование остановлено"); emit("copy", {}); load(); } catch (x) { tell(errorText(x)); }
      }, { say: "Удерживайте, чтобы перестать копировать" }));
    } catch (e) { if (ctx.active()) errorRow(host, e, load); }
  }
  on(el, "click", "[data-cpause]", async (e, b) => { try { await api("/api/copy/trade/pause", { id: +b.dataset.cpause, paused: b.dataset.p === "1" }); load(); } catch (x) { tell(errorText(x)); } });
  on(el, "click", "[data-pmenu]", (e, b) => {
    const id = +b.dataset.pmenu, paused = b.dataset.pp === "1";
    const s = sheet("Профиль", `<button type="button" class="menu-item" data-a="rename">${icon("sliders", 18)}<span class="grow">Переименовать</span></button>
      <button type="button" class="menu-item" data-a="pause">${icon(paused ? "play" : "pause", 18)}<span class="grow">${paused ? "Продолжить копирование" : "Пауза всего профиля"}</span></button>
      <a class="menu-item" href="${BASE}/portfolio?acc=${id}">${icon("wallet", 18)}<span class="grow">Счёт, пополнить и вывести</span></a>
      <button type="button" class="key white wide danger-text" data-del>Удалить профиль</button>`);
    on(s.body, "click", "[data-a]", async (ev, x) => {
      try {
        if (x.dataset.a === "rename") { const n = prompt("Новое название"); if (!n) return; await api("/api/copy/profile/rename", { id, name: n }); }
        else await api("/api/copy/profile/pause", { id, paused: !paused });
        s.close(); load();
      } catch (er) { tell(errorText(er)); }
    });
    holdTo(s.body.querySelector("[data-del]"), async () => { try { await api("/api/copy/profile/delete", { id }); s.close(); tell("Профиль удалён"); load(); } catch (er) { tell(errorText(er)); } }, { say: "Удерживайте, чтобы удалить профиль" });
  });
  on(el, "click", "[data-newprof]", () => {
    const s = sheet("Новый профиль", `<input class="input" data-n placeholder="Название" value="Профиль копирования">
      <label class="field"><span>Перевести с основного счёта, $</span><input class="input" inputmode="decimal" data-f value="200"></label>
      <div class="err-line small" hidden></div><button type="button" class="key wide" data-ok>Создать</button>`);
    s.body.querySelector("[data-ok]").onclick = async (ev) => {
      const r = busy(ev.currentTarget);
      try {
        const p = await api("/api/copy/profile", { name: s.body.querySelector("[data-n]").value });
        const f = parseFloat(s.body.querySelector("[data-f]").value.replace(",", "."));
        if (f > 0) await api("/api/account/transfer", { id: p.id, amount: f });
        s.close(); tell("Профиль создан"); load();
      } catch (x) { r(); const er = s.body.querySelector(".err-line"); er.textContent = errorText(x); er.hidden = false; }
    };
  });
  await load();
  ctx.live(["copy", "fill", "account"], () => load());
}
