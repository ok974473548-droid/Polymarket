// Настройки (SettingsScreen): устройство (суммы, вибрация, пуши), безопасность (пароль), приложение, о программе.
// Ключей доступа нет: на iPhone вход по Face ID / Touch ID — через пароль, сохранённый в Связке ключей.
import { api, errorText } from "../lib/api.js";
import { esc, setMasked, isMasked } from "../lib/fmt.js";
import { sheet, tell, busy, on, haptic } from "../lib/ui.js";
import { icon } from "../lib/icons.js";
import { state } from "../lib/state.js";
import { BASE } from "../main.js";

const ios = /iPhone|iPad|iPod/.test(navigator.userAgent);
const standalone = () => matchMedia("(display-mode: standalone)").matches || navigator.standalone === true;
const pushSupported = () => "serviceWorker" in navigator && "PushManager" in window && "Notification" in window && isSecureContext;

async function pushState() {
  if (ios && !standalone()) return "install";
  if (!pushSupported()) return "unsupported";
  if (Notification.permission === "denied") return "denied";
  const reg = await navigator.serviceWorker.getRegistration();
  return (await reg?.pushManager.getSubscription()) ? "on" : "off";
}
function keyBytes(b64) {
  const s = atob(b64.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((b64.length + 3) % 4));
  return Uint8Array.from(s, (c) => c.charCodeAt(0));
}
async function setPush(want) {
  const reg = await navigator.serviceWorker.ready;
  const old = await reg.pushManager.getSubscription();
  if (!want) {
    if (old) { await api("/api/push/unsubscribe", { endpoint: old.endpoint }).catch(() => {}); await old.unsubscribe().catch(() => {}); }
    return "off";
  }
  if (Notification.permission !== "granted" && (await Notification.requestPermission()) !== "granted") return Notification.permission === "denied" ? "denied" : "off";
  const { key } = await api("/api/push/key");
  const sub = old || await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(key) });
  await api("/api/push/subscribe", { endpoint: sub.endpoint });
  return "on";
}
const PUSH_TEXT = { on: "включены", off: "выключены", denied: "запрещены в браузере", unsupported: "браузер не умеет", install: "сначала добавьте на экран «Домой»" };

const vibrOn = () => { try { return localStorage.getItem("nb:haptics") !== "0"; } catch { return true; } };

function row(ic, title, sub, right, attrs = "") {
  return `<div class="li set-row" ${attrs}><span class="mic">${icon(ic, 18)}</span><span class="main"><b>${title}</b>${sub ? `<small>${sub}</small>` : ""}</span>${right}</div>`;
}
const sw = (attr, onState) => `<button type="button" class="switch" role="switch" aria-checked="${onState}" ${attr}><span></span></button>`;

export default async function settings(ctx) {
  ctx.title("Настройки");
  const { el } = ctx;
  const u = state.user || {};
  let info = null;
  try { info = await api("/api/app-info"); } catch { /* без версии */ }
  if (!ctx.active()) return;
  el.innerHTML = `<h1 class="h1">Настройки</h1>
    <div class="tile who"><span class="avatar big-av">${esc((u.username || "?").slice(0, 1).toUpperCase())}</span>
      <span class="grow"><b>${esc(u.username || "")}</b><small>${u.is_admin ? "Администратор" : "Виртуальные счета"}</small></span>${u.is_admin ? `<span class="pill gold">Админ</span>` : ""}</div>

    <h2 class="set-h">Устройство</h2>
    <div class="tile"><div class="list">
      ${row("eye", "Скрыть суммы", "Деньги показываются звёздочками — удобно на людях", sw("data-mask", isMasked()))}
      ${"vibrate" in navigator ? row("phone", "Вибрация", "Короткий отклик на нажатия и удержание", sw("data-vibr", vibrOn())) : ""}
      ${row("bell", "Пуш-уведомления", `<span data-push-text>…</span>`, sw("data-push", false), "data-push-row")}
    </div></div>

    <h2 class="set-h">Безопасность</h2>
    <div class="tile"><div class="list">
      <button type="button" class="li set-row" data-pass><span class="mic">${icon("key", 18)}</span><span class="main"><b>Сменить пароль</b><small>Остальные устройства выйдут</small></span>${icon("next", 16)}</button>
      ${row("shield", ios ? "Вход по Face ID или Touch ID" : "Вход по отпечатку", ios
        ? "Сохраните пароль в Связке ключей iCloud при входе — Safari подставит его по лицу или пальцу"
        : "В приложении для Android — включается на экране входа; в браузере — через сохранённый пароль", "")}
    </div></div>

    <h2 class="set-h">Приложение</h2>
    <div class="tile"><div class="list">
      <a class="li set-row" href="/install"><span class="mic">${icon("download", 18)}</span><span class="main"><b>Установить на телефон</b><small>${standalone() ? "Уже открыто как приложение" : "iPhone — на экран «Домой», Android — APK"}</small></span>${icon("next", 16)}</a>
      ${u.is_admin ? `<a class="li set-row" href="${BASE}/admin"><span class="mic">${icon("people", 18)}</span><span class="main"><b>Пользователи и приглашения</b><small>Добавить человека, заблокировать, состояние сервиса</small></span>${icon("next", 16)}</a>` : ""}
      <a class="li set-row" href="/"><span class="mic">${icon("grid", 18)}</span><span class="main"><b>Полная версия сайта</b><small>Прежний интерфейс со всеми панелями</small></span>${icon("next", 16)}</a>
    </div></div>

    <p class="muted small center" style="margin-top:18px">Nebula · сервер ${esc(info?.version || "—")}${info?.apk_version ? ` · Android ${esc(info.apk_version)}` : ""}<br>Все сделки виртуальные: по живым ценам Polymarket, без настоящих денег.</p>`;

  const flip = (b, v) => b.setAttribute("aria-checked", String(v));
  on(el, "click", "[data-mask]", (e, b) => { setMasked(!isMasked()); flip(b, isMasked()); haptic(); tell(isMasked() ? "Суммы скрыты" : "Суммы снова видны"); });
  on(el, "click", "[data-vibr]", (e, b) => {
    const v = !vibrOn();
    try { localStorage.setItem("nb:haptics", v ? "1" : "0"); } catch { /* ignore */ }
    flip(b, v); haptic(20);
  });

  const pushBtn = el.querySelector("[data-push]"), pushText = el.querySelector("[data-push-text]");
  const showPush = (st) => { pushText.textContent = PUSH_TEXT[st] || st; flip(pushBtn, st === "on"); pushBtn.disabled = !["on", "off"].includes(st); };
  pushState().then(showPush).catch(() => showPush("unsupported"));
  on(el, "click", "[data-push]", async (e, b) => {
    b.disabled = true;
    try { const st = await setPush(b.getAttribute("aria-checked") !== "true"); showPush(st); tell(st === "on" ? "Пуши включены" : st === "denied" ? "Браузер запретил уведомления — разрешите их в настройках сайта" : "Пуши выключены"); }
    catch (x) { b.disabled = false; tell(errorText(x)); }
  });

  on(el, "click", "[data-pass]", () => {
    const s = sheet("Сменить пароль", `<form class="stack" data-f autocomplete="on">
        <input type="text" name="username" autocomplete="username" value="${esc(u.username || "")}" hidden>
        <label class="field"><span>Текущий пароль</span><input class="input" type="password" name="current" autocomplete="current-password" required></label>
        <label class="field"><span>Новый пароль</span><input class="input" type="password" name="password" autocomplete="new-password" minlength="8" required></label>
        <label class="field"><span>Ещё раз</span><input class="input" type="password" name="again" autocomplete="new-password" minlength="8" required></label>
        <div class="err-line small" hidden></div><button class="key wide" type="submit">Сохранить</button></form>`);
    const f = s.body.querySelector("[data-f]"), er = s.body.querySelector(".err-line");
    f.addEventListener("submit", async (ev) => {
      ev.preventDefault();
      er.hidden = true;
      if (f.password.value !== f.again.value) { er.textContent = "Пароли не совпадают"; er.hidden = false; return; }
      const r = busy(f.querySelector("[type=submit]"));
      try { await api("/api/auth/password", { current: f.current.value, password: f.password.value }); s.close(); tell("Пароль изменён. Другие устройства вышли."); }
      catch (x) { r(); er.textContent = errorText(x); er.hidden = false; }
    });
  });
}
