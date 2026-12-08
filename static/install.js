// Страница-установщик (/install): узнаёт устройство и показывает свои шаги — iPhone: Safari → «Поделиться» →
// «На экран „Домой“»; Android: файл приложения (если он лежит на сервере) или установка из Chrome; компьютер — адрес.
import { icon } from "/static/app/lib/icons.js";

const ua = navigator.userAgent;
const ios = /iPhone|iPad|iPod/.test(ua) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
const android = /Android/.test(ua);
const otherIosBrowser = ios && /CriOS|FxiOS|EdgiOS|YaBrowser|OPiOS|GSA\//.test(ua);
const inApp = /FBAN|FBAV|Instagram|Telegram|Line\/|VKClient/.test(ua);
const standalone = matchMedia("(display-mode: standalone)").matches || navigator.standalone === true;
const iosVersion = (() => { const m = ua.match(/OS (\d+)_(\d+)/); return m ? +m[1] + +m[2] / 100 : 0; })();
const pane = document.getElementById("pane");
const appUrl = location.origin + "/app/";
let prompt = null, info = null, platform = ios ? "ios" : android ? "android" : "desktop";

addEventListener("beforeinstallprompt", (e) => { e.preventDefault(); prompt = e; draw(); });
addEventListener("appinstalled", () => { prompt = null; pane.innerHTML = installed("Готово: Nebula на главном экране."); });

const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
const mb = (n) => (n / 1048576).toFixed(1).replace(".", ",") + " МБ";

function installed(text) {
  return `<div class="tile done"><span class="ico">${icon("check", 22)}</span><div class="grow"><b>${esc(text)}</b>
    <div class="note">Откройте Nebula значком на экране и войдите своим именем и паролем.</div></div></div>`;
}

function addressBlock(lead) {
  return `<div class="tile stack"><b>${esc(lead)}</b>
    <div class="addr"><code class="well">${esc(appUrl)}</code><button type="button" class="key white small" data-copy>${icon("link", 16)}<span>Копировать</span></button></div></div>`;
}

function iosPane() {
  if (standalone) return installed("Nebula уже установлена на этом устройстве.");
  const parts = [];
  if (inApp) parts.push(`<div class="tile warn"><b>Откройте страницу в Safari</b><p class="note" style="margin-top:4px">Встроенный браузер этого приложения не умеет добавлять сайты на экран «Домой». Нажмите «…» или значок компаса и выберите «Открыть в Safari».</p></div>`);
  else if (otherIosBrowser && iosVersion && iosVersion < 16.4) parts.push(`<div class="tile warn"><b>Нужен Safari</b><p class="note" style="margin-top:4px">На iOS ${esc(String(Math.floor(iosVersion)))} добавить на экран «Домой» можно только из Safari. Скопируйте адрес и откройте его там.</p></div>`);
  parts.push(`<div class="tile stack"><ol class="steps">
    <li><div><b>Нажмите «Поделиться» <span class="ios-ic">${icon("iosShare", 18)}</span></b><span>${/iPad/.test(ua) || !/iPhone/.test(ua) && ios ? "На iPad кнопка вверху справа, рядом с адресом." : "Кнопка внизу экрана, посередине. Если панели не видно — коснитесь низа экрана."}</span></div></li>
    <li><div><b>Выберите «На экран „Домой“» <span class="ios-ic">${icon("addBox", 18)}</span></b><span>Пункт в списке действий — прокрутите его вниз, если не видно сразу.</span></div></li>
    <li><div><b>Нажмите «Добавить»</b><span>Значок Nebula появится на экране «Домой» рядом с другими приложениями.</span></div></li>
    <li><div><b>Откройте Nebula значком и войдите</b><span>Приложение откроется во весь экран, без адресной строки. Вход — тем же именем и паролем, что на сайте.</span></div></li>
  </ol></div>`);
  parts.push(`<div class="tile stack"><b>Уведомления на iPhone</b><p class="note">Работают на iOS 16.4 и новее, только у приложения с экрана «Домой»: откройте Nebula → меню → «Настройки» → «Уведомления на телефон» и разрешите.${iosVersion && iosVersion < 16.4 ? ` У вас iOS ${esc(String(iosVersion).replace(".", ","))} — обновите систему, чтобы получать уведомления.` : ""}</p></div>`);
  if (otherIosBrowser || inApp) parts.push(addressBlock("Адрес, чтобы открыть в Safari"));
  return parts.join("") + (!inApp && !otherIosBrowser ? `<div class="arrow-hint" aria-hidden="true">${icon("iosShare", 16)} Сначала «Поделиться» внизу</div>` : "");
}

function androidPane() {
  if (standalone) return installed("Nebula уже установлена на этом устройстве.");
  const parts = [];
  if (info?.apk) {
    parts.push(`<div class="tile hero stack"><span class="eyebrow" style="color:#7FD6E6">Рекомендуем</span>
      <b style="font:700 20px/1.25 var(--display)">Приложение для Android</b>
      <p style="margin:0;color:var(--hero-muted)">Родное приложение: виджет капитала, уведомления по темам, вход по отпечатку, работа без сети.${info.apk_version ? ` Версия ${esc(info.apk_version)}.` : ""}</p>
      <a class="key wide" href="/download/nebula.apk" download>${icon("download", 18)}<span>Скачать APK · ${mb(info.apk_size)}</span></a></div>
      <div class="tile stack"><ol class="steps">
        <li><div><b>Откройте скачанный файл</b><span>Из уведомления о загрузке или из папки «Загрузки».</span></div></li>
        <li><div><b>Разрешите установку</b><span>Телефон спросит разрешение устанавливать приложения из браузера — включите его для этого браузера.</span></div></li>
        <li><div><b>Нажмите «Установить» и войдите</b><span>Адрес сервера уже указан: ${esc(location.host)}.</span></div></li>
      </ol></div>`);
  }
  parts.push(`<div class="tile stack"><b>${info?.apk ? "Или из браузера — без файла" : "Установить из браузера"}</b>
    ${prompt ? `<p class="note">Nebula появится на главном экране и откроется без адресной строки.</p><button type="button" class="key wide" data-install>${icon("download", 18)}<span>Установить Nebula</span></button>`
      : `<ol class="steps">
        <li><div><b>Откройте меню Chrome ⋮</b><span>Три точки справа вверху.</span></div></li>
        <li><div><b>«Установить приложение» или «Добавить на главный экран»</b><span>В Samsung Internet — меню ≡ → «Добавить страницу на» → «Главный экран».</span></div></li>
        <li><div><b>Откройте Nebula значком и войдите</b><span>Уведомления включаются в «Настройках» внутри приложения.</span></div></li>
      </ol>`}</div>`);
  return parts.join("");
}

function desktopPane() {
  return `${addressBlock("Откройте этот адрес на телефоне")}
    <div class="tile stack"><b>На компьютере</b>
      ${prompt ? `<p class="note">Chrome и Edge умеют ставить Nebula отдельным окном.</p><button type="button" class="key wide" data-install>${icon("download", 18)}<span>Установить Nebula</span></button>`
        : `<p class="note">В Chrome и Edge — значок установки справа в адресной строке; в Safari на Mac — «Файл» → «Добавить в Dock».</p>`}</div>`;
}

function draw() {
  document.querySelectorAll("[data-pl]").forEach((b) => b.setAttribute("aria-selected", String(b.dataset.pl === platform)));
  pane.className = "stack";
  pane.innerHTML = platform === "ios" ? iosPane() : platform === "android" ? androidPane() : desktopPane();
}

pane.addEventListener("click", async (e) => {
  const copy = e.target.closest("[data-copy]");
  if (copy) {
    try { await navigator.clipboard.writeText(appUrl); copy.querySelector("span").textContent = "Скопировано"; }
    catch { getSelection()?.selectAllChildren(pane.querySelector("code")); }
    return;
  }
  if (e.target.closest("[data-install]") && prompt) {
    prompt.prompt();
    const r = await prompt.userChoice.catch(() => null);
    if (r?.outcome === "accepted") pane.innerHTML = installed("Готово: Nebula установлена.");
    prompt = null;
  }
});
document.querySelector(".tabs-pl").addEventListener("click", (e) => {
  const b = e.target.closest("[data-pl]");
  if (!b) return;
  platform = b.dataset.pl;
  draw();
});

draw();
fetch("/api/app-info", { cache: "no-store" }).then((r) => (r.ok ? r.json() : null)).then((d) => { info = d; draw(); }).catch(() => {});
if ("serviceWorker" in navigator) navigator.serviceWorker.register("/sw.js").catch(() => {});
