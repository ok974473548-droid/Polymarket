// 1.36 (UI Lab 6, M1): Nebula on the home screen and pushes to the phone.
// The browser's own install offer is kept and shown only from the account menu, after a tap; the permission for
// pushes is asked only when the person switches them on — never on page load.
import { api, go, icon, modal, toast } from "./core.js";

let deferred = null;
const ios = /iPhone|iPad|iPod/.test(navigator.userAgent);

export function standalone() {
  return matchMedia("(display-mode: standalone)").matches || navigator.standalone === true;
}
/** Whether the menu should offer «Установить приложение». */
export function canInstall() {
  return !standalone() && (!!deferred || ios);
}

export function startPwa() {
  if (!("serviceWorker" in navigator) || !isSecureContext) return;
  addEventListener("beforeinstallprompt", (e) => { e.preventDefault(); deferred = e; });
  addEventListener("appinstalled", () => { deferred = null; toast("Nebula на главном экране", "good"); });
  navigator.serviceWorker.register("/sw.js").catch(() => {});
  // a tap on a push while the site is open: move there without reloading
  navigator.serviceWorker.addEventListener("message", (e) => {
    const to = e.data?.nav ? new URL(e.data.nav, location.origin) : null;
    if (to && to.origin === location.origin) go(to.pathname + to.search);
  });
}

export async function installApp() {
  if (deferred) {
    deferred.prompt();
    const { outcome } = await deferred.userChoice.catch(() => ({}));
    deferred = null;
    if (outcome === "accepted") toast("Устанавливаем Nebula…", "good");
    return;
  }
  modal("Nebula на главный экран", `<ol class="pwa-steps">
      <li>Нажмите <b>«Поделиться»</b> внизу Safari <span aria-hidden="true">⎋</span></li>
      <li>Выберите <b>«На экран „Домой“»</b></li>
      <li>Откройте Nebula с главного экрана — так приходят и пуш-уведомления</li></ol>`);
}

// ------------------------------------------------------------------ pushes
export function pushSupported() {
  return "serviceWorker" in navigator && "PushManager" in window && "Notification" in window && isSecureContext;
}
/** "on" | "off" | "denied" | "unsupported" | "install" (iPhone: pushes only from the home screen app). */
export async function pushState() {
  if (ios && !standalone()) return "install";
  if (!pushSupported()) return "unsupported";
  if (Notification.permission === "denied") return "denied";
  const reg = await navigator.serviceWorker.getRegistration();
  const sub = await reg?.pushManager.getSubscription();
  return sub ? "on" : "off";
}

function keyBytes(b64) {
  const s = atob(b64.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((b64.length + 3) % 4));
  return Uint8Array.from(s, (c) => c.charCodeAt(0));
}

export async function setPush(on) {
  const reg = await navigator.serviceWorker.ready;
  const old = await reg.pushManager.getSubscription();
  if (!on) {
    if (old) {
      await api("/api/push/unsubscribe", { endpoint: old.endpoint }).catch(() => {});
      await old.unsubscribe().catch(() => {});
    }
    return "off";
  }
  if (Notification.permission !== "granted" && (await Notification.requestPermission()) !== "granted") return Notification.permission === "denied" ? "denied" : "off";
  const { key } = await api("/api/push/key");
  const sub = old || await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(key) });
  await api("/api/push/subscribe", { endpoint: sub.endpoint });
  return "on";
}

/** The account menu rows of the phone: install, pushes, vibration. */
export function menuRows() {
  const coarse = matchMedia("(pointer: coarse)").matches;
  return `${canInstall() ? `<button data-install>${icon("phone", 15)} <span>Установить приложение</span></button>` : ""}
    ${pushSupported() || ios ? `<button data-push>${icon("bell", 15)} <span>Пуши на телефон</span><em class="acc-on" data-push-state>…</em></button>` : ""}
    <button data-privacy>${icon("eyeoff", 15)} <span>Скрыть суммы</span><em class="acc-on" data-privacy-state></em></button>
    ${coarse && navigator.vibrate ? `<button data-haptics>${icon("wave", 15)} <span>Вибрация</span><em class="acc-on" data-haptics-state></em></button>` : ""}`;
}

const STATE_TEXT = { on: "вкл", off: "выкл", denied: "запрещены", unsupported: "нет", install: "из приложения" };
export async function paintPushState(root = document) {
  const el = root.querySelector("[data-push-state]");
  if (el) el.textContent = STATE_TEXT[await pushState().catch(() => "unsupported")] || "выкл";
}

export async function togglePush(btn) {
  const cur = await pushState();
  if (cur === "install") return installApp();
  if (cur === "unsupported") return toast("Этот браузер не умеет пуш-уведомления", "bad");
  if (cur === "denied") return toast("Уведомления запрещены в настройках браузера для этого сайта — разрешите их там", "bad");
  try {
    const next = await setPush(cur !== "on");
    if (next === "on") toast("Пуши включены: копии и решения автопилота придут на телефон", "good");
    if (next === "denied") toast("Браузер запретил уведомления", "bad");
  } catch (e) {
    toast(e.message || "Не получилось включить пуши", "bad");
  }
  paintPushState(btn.closest(".menu") || document);
}
