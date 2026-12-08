// 1.43: the app's settings in one place — sign-in (a fingerprint or face instead of the password), the app on this
// device (install, pushes, vibration, hidden sums, dense lists) and, for the administrator, the state of the service and
// the speed people see (moved here from «Пользователи»). The rows reuse the account menu's buttons and handlers.
import { $, ago, api, errorBox, esc, icon, pageScope, state, toast, usd } from "../core.js";
import { needLogin } from "../layout.js";
import { addPasskey, failText, lockOn, passkeysSupported, setLock } from "../passkey.js";
import { menuRows, paintPushState } from "../pwa.js";
import { hapticsOn, privacyOn } from "../ui-nav.js";

const inApp = () => /KonturAndroid\//.test(navigator.userAgent);
const state_ = (on) => `<em class="acc-on">${on ? "вкл" : "выкл"}</em>`;

export async function settingsPage(main) {
  const scope = pageScope(main);
  if (!state.user) return needLogin(main, "Настройки", "Войдите, чтобы настроить вход и приложение.");
  const admin = !!state.user.is_admin;
  main.innerHTML = `<div class="page-head"><h1>${icon("sliders", 20)} Настройки</h1><p class="muted">Вход, приложение на этом устройстве${admin ? " и состояние сервиса" : ""}.</p></div>
    <div class="set-grid">
      <section class="card set-card" aria-labelledby="set-login"><h3 id="set-login">${icon("key", 16)} Вход</h3>
        <div id="pk-box"><div class="sk-line"></div></div>
        <div class="set-list"><button data-password>${icon("key", 15)} <span>Сменить пароль</span>${icon("right", 13)}</button></div></section>
      <section class="card set-card" aria-labelledby="set-app"><h3 id="set-app">${icon("phone", 16)} Приложение на этом устройстве</h3>
        <div class="set-list">${menuRows()}
          <button data-density>${icon("menu", 15)} <span>Плотные списки</span>${state_(document.documentElement.dataset.density === "dense")}</button></div></section>
      ${admin ? `<section class="card set-card set-wide" aria-labelledby="set-svc"><div class="card-head"><h3 id="set-svc">${icon("shield", 16)} Состояние сервиса</h3>
          <button class="btn btn-sm" id="svc-money">${icon("check", 14)} Проверить деньги</button></div><div id="svc-box"><div class="sk-block"></div></div></section>
        <section class="card set-card set-wide" aria-labelledby="set-rum"><h3 id="set-rum">${icon("chart", 16)} Скорость у людей за 7 дней</h3>
          <p class="muted small">75-й процентиль: три из четырёх открытий были не медленнее. Цели: ответ на нажатие (INP) до 200 мс, первая страница (LCP) до 2,5 с, переход до 1 с, сдвиг вёрстки (CLS) до 0,1.</p>
          <div id="rum-box"><div class="sk-block"></div></div></section>
        <section class="card set-card set-wide" aria-labelledby="set-mm"><h3 id="set-mm">${icon("chart", 16)} Тень: свои заявки</h3>
          <p class="muted small">Без денег. По записанным стаканам 20 оживлённых рынков: заявка на покупку стоит по лучшему биду, купленное продаётся по лучшему аску; очередь перед нами учитывается. «Сдвиг за минуту» — куда ушла цена через минуту после исполнения: минус значит, что нам продавали перед падением.</p>
          <div id="mm-box"><div class="sk-block"></div></div></section>
        <section class="card set-card set-wide"><div class="set-list"><a href="/admin">${icon("users", 15)} <span>Пользователи и приглашения</span>${icon("right", 13)}</a></div></section>` : ""}
    </div>`;
  const hs = main.querySelector("[data-haptics-state]");
  if (hs) hs.textContent = hapticsOn() ? "вкл" : "выкл";
  const ps = main.querySelector("[data-privacy-state]");
  if (ps) ps.textContent = privacyOn() ? "вкл" : "выкл";
  void paintPushState(main);
  void passkeys(main, scope);
  if (admin) {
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
    await Promise.all([loadService(main), loadRum(main), loadShadow(main)]);
  }
}

// ------------------------------------------------------------------ sign-in with a fingerprint or face
async function passkeys(main, scope) {
  const box = $("#pk-box", main);
  if (!passkeysSupported()) {
    box.innerHTML = `<div class="set-note">${icon("info", 15)}<p><b>Вход по отпечатку здесь недоступен.</b> ${inApp()
      ? "Встроенный браузер этого Android-приложения не умеет ключи доступа. Откройте сайт в Chrome, войдите и добавьте ключ: дальше вход — отпечатком пальца. Можно установить сайт на главный экран (меню Chrome → «Установить приложение»)."
      : "Этот браузер не умеет ключи доступа. Подойдут Chrome, Safari, Edge или Firefox последних версий."}</p></div>`;
    return;
  }
  const paint = (keys) => {
    if (!scope.active()) return;
    box.innerHTML = `<p class="muted small">Вход отпечатком пальца, лицом или PIN-кодом устройства — без пароля. Пароль продолжает работать.</p>
      ${keys.length ? `<div class="adm-list">${keys.map((k) => `<div class="adm-row"><div class="adm-main"><b>${esc(k.name)}</b>
        <small>добавлен ${ago(k.created)}${k.used ? " · вход " + ago(k.used) : ""}</small></div>
        <button class="btn btn-sm btn-danger-ghost" data-pk-del="${esc(k.id)}" aria-label="Удалить ключ ${esc(k.name)}">${icon("trash", 14)}</button></div>`).join("")}</div>` : ""}
      ${keys.length ? `<div class="set-list"><button type="button" id="pk-lock">${icon("key", 15)} <span>Отпечаток при открытии приложения</span><em class="acc-on">${lockOn() ? "вкл" : "выкл"}</em></button></div>
        <p class="muted small">${lockOn() ? "Приложение открывается только после отпечатка и снова просит его, если было свёрнуто дольше 5 минут." : "Приложение открывается сразу; отпечаток — только для входа вместо пароля."}</p>` : ""}
      <button class="btn ${keys.length ? "" : "btn-primary"} btn-block" id="pk-add">${icon("plus", 14)} ${keys.length ? "Добавить ещё одно устройство" : "Включить вход по отпечатку"}</button>`;
  };
  try { paint(await api("/api/passkeys", undefined, { signal: scope.signal })); }
  catch (e) { if (scope.active() && e.name !== "AbortError") box.innerHTML = errorBox(e, false); return; }
  box.addEventListener("click", async (e) => {
    const add = e.target.closest("#pk-add");
    const del = e.target.closest("[data-pk-del]");
    if (e.target.closest("#pk-lock")) {
      setLock(!lockOn());
      toast(lockOn() ? "Теперь приложение открывается по отпечатку" : "Приложение открывается без отпечатка");
      try { paint(await api("/api/passkeys")); } catch { /* the toggle is saved anyway */ }
      return;
    }
    if (add) {
      add.disabled = true;
      try { const r = await addPasskey(); setLock(true); paint(r.keys); toast("Готово: теперь приложение открывается по отпечатку"); }
      catch (err) { toast(failText(err), "bad"); add.disabled = false; }
    } else if (del) {
      del.disabled = true;
      try { const r = await api("/api/passkey/delete", { id: del.dataset.pkDel }); if (!r.keys.length) setLock(false); paint(r.keys); toast("Ключ удалён"); }
      catch (err) { toast(err.message, "bad"); del.disabled = false; }
    }
  });
}

// ------------------------------------------------------------------ 1.38: service state and speed (administrator)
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
        ${h.jobs.map((j) => `<tr class="${j.failing || j.overdue > 0 ? "is-bad" : ""}"><td data-tip="${esc(j.doc || "")}">${esc(j.job)}${j.overdue > 0 ? ' <span class="badge badge-red">отстаёт</span>' : ""}${j.doc ? `<small class="svc-doc">${esc(j.doc)}</small>` : ""}${j.failing ? `<small class="svc-err">${j.fails > 1 ? `${j.fails} раза подряд: ` : ""}${esc(j.failing)}</small>` : ""}</td><td>${j.every ? secs(j.every) : "—"}</td><td>${j.runs ?? 0}</td><td>${secs(j.avg)}</td><td>${secs(j.p95)}</td><td>${j.last_ok ? ago(j.last_ok) : "—"}</td><td>${j.next_due ? (j.next_due * 1000 <= Date.now() ? "сейчас" : "через " + secs(j.next_due - Date.now() / 1000)) : "—"}</td><td>${j.errors || 0}</td></tr>`).join("")}
      </tbody></table></div>
      ${h.failures?.length ? `<h4 class="svc-sub">Последние сбои</h4><div class="adm-list">${h.failures.slice(0, 8).map((f) => `<div class="adm-row"><div class="adm-main"><b>${esc(f.job)}: ${esc(f.error || f.result)}</b><small>${ago(f.at)} · ${secs(f.seconds)}</small></div></div>`).join("")}</div>` : ""}</details>`;
  } catch (e) {
    if (scope.active() && e.name !== "AbortError") box.innerHTML = errorBox(e, false);
  }
}

const RUM_NAMES = { inp: "Ответ на нажатие", lcp: "Первая страница", nav: "Переход", cls: "Сдвиг вёрстки", loaf: "Долгие кадры" };
const RUM_PAGES = { home: "Главная", traders: "Трейдеры", trader: "Трейдер", markets: "Рынки", event: "Событие", tags: "Теги", watchlist: "Избранное",
  search: "Поиск", "copy-trading": "Копирование", portfolio: "Портфель", autopilot: "Автопилот", api: "API", admin: "Пользователи", join: "Регистрация",
  settings: "Настройки", other: "Другое" };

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
      ${r.before?.length ? `<tr class="svc-before"><td>Неделей раньше</td>${metricsOrder.map((m) => cell(r.before, m, "mobile") + cell(r.before, m, "desktop")).join("")}</tr>` : ""}
      ${pages.map((p) => `<tr><td>${RUM_PAGES[p] || esc(p)}</td>${metricsOrder.map((m) => cell(r.pages.filter((x) => x.page === p), m, "mobile") + cell(r.pages.filter((x) => x.page === p), m, "desktop")).join("")}</tr>`).join("")}
      </tbody></table></div>`;
  } catch (e) {
    if (scope.active() && e.name !== "AbortError") box.innerHTML = errorBox(e, false);
  }
}

// ------------------------------------------------------------------ 1.53: shadow market making
const MM_NAMES = { join: "По лучшей цене", improve: "На шаг лучше при широком спреде", wide: "Только спред от 4¢", lean: "С разгрузкой запаса" };

async function loadShadow(main) {
  const scope = pageScope(main);
  const box = $("#mm-box", main);
  if (!box || !scope.active()) return;
  try {
    const r = await api("/api/admin/mm", undefined, { signal: scope.signal });
    if (!scope.active()) return;
    const live = r.markets.filter((m) => m.active);
    if (!r.variants.some((v) => v.days)) {
      box.innerHTML = `<p class="muted small">Стаканы записываются (рынков: ${live.length}). Первые итоги — через час-два, выводы — через 2–4 недели.</p>`;
      return;
    }
    const pct = (x) => (x == null ? "—" : `${x > 0 ? "+" : ""}${x.toFixed(2).replace(".", ",")}%`);
    const share = (x) => (x == null ? "—" : `${x > 0 ? "+" : ""}${(x * 100).toFixed(2).replace(".", ",")}%`);
    box.innerHTML = `<div class="table-wrap"><table class="table"><thead><tr><th>Вариант</th><th>Дней</th><th>в плюсе</th><th>Сделок</th><th>Оборот</th><th>Итог</th><th>на $100 оборота</th><th>Сдвиг за минуту</th><th>Держим</th></tr></thead><tbody>
      ${r.variants.map((v) => `<tr><td>${MM_NAMES[v.variant] || esc(v.variant)}</td><td>${v.days}</td><td>${v.days_up}</td><td>${v.fills}</td><td>${usd(v.traded)}</td>
        <td class="${v.pnl >= 0 ? "is-good" : "is-bad"}">${usd(v.pnl)}</td><td>${pct(v.per_100)}</td><td>${share(v.markout)}</td><td>${usd(v.held)}</td></tr>`).join("")}
      </tbody></table></div>
      <p class="muted small">Заявка — $${r.size_usd}, итог считается по середине стакана. Рынки: ${live.map((m) => esc(m.question)).slice(0, 6).join(" · ")}${live.length > 6 ? " и другие" : ""}.</p>`;
  } catch (e) {
    if (scope.active() && e.name !== "AbortError") box.innerHTML = errorBox(e, false);
  }
}
