// 1.41 (П25): sign in with a passkey — a fingerprint, face or PIN of the phone or computer instead of the password.
// The server checks the signature (kontur/passkeys.py); the password keeps working.
import { api, date, esc, icon, modal, state, toast } from "./core.js";

const bytes = (b64u) => Uint8Array.from(atob(b64u.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
const b64u = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

export const passkeysSupported = () => typeof window !== "undefined" && !!window.PublicKeyCredential && !!navigator.credentials;

export async function addPasskey(name = "") {
  const o = await api("/api/passkey/register/options", {});
  const cred = await navigator.credentials.create({ publicKey: {
    ...o, challenge: bytes(o.challenge), user: { ...o.user, id: bytes(o.user.id) },
    excludeCredentials: o.excludeCredentials.map((c) => ({ ...c, id: bytes(c.id) })) } });
  return api("/api/passkey/register", { name: name || guessName(), clientDataJSON: b64u(cred.response.clientDataJSON),
    attestationObject: b64u(cred.response.attestationObject) });
}

export async function signInWithPasskey() {
  const o = await api("/api/passkey/login/options", {});
  const cred = await navigator.credentials.get({ publicKey: { ...o, challenge: bytes(o.challenge) } });
  return api("/api/passkey/login", { id: cred.id, clientDataJSON: b64u(cred.response.clientDataJSON),
    authenticatorData: b64u(cred.response.authenticatorData), signature: b64u(cred.response.signature) });
}

function guessName() {
  const ua = navigator.userAgent;
  return /Android/.test(ua) ? "Android" : /iPhone|iPad/.test(ua) ? "iPhone" : /Mac/.test(ua) ? "Mac" : /Windows/.test(ua) ? "Windows" : "Ключ доступа";
}

const failText = (e) => (e?.name === "NotAllowedError" ? "Отменено" : e?.message || "Не получилось");

/** The «Ключи доступа» dialog of the account menu: list, add, remove. */
export async function passkeysDialog() {
  const d = modal("Ключи доступа", `<p class="muted">Вход отпечатком пальца, лицом или PIN-кодом телефона или компьютера — без пароля.
    Пароль продолжает работать.</p><div id="pk-list"><div class="sk-line"></div></div>
    <button class="btn btn-primary btn-block" id="pk-add">${icon("plus", 14)} Добавить ключ этого устройства</button>`);
  const list = d.querySelector("#pk-list");
  const paint = (keys) => {
    list.innerHTML = keys.length ? `<div class="adm-list">${keys.map((k) => `<div class="adm-row"><div class="adm-main"><b>${esc(k.name)}</b>
      <small>добавлен ${date(k.created)}${k.used ? " · вход " + date(k.used) : ""}</small></div>
      <button class="btn btn-sm btn-danger-ghost" data-pk-del="${esc(k.id)}">${icon("trash", 14)}</button></div>`).join("")}</div>`
      : `<p class="muted small">Ключей пока нет.</p>`;
  };
  try { paint(await api("/api/passkeys")); } catch (e) { list.textContent = e.message; }
  d.querySelector("#pk-add").onclick = async (e) => {
    e.currentTarget.disabled = true;
    try { paint((await addPasskey()).keys); toast("Ключ добавлен: теперь можно входить без пароля"); }
    catch (err) { toast(failText(err), "bad"); }
    finally { e.target.disabled = false; }
  };
  list.onclick = async (e) => {
    const b = e.target.closest("[data-pk-del]");
    if (!b) return;
    try { paint((await api("/api/passkey/delete", { id: b.dataset.pkDel })).keys); toast("Ключ удалён"); }
    catch (err) { toast(err.message, "bad"); }
  };
}

export { failText };

// ------------------------------------------------------------------ 1.46: the app opens only after the fingerprint
// On a device where sign-in by fingerprint is switched on, the app shows nothing but this screen until the device
// confirms the person (the same passkey ceremony as signing in: the server checks the signature and opens a fresh
// session). It comes back after the app was in the background for more than five minutes. «Настройки» switch it off.
const LOCK_KEY = "nb:lock", LOCK_AFTER = 5 * 60 * 1000;
export const lockOn = () => { try { return localStorage.getItem(LOCK_KEY) === "on"; } catch { return false; } };
export function setLock(on) { try { localStorage.setItem(LOCK_KEY, on ? "on" : "off"); } catch { /* private mode */ } }
// 2.0 (native Android app): the app locks itself with the phone's own fingerprint prompt — the page inside does not
export const inNativeApp = () => /NebulaNative\//.test(navigator.userAgent);
export const lockNeeded = () => !!state.user && lockOn() && passkeysSupported() && !inNativeApp();
/** First start after 1.46 on a device where the person already has keys: the lock comes on by itself (they asked for
 *  the fingerprint). A choice made in «Настройки» — on or off — is kept. */
export async function lockFirstRun() {
  let set = true;
  try { set = localStorage.getItem(LOCK_KEY) != null; } catch { /* private mode: nothing to remember */ }
  if (set || !state.user || !passkeysSupported()) return;
  try { if ((await api("/api/passkeys")).length) setLock(true); } catch { /* offline: next time */ }
}

let gate = null;
/** Shows the lock screen; the promise settles once the person confirmed with the fingerprint. */
export function lockScreen() {
  if (gate) return gate.promise;
  const box = document.createElement("div");
  box.className = "nb-lock";
  box.setAttribute("role", "dialog");
  box.setAttribute("aria-modal", "true");
  box.setAttribute("aria-label", "Приложение заблокировано");
  box.innerHTML = `<div class="nbl-in"><span class="nbl-mark">${icon("logo", 34)}</span><h2>Nebula</h2>
    <p class="muted">Приложите палец или посмотрите в камеру, чтобы открыть приложение.</p>
    <button type="button" class="btn btn-primary btn-block" data-unlock>${icon("key", 16)} Открыть по отпечатку</button>
    <p class="nbl-err" role="alert" hidden></p>
    <button type="button" class="link-btn" data-lock-password>Войти паролем</button></div>`;
  document.body.append(box);
  document.documentElement.classList.add("locked");
  let resolve;
  gate = { promise: new Promise((r) => { resolve = r; }) };
  const err = box.querySelector(".nbl-err"), btn = box.querySelector("[data-unlock]");
  const tryIt = async () => {
    btn.disabled = true;
    err.hidden = true;
    try {
      await signInWithPasskey();
      box.remove();
      document.documentElement.classList.remove("locked");
      gate = null;
      resolve(true);
    } catch (e) {
      err.textContent = failText(e) === "Отменено" ? "Отменено — нажмите кнопку, чтобы попробовать ещё раз" : failText(e);
      err.hidden = false;
      btn.disabled = false;
      btn.focus();
    }
  };
  btn.onclick = tryIt;
  // the password way out: the session ends and the sign-in form opens on a fresh start
  box.querySelector("[data-lock-password]").onclick = async () => {
    try { await api("/api/auth/logout", {}); } catch { /* signed out anyway on reload */ }
    setLock(false);
    location.replace("/");
  };
  tryIt();   // the system prompt opens at once; if the browser wants a tap first, the button is there
  return gate.promise;
}

/** Locks again after the app has been in the background for a while. */
export function watchLock(onUnlocked) {
  let hiddenAt = 0;
  document.addEventListener("visibilitychange", () => {
    if (document.hidden) { hiddenAt = Date.now(); return; }
    if (hiddenAt && Date.now() - hiddenAt > LOCK_AFTER && lockNeeded()) lockScreen().then(onUnlocked);
  });
}
