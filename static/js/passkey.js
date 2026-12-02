// 1.41 (П25): sign in with a passkey — a fingerprint, face or PIN of the phone or computer instead of the password.
// The server checks the signature (kontur/passkeys.py); the password keeps working.
import { api, date, esc, icon, modal, toast } from "./core.js";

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
