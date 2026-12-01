// People in the app: the administrator's list (block, unblock, delete), invitations, and sign-up by an invitation link.
import { $, api, ago, confirmBox, date, emptyBox, errorBox, esc, go, icon, loadSession, modal, pageScope, route, state, toast, usd } from "../core.js";
import { brand, header, needLogin } from "../layout.js";

// ------------------------------------------------------------------ sign-up by invitation: /join?invite=...
export async function joinPage(main) {
  const scope = pageScope(main);
  const token = route().q.get("invite") || "";
  if (state.user) {
    main.innerHTML = `<div class="gate"><span class="gate-ic">${icon("user", 22)}</span><h2>Вы уже вошли как ${esc(state.user.username)}</h2>
      <p>Чтобы создать другой аккаунт по приглашению, сначала выйдите.</p><a class="btn btn-primary" href="/">На главную</a></div>`;
    return;
  }
  main.innerHTML = '<div class="sk-block tall"></div>';
  try {
    await api("/api/auth/invite?token=" + encodeURIComponent(token), undefined, { signal: scope.signal });
  } catch (e) {
    if (!scope.active() || e.name === "AbortError") return;
    main.innerHTML = `<div class="gate"><span class="gate-ic">${icon("alert", 22)}</span><h2>Приглашение не работает</h2>
      <p>${esc(e.message)}. Попросите администратора прислать новую ссылку.</p><button class="btn" data-login>У меня есть аккаунт — войти</button></div>`;
    return;
  }
  if (!scope.active()) return;
  main.innerHTML = `<div class="auth-page"><div class="auth-card">${brand()}
    <h1>Регистрация по приглашению</h1>
    <p class="muted">Придумайте логин и пароль. На ваш виртуальный счёт будет зачислено $1 000 — все сделки виртуальные, по живым ценам Polymarket.</p>
    <form class="form" id="join-form">
      <label>Логин<input name="username" autocomplete="username" minlength="3" maxlength="40" required placeholder="латиница, цифры, _ . @ -"></label>
      <label>Пароль<input name="password" type="password" autocomplete="new-password" minlength="8" required placeholder="не короче 8 символов"></label>
      <label>Повторите пароль<input name="again" type="password" autocomplete="new-password" minlength="8" required></label>
      <p class="form-error" hidden></p>
      <button class="btn btn-primary btn-block">Создать аккаунт и войти</button>
    </form></div></div>`;
  const f = $("#join-form", main);
  f.onsubmit = async (ev) => {
    ev.preventDefault();
    const err = $(".form-error", f);
    const fail = (m) => {
      err.textContent = m;
      err.hidden = false;
    };
    if (f.password.value !== f.again.value) return fail("Пароли не совпадают");
    try {
      await api("/api/auth/register", { invite: token, username: f.username.value, password: f.password.value });
      await loadSession();
      header();
      toast("Аккаунт создан. Добро пожаловать!");
      if (scope.active()) go("/", { replace: true });
    } catch (e) {
      if (scope.active()) fail(e.message);
    }
  };
}

// ------------------------------------------------------------------ administrator: /admin
export async function adminPage(main) {
  const scope = pageScope(main);
  if (!scope.active()) return;
  if (!state.user) return needLogin(main, "Пользователи", "Войдите как администратор.");
  if (!state.user.is_admin) {
    main.innerHTML = `<div class="gate"><span class="gate-ic">${icon("shield", 22)}</span><h2>Только для администратора</h2><p>Этот раздел видит только администратор приложения.</p><a class="btn btn-primary" href="/">На главную</a></div>`;
    return;
  }
  main.innerHTML = `<div class="page-head"><h1>Пользователи</h1>
      <p class="muted">Новые люди попадают в приложение только по приглашению: одноразовая ссылка с ограниченным сроком.
      У каждого свой виртуальный счёт, копирование и автопилот.</p></div>
    <section class="card adm-svc"><div class="card-head"><h3>Состояние сервиса</h3><button class="btn btn-sm" id="svc-money">${icon("check", 14)} Проверить деньги</button></div>
      <div id="svc-box"><div class="sk-block"></div></div></section>
    <section class="card adm-svc"><div class="card-head"><h3>Скорость у людей за 7 дней</h3></div>
      <p class="muted small">75-й процентиль: три из четырёх открытий были не медленнее. Цели: ответ на нажатие (INP) до 200 мс, первая страница (LCP) до 2,5 с, переход между разделами до 300 мс, сдвиг вёрстки (CLS) до 0,1.</p>
      <div id="rum-box"><div class="sk-block"></div></div></section>
    <section class="card"><div class="card-head"><h3>Приглашения</h3><button class="btn btn-primary btn-sm" id="inv-new">${icon("plus", 14)} Пригласить</button></div>
      <div id="inv-list"><div class="sk-block"></div></div></section>
    <section class="card adm-users"><div class="card-head"><h3>Все пользователи</h3></div><div id="usr-list"><div class="sk-block tall"></div></div></section>`;
  $("#inv-new", main).onclick = () => inviteDialog(() => {
    if (scope.active()) void loadInvites(main);
  });
  main.onclick = (e) => onAction(e, main);
  $("#svc-money", main).onclick = async (e) => {
    const b = e.currentTarget;
    b.disabled = true;
    try {
      const r = await api("/api/admin/money-check?run=1", undefined, { signal: scope.signal });
      if (!scope.active()) return;
      toast(r.ok ? `Деньги сходятся: ${r.accounts} счетов, ${r.ledger} записей журнала` : `Расхождений: ${r.errors}`, r.ok ? "good" : "bad");
      void loadService(main, r);
    } catch (err) {
      if (err.name !== "AbortError") toast(err.message, "bad");
    } finally { b.disabled = false; }
  };
  await Promise.all([loadService(main), loadRum(main), loadInvites(main), loadUsers(main)]);
}

// ------------------------------------------------------------------ 1.38: service state and speed
const secs = (v) => v == null ? "—" : v < 1 ? `${Math.round(v * 1000)} мс` : v < 120 ? `${v.toFixed(v < 10 ? 2 : 0)} с` : `${Math.round(v / 60)} мин`;
const tile = (label, value, note, bad) => `<div class="svc-tile ${bad ? "is-bad" : ""}"><small>${label}</small><b>${value}</b><span>${note}</span></div>`;

async function loadService(main, fresh) {
  const scope = pageScope(main);
  const box = $("#svc-box", main);
  if (!box || !scope.active()) return;
  try {
    const h = await api("/api/admin/health", undefined, { signal: scope.signal });
    if (!scope.active()) return;
    const money = fresh || h.money;
    const st = h.stream;
    const cd = h.copy_delay.stream;
    const failing = h.jobs.filter((j) => j.failing);
    box.innerHTML = `<div class="svc-tiles">
        ${tile("Поток сделок", !st.running ? "не запущен" : !st.leaders ? "ждёт" : st.connected ? "на связи" : "нет связи",
          !st.running ? "фоновые задачи выключены" : !st.leaders ? "копировать пока некого" : `тишина ${secs(st.silent)} · лидеров ${st.leaders}`,
          st.running && st.leaders > 0 && !st.connected)}
        ${tile("Копия через поток", cd ? secs(cd.total_s) : "—", cd ? `p90 ${secs(cd.total_p90_s)} · ${cd.copies} копий` : "копий ещё не было", cd && cd.total_p90_s > 1.5)}
        ${tile("Проверка денег", money ? (money.ok ? "сходится" : `${money.errors} расхожд.`) : "не запускалась",
          money ? `${money.accounts} счетов · ${ago(money.at)}${money.drifts ? ` · ${money.drifts} мелких` : ""}` : "раз в 6 часов", money && !money.ok)}
        ${tile("Фоновые задачи", failing.length ? `${failing.length} с ошибкой` : "в порядке", `${h.jobs.length} задач · потоков ${h.threads}`, failing.length)}
        ${tile("Защита страниц (CSP)", h.csp.mode === "enforce" ? "включена" : "наблюдение", `${h.csp.reports} сообщений о блокировке`, false)}
        ${tile("Версия", esc(h.version), `работает ${secs(h.uptime)}`, false)}
      </div>
      ${money && money.issues?.length ? `<div class="adm-list svc-issues">${money.issues.slice(0, 8).map((i) => `<div class="adm-row"><div class="adm-main"><b>Счёт ${i.account_id}: ${esc(i.detail)}</b><small>${i.check} · ${i.level === "error" ? "ошибка" : "погрешность округления"}</small></div><div class="adm-num"><b>${usd(i.diff)}</b></div></div>`).join("")}</div>` : ""}
      <details class="svc-jobs" ${failing.length || h.jobs.some((j) => j.overdue > 0) ? "open" : ""}><summary>Фоновые задачи (${h.jobs.length})</summary><div class="table-wrap"><table class="table"><thead><tr><th>Задача</th><th>Раз в</th><th>Запусков</th><th>Среднее</th><th>p95</th><th>Последний успех</th><th>Следующий</th><th>Ошибки</th></tr></thead><tbody>
        ${h.jobs.map((j) => `<tr class="${j.failing || j.overdue > 0 ? "is-bad" : ""}"><td title="${esc(j.doc || "")}">${esc(j.job)}${j.overdue > 0 ? ' <span class="badge badge-red">отстаёт</span>' : ""}${j.doc ? `<small class="svc-doc">${esc(j.doc)}</small>` : ""}${j.failing ? `<small class="svc-err">${j.fails > 1 ? `${j.fails} раза подряд: ` : ""}${esc(j.failing)}</small>` : ""}</td><td>${j.every ? secs(j.every) : "—"}</td><td>${j.runs ?? 0}</td><td>${secs(j.avg)}</td><td>${secs(j.p95)}</td><td>${j.last_ok ? ago(j.last_ok) : "—"}</td><td>${j.next_due ? (j.next_due * 1000 <= Date.now() ? "сейчас" : "через " + secs(j.next_due - Date.now() / 1000)) : "—"}</td><td>${j.errors || 0}</td></tr>`).join("")}
      </tbody></table></div>
      ${h.failures?.length ? `<h4 class="svc-sub">Последние сбои</h4><div class="adm-list">${h.failures.slice(0, 8).map((f) => `<div class="adm-row"><div class="adm-main"><b>${esc(f.job)}: ${esc(f.error || f.result)}</b><small>${ago(f.at)} · ${secs(f.seconds)}</small></div></div>`).join("")}</div>` : ""}</details>`;
  } catch (e) {
    if (scope.active() && e.name !== "AbortError") box.innerHTML = errorBox(e, false);
  }
}

const RUM_NAMES = { inp: "Ответ на нажатие", lcp: "Первая страница", nav: "Переход", cls: "Сдвиг вёрстки", loaf: "Долгие кадры" };
const RUM_PAGES = { home: "Главная", traders: "Трейдеры", trader: "Трейдер", markets: "Рынки", event: "Событие", tags: "Теги", watchlist: "Избранное",
  search: "Поиск", "copy-trading": "Копирование", portfolio: "Портфель", autopilot: "Автопилот", api: "API", admin: "Пользователи", join: "Регистрация", other: "Другое" };

function rumValue(r) {
  if (r.over) return "дольше 12 с";
  return r.metric === "cls" ? String(r.p75).replace(".", ",") : r.p75 >= 1000 ? `${(r.p75 / 1000).toFixed(1).replace(".", ",")} с` : `${r.p75} мс`;
}

async function loadRum(main) {
  const scope = pageScope(main);
  const box = $("#rum-box", main);
  if (!box || !scope.active()) return;
  try {
    const r = await api("/api/admin/rum", undefined, { signal: scope.signal });
    if (!scope.active()) return;
    if (!r.overall.length) {
      box.innerHTML = `<p class="muted small">Замеров пока нет: они приходят, когда люди закрывают или сворачивают вкладку.</p>`;
      return;
    }
    const cell = (rows, m, dev) => {
      const x = rows.find((y) => y.metric === m && y.device === dev);
      return x ? `<td class="${x.good ? "is-good" : "is-bad"}">${rumValue(x)}<small>${x.n}</small></td>` : "<td>—</td>";
    };
    const metricsOrder = ["inp", "nav", "lcp", "cls", "loaf"];
    const pages = [...new Set(r.pages.map((x) => x.page))];
    box.innerHTML = `<div class="table-wrap"><table class="table svc-rum"><thead><tr><th></th>${metricsOrder.map((m) => `<th colspan="2">${RUM_NAMES[m]}</th>`).join("")}</tr>
      <tr><th></th>${metricsOrder.map(() => "<th>телефон</th><th>компьютер</th>").join("")}</tr></thead><tbody>
      <tr class="svc-all"><td>Все страницы</td>${metricsOrder.map((m) => cell(r.overall, m, "mobile") + cell(r.overall, m, "desktop")).join("")}</tr>
      ${pages.map((p) => `<tr><td>${RUM_PAGES[p] || esc(p)}</td>${metricsOrder.map((m) => cell(r.pages.filter((x) => x.page === p), m, "mobile") + cell(r.pages.filter((x) => x.page === p), m, "desktop")).join("")}</tr>`).join("")}
      </tbody></table></div>`;
  } catch (e) {
    if (scope.active() && e.name !== "AbortError") box.innerHTML = errorBox(e, false);
  }
}

const STATUS = { open: ["Ждёт", "badge-green"], used: ["Использовано", "badge-gray"], expired: ["Истекло", "badge-gray"], revoked: ["Отозвано", "badge-red"] };

async function loadInvites(main) {
  const scope = pageScope(main);
  const box = $("#inv-list", main);
  if (!box || !scope.active()) return;
  try {
    const rows = await api("/api/admin/invites", undefined, { signal: scope.signal });
    if (!scope.active()) return;
    box.innerHTML = rows.length ? `<div class="adm-list">${rows.map((r) => `<div class="adm-row">
        <div class="adm-main"><b>${esc(r.note || "Приглашение №" + r.id)}</b>
          <small>создано ${date(r.created)} · ${r.status === "used" ? `зарегистрировался <b>${esc(r.used_by_name || "—")}</b> ${ago(r.used_at)}`
            : r.status === "open" ? `действует до ${date(r.expires)}` : ""}</small></div>
        <span class="badge ${STATUS[r.status][1]}">${STATUS[r.status][0]}</span>
        ${r.status === "open" ? `<button class="btn btn-sm btn-danger-ghost" data-revoke="${r.id}">Отозвать</button>` : ""}</div>`).join("")}</div>`
      : `<p class="muted small">Приглашений пока нет. Нажмите «Пригласить» и отправьте ссылку человеку.</p>`;
  } catch (e) {
    if (scope.active() && e.name !== "AbortError") box.innerHTML = errorBox(e, false);
  }
}

async function loadUsers(main) {
  const scope = pageScope(main);
  const box = $("#usr-list", main);
  if (!box || !scope.active()) return;
  try {
    const rows = await api("/api/admin/users", undefined, { signal: scope.signal });
    if (!scope.active()) return;
    box.innerHTML = rows.length ? `<div class="adm-list">${rows.map((u) => `<div class="adm-row ${u.blocked ? "is-blocked" : ""}">
        <div class="adm-main"><b>${esc(u.username)}</b> ${u.is_admin ? '<span class="badge badge-gold">Админ</span>' : ""}${u.me ? ' <span class="badge badge-gray">Это вы</span>' : ""}${u.blocked ? ' <span class="badge badge-red">Заблокирован</span>' : ""}
          <small>с ${date(u.created)} · ${u.last_login ? "вход " + ago(u.last_login) : "ещё не входил"} · копий ${u.copies} · автопилот ${u.autopilot ? "включён" : "выключен"}</small></div>
        <div class="adm-num"><b>${usd(u.equity)}</b><small>всего на счетах</small></div>
        <div class="adm-acts">${u.me || u.is_admin ? "" : `<button class="btn btn-sm" data-block="${u.id}" data-on="${u.blocked ? 0 : 1}" data-name="${esc(u.username)}">${icon(u.blocked ? "check" : "ban", 14)} ${u.blocked ? "Разблокировать" : "Заблокировать"}</button>
          <button class="btn btn-sm btn-danger-ghost" data-delete="${u.id}" data-name="${esc(u.username)}" title="Удалить со всеми данными">${icon("trash", 14)}</button>`}</div></div>`).join("")}</div>`
      : emptyBox("Пользователей нет");
  } catch (e) {
    if (scope.active() && e.name !== "AbortError") box.innerHTML = errorBox(e, false);
  }
}

async function onAction(e, main) {
  const scope = pageScope(main);
  const rv = e.target.closest("[data-revoke]");
  const bl = e.target.closest("[data-block]");
  const del = e.target.closest("[data-delete]");
  try {
    if (rv) {
      if (!(await confirmBox("Отозвать приглашение?", "Ссылка перестанет работать.", "Отозвать", true))) return;
      if (!scope.active()) return;
      await api("/api/admin/invite/revoke", { id: Number(rv.dataset.revoke) });
      toast("Приглашение отозвано");
      void loadInvites(main);
    } else if (bl) {
      const on = bl.dataset.on === "1";
      if (on && !(await confirmBox(`Заблокировать ${bl.dataset.name}?`, "Человек не сможет войти, его копирование и автопилот остановятся. Данные сохранятся — блокировку можно снять.", "Заблокировать", true))) return;
      if (!scope.active()) return;
      await api("/api/admin/user/block", { id: Number(bl.dataset.block), blocked: on });
      toast(on ? "Пользователь заблокирован" : "Блокировка снята");
      void loadUsers(main);
    } else if (del) {
      if (!(await confirmBox(`Удалить ${del.dataset.name}?`, "Будут удалены его счета, позиции, заявки, копирование, автопилот, избранное и уведомления. Отменить нельзя.", "Удалить навсегда", true))) return;
      if (!scope.active()) return;
      await api("/api/admin/user/delete", { id: Number(del.dataset.delete) });
      toast("Пользователь удалён");
      void loadUsers(main);
    }
  } catch (err) {
    toast(err.message, "bad");
  }
}

function inviteDialog(done) {
  const d = modal("Пригласить человека", `<form class="form" id="inv-form">
      <label>Для кого (необязательно)<input name="note" maxlength="80" placeholder="например, Андрей"></label>
      <label>Ссылка действует<select name="days"><option value="1">1 день</option><option value="3">3 дня</option><option value="7" selected>7 дней</option><option value="30">30 дней</option></select></label>
      <p class="form-error" hidden></p>
      <button class="btn btn-primary btn-block">Создать ссылку</button></form>`);
  const f = $("#inv-form", d);
  f.onsubmit = async (ev) => {
    ev.preventDefault();
    try {
      const r = await api("/api/admin/invite", { note: f.note.value, days: Number(f.days.value) });
      if (!d.isConnected || !f.isConnected) { done(); return; }
      const link = `${location.origin}/join?invite=${encodeURIComponent(r.token)}`;
      f.outerHTML = `<div class="form"><p>Отправьте эту ссылку человеку. Она сработает <b>один раз</b> и действует до ${date(r.expires)}.
          Сохранить её потом будет нельзя: в базе хранится только отпечаток.</p>
        <div class="inv-link"><input readonly value="${esc(link)}" id="inv-url" aria-label="Ссылка-приглашение"><button class="btn btn-primary" id="inv-copy">${icon("copy", 14)} Скопировать</button></div></div>`;
      const url = $("#inv-url", d);
      url.select();
      $("#inv-copy", d).onclick = async () => {
        try {
          await navigator.clipboard.writeText(link);
        } catch {
          url.select();
          document.execCommand("copy");
        }
        toast("Ссылка скопирована");
      };
      done();
    } catch (err) {
      const el = $(".form-error", f);
      if (!f.isConnected || !el) return;
      el.textContent = err.message;
      el.hidden = false;
    }
  };
}
