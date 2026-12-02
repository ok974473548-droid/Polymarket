// Update data in place. Keeping the actual nodes preserves scroll containers,
// focus and listeners; a background quote must never rebuild the whole page.
const keyOf = (node) => node.nodeType === 1
  ? node.id || node.getAttribute("data-key") || ""
  : "";
// Decorations added by the interface itself (the sliding highlight of a switch) are not page data: keep them.
const own = (node) => node?.nodeType === 1 && node.hasAttribute("data-ui-own");
const skip = (node) => { while (own(node)) node = node.nextSibling; return node; };
// 1.42: a loading placeholder is never turned into content — it is replaced, so the browser sees new content, not a
// placeholder that moved and changed size (it counted as a layout shift on every first page).
const placeholder = (node) => node.nodeType === 1 && /(^|\s)sk-/.test(node.getAttribute("class") || "");
const compatible = (a, b) => a && a.nodeType === b.nodeType && a.nodeName === b.nodeName && keyOf(a) === keyOf(b)
  && placeholder(a) === placeholder(b);

export function patchHTML(host, html, { preserve = [] } = {}) {
  if (!host) return;
  const focused = host.contains(host.ownerDocument.activeElement) ? host.ownerDocument.activeElement : null;
  const template = host.ownerDocument.createElement("template");
  template.innerHTML = html;
  const keep = new Set(preserve.flatMap((selector) => [...host.querySelectorAll(selector)]));

  function patch(oldNode, newNode) {
    if (oldNode.nodeType !== 1) {
      if (oldNode.nodeValue !== newNode.nodeValue) oldNode.nodeValue = newNode.nodeValue;
      return;
    }
    if (keep.has(oldNode)) return;
    const editing = oldNode === oldNode.ownerDocument.activeElement;
    for (const attr of [...oldNode.attributes]) {
      if (!newNode.hasAttribute(attr.name) && !(editing && ["value", "checked"].includes(attr.name))) oldNode.removeAttribute(attr.name);
    }
    for (const attr of newNode.attributes) {
      if (editing && ["value", "checked"].includes(attr.name)) continue;
      if (oldNode.getAttribute(attr.name) !== attr.value) oldNode.setAttribute(attr.name, attr.value);
    }
    // Form values belong to the user. Page controllers explicitly update controls
    // only when loading a new route or applying an acknowledged action.
    if (["INPUT", "TEXTAREA", "SELECT", "CANVAS"].includes(oldNode.nodeName) || oldNode.isContentEditable) return;
    // A rolling number draws its own digits from data-roll (ui-motion.js); the plain text is only the first render.
    if (oldNode.hasAttribute("data-roll") && oldNode.querySelector(":scope > [data-ui-own]")) return;
    children(oldNode, newNode);
  }

  function children(parent, source) {
    const keyed = new Map([...parent.childNodes].filter(keyOf).map((node) => [keyOf(node), node]));
    let cursor = skip(parent.firstChild);
    for (const next of [...source.childNodes]) {
      const key = keyOf(next);
      let current = key ? keyed.get(key) : cursor;
      if (key) keyed.delete(key);
      if (!compatible(current, next)) {
        const wasPlaceholder = !!current && placeholder(current) && next.nodeType === 1 && !placeholder(next);
        current = next.cloneNode(true);
        // 1.48 (Д7): content that takes a loading placeholder's place fades in instead of popping
        if (wasPlaceholder) {
          const el = current;
          el.classList.add("nb-appear");
          const off = (e) => { if (e.target !== el) return; el.classList.remove("nb-appear"); el.removeEventListener("animationend", off); };
          el.addEventListener("animationend", off);
        }
        parent.insertBefore(current, cursor);
      } else {
        if (current !== cursor) parent.insertBefore(current, cursor);
        patch(current, next);
      }
      cursor = skip(current.nextSibling);
    }
    while (cursor) {
      const next = skip(cursor.nextSibling);
      cursor.remove();
      cursor = next;
    }
  }
  children(host, template.content);
  if (focused?.isConnected && focused !== host.ownerDocument.activeElement && host.ownerDocument.activeElement === host.ownerDocument.body) {
    focused.focus({ preventScroll: true });
  }
}

export function setText(host, selector, value) {
  const node = host.querySelector(selector);
  if (node && node.textContent !== String(value)) node.textContent = value;
}

export function setMoneyTone(node, value) {
  if (!node) return;
  node.classList.toggle("up", value >= 0);
  node.classList.toggle("down", value < 0);
}
