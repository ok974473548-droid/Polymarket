// Пользователи (AdminScreen): люди со счётом и статусом, приглашения (ссылка показывается один раз),
// блокировка и удаление удержанием, состояние сервиса.
import { api, errorText } from "../lib/api.js";
import { esc, usd, ago } from "../lib/fmt.js";
import { sk, seg, errorRow, empty, on, tell, sheet, busy, holdTo, avatarHue } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { state } from "../lib/state.js";

const TABS = [["users", "Люди"], ["invites", "Приглашения"], ["health", "Сервис"]];
const INV = { open: ["ждёт", "green"], used: ["использовано", ""], revoked: ["отозвано", "red"], expired: ["истекло", ""] };
const date = (t) => t ? new Date(t * 1000).toLocaleDateString("ru-RU", { day: "numeric", month: "short", year: "numeric" }) : "—";

export default async function admin(ctx) {
  ctx.title("Пользователи");
  const { el } = ctx;
  if (!state.user?.is_admin) { el.innerHTML = empty("Только для администратора", "Попросите администратора добавить вам права.", { ic: "shield" }); return; }
  let tab = TABS.some(([k]) => k === ctx.query.get("tab")) ? ctx.query.get("tab") : "users";
  el.innerHTML = `<h1 class="h1">Пользователи</h1><button type="button" class="key wide" data-invite>${icon("plus", 18)}Пригласить человека</button>
    <div data-tabs>${seg(TABS, tab)}</div><div data-body>${sk(240)}</div>`;
  const host = el.querySelector("[data-body]");

  async function users() {
    const rows = await api("/api/admin/users");
    if (!ctx.active() || tab !== "users") return;
    host.innerHTML = `<div class="tile"><div class="list">${rows.map((u) => `<div class="li" data-u="${u.id}">
      <span class="avatar" style="--h:${avatarHue(u.username)}">${esc(u.username.slice(0, 1).toUpperCase())}</span>
      <span class="main"><b>${esc(u.username)}${u.me ? " · вы" : ""}</b><small>${usd(u.equity)} · ${u.autopilot ? "автопилот вкл" : "автопилот выкл"}${u.copies ? ` · копий ${u.copies}` : ""}</small>
        <small>с ${date(u.created)} · вход ${u.last_login ? ago(u.last_login) : "не было"}</small></span>
      ${u.is_admin ? `<span class="pill gold">Админ</span>` : u.blocked ? `<span class="pill red">Заблокирован</span>` : ""}
      ${u.is_admin || u.me ? "" : `<button type="button" class="key white small" data-umenu="${u.id}" data-name="${esc(u.username)}" data-blocked="${u.blocked ? 1 : 0}" aria-label="Действия">${icon("more", 16)}</button>`}
    </div>`).join("")}</div></div>
    <p class="muted small" style="margin-top:10px">Новый человек регистрируется по ссылке-приглашению. Заблокированный не может войти, его копирование и автопилот останавливаются.</p>`;
  }
  async function invites() {
    const rows = await api("/api/admin/invites");
    if (!ctx.active() || tab !== "invites") return;
    host.innerHTML = rows.length ? `<div class="tile"><div class="list">${rows.map((r) => {
      const [label, tone] = INV[r.status] || [r.status, ""];
      return `<div class="li"><span class="mic">${icon("link", 17)}</span><span class="main"><b>${esc(r.note || "Без заметки")}</b>
        <small>${r.status === "used" ? `зарегистрировался ${esc(r.used_by_name || "")} · ${date(r.used_at)}` : r.status === "open" ? `действует до ${date(r.expires)}` : `создано ${date(r.created)}`}</small></span>
        <span class="pill ${tone}">${label}</span>
        ${r.status === "open" ? `<button type="button" class="key white small" data-revoke="${r.id}" aria-label="Отозвать">${icon("close", 14)}</button>` : ""}</div>`;
    }).join("")}</div></div>` : empty("Приглашений пока нет", "Нажмите «Пригласить» — появится одноразовая ссылка для регистрации.", { ic: "link" });
  }
  async function health() {
    const [h, m] = await Promise.all([api("/api/admin/health"), api("/api/admin/money-check").catch(() => null)]);
    if (!ctx.active() || tab !== "health") return;
    const st = h.stream || {}, bad = (h.jobs || []).filter((j) => j.failing || j.error || j.overdue > 0);
    const errs = (m?.issues || []).filter((i) => i.level === "error").length;
    const sec = (v) => v == null ? "—" : v < 10 ? v.toFixed(1) + " с" : Math.round(v) + " с";
    host.innerHTML = `<div class="grid2">
        <div class="tile fig"><small>Версия</small><b>${esc(h.version)}</b><small>работает ${Math.round((h.uptime || 0) / 3600)} ч</small></div>
        <div class="tile fig"><small>Поток сделок</small><b class="${st.connected ? "up" : "down"}">${st.connected ? "на связи" : "нет связи"}</b><small>${st.leaders ?? 0} игроков · тишина ${sec(st.silent)}</small></div>
        <div class="tile fig"><small>Задержка копий</small><b>${sec(h.copy_since_start?.stream?.p50)}</b><small>90% — ${sec(h.copy_since_start?.stream?.p90)}</small></div>
        <div class="tile fig"><small>Деньги</small><b class="${errs ? "down" : "up"}">${m ? (errs ? `${errs} расхождений` : "сходятся") : "—"}</b><small>${m?.at ? "проверено " + ago(m.at) : "проверки не было"}</small></div>
      </div>
      <div class="section"><h2>Фоновые задачи</h2><span class="muted small">${bad.length ? `с ошибками: ${bad.length}` : "все в порядке"}</span></div>
      <div class="tile"><div class="list">${(h.jobs || []).map((j) => `<div class="li"><span class="main"><b>${esc(j.job)}</b>
        <small>${j.every ? `раз в ${j.every >= 60 ? Math.round(j.every / 60) + " мин" : j.every + " с"} · ` : ""}${j.last_ok ? "успех " + ago(j.last_ok) : "ещё не было"}${j.p95 != null ? ` · 95% — ${sec(j.p95)}` : ""}</small>
        ${j.failing || j.error ? `<small class="down">${esc(String(j.failing || j.error).slice(0, 140))}</small>` : ""}</span>
        <span class="pill ${j.failing || j.error ? "red" : j.overdue > 0 ? "gold" : "green"}">${j.failing || j.error ? "ошибка" : j.overdue > 0 ? "опаздывает" : "ок"}</span></div>`).join("")}</div></div>
      <button type="button" class="key white wide" data-money style="margin-top:12px">${icon("refresh", 16)}Проверить деньги сейчас</button>`;
  }
  const LOAD = { users, invites, health };
  async function load() {
    host.innerHTML = sk(240);
    try { await LOAD[tab](); } catch (e) { if (ctx.active()) errorRow(host, e, load); }
  }

  on(el, "click", "[data-tabs] [data-seg]", (e, b) => {
    tab = b.dataset.seg; ctx.setQuery({ tab: tab === "users" ? null : tab });
    el.querySelectorAll("[data-tabs] [data-seg]").forEach((x) => x.setAttribute("aria-selected", String(x === b)));
    load();
  });
  on(el, "click", "[data-revoke]", async (e, b) => {
    try { await api("/api/admin/invite/revoke", { id: +b.dataset.revoke }); tell("Приглашение отозвано"); load(); } catch (x) { tell(errorText(x)); }
  });
  on(el, "click", "[data-money]", async (e, b) => {
    const r = busy(b, "Проверяем…");
    try { const m = await api("/api/admin/money-check?run=1"); const n = (m?.issues || []).filter((i) => i.level === "error").length; tell(n ? `Расхождений: ${n}` : "Деньги сходятся"); load(); }
    catch (x) { r(); tell(errorText(x)); }
  });
  on(el, "click", "[data-umenu]", (e, b) => {
    const id = +b.dataset.umenu, name = b.dataset.name, blocked = b.dataset.blocked === "1";
    const s = sheet(name, `<button type="button" class="menu-item" data-block>${icon(blocked ? "play" : "pause", 18)}<span class="grow">${blocked ? "Разблокировать" : "Заблокировать"}</span></button>
      <p class="muted small">${blocked ? "Человек снова сможет войти; копирование и автопилот включите на его счетах заново." : "Человек выйдет со всех устройств, его копирование и автопилот остановятся."}</p>
      <button type="button" class="key white wide danger-text" data-del>${icon("trash", 16)}Удалить со всеми данными</button>`);
    s.body.querySelector("[data-block]").onclick = async (ev) => {
      const r = busy(ev.currentTarget);
      try { await api("/api/admin/user/block", { id, blocked: !blocked }); s.close(); tell(blocked ? `${name} разблокирован` : `${name} заблокирован`); load(); }
      catch (x) { r(); tell(errorText(x)); }
    };
    holdTo(s.body.querySelector("[data-del]"), async () => {
      try { await api("/api/admin/user/delete", { id }); s.close(); tell(`${name} удалён`); load(); } catch (x) { tell(errorText(x)); }
    }, { ms: 1500, say: "Удерживайте, чтобы удалить человека и все его счета" });
  });
  on(el, "click", "[data-invite]", () => {
    const s = sheet("Пригласить человека", `<label class="field"><span>Заметка — для кого</span><input class="input" data-note maxlength="80" placeholder="Например: Саша"></label>
      <label class="field"><span>Срок действия</span><select class="input" data-days><option value="1">1 день</option><option value="7" selected>7 дней</option><option value="30">30 дней</option></select></label>
      <div class="err-line small" hidden></div><button type="button" class="key wide" data-ok>Создать ссылку</button>`);
    s.body.querySelector("[data-ok]").onclick = async (ev) => {
      const r = busy(ev.currentTarget);
      try {
        const inv = await api("/api/admin/invite", { note: s.body.querySelector("[data-note]").value, days: +s.body.querySelector("[data-days]").value });
        const link = `${location.origin}/join?invite=${encodeURIComponent(inv.token)}`;
        s.body.innerHTML = `<p class="text2" style="margin:0">Ссылка одноразовая и показывается только сейчас. Отправьте её человеку — он придумает имя и пароль.</p>
          <div class="tile" style="word-break:break-all;font-size:14px" data-link>${esc(link)}</div>
          <div class="grid2"><button type="button" class="key" data-copy>${icon("link", 16)}Скопировать</button>${navigator.share ? `<button type="button" class="key white" data-share>${icon("share", 16)}Отправить</button>` : ""}</div>
          <span class="muted small">Действует до ${date(inv.expires)}.</span>`;
        s.body.querySelector("[data-copy]").onclick = async () => {
          try { await navigator.clipboard.writeText(link); tell("Ссылка скопирована"); }
          catch { const sel = getSelection(); sel.selectAllChildren(s.body.querySelector("[data-link]")); tell("Выделено — скопируйте вручную"); }
        };
        const sh = s.body.querySelector("[data-share]");
        if (sh) sh.onclick = () => navigator.share({ title: "Приглашение в Nebula", text: "Регистрация в Nebula по приглашению", url: link }).catch(() => {});
        if (tab === "invites") load();
      } catch (x) { r(); const er = s.body.querySelector(".err-line"); er.textContent = errorText(x); er.hidden = false; }
    };
  });
  await load();
}
