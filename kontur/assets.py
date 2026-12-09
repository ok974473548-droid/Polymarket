"""One stylesheet instead of nine (1.41, wave 4, П20).

The page used to load nine CSS files, each overriding the ones before it. Linked files cascade exactly as if their
text followed each other in that order, so the server glues them into one file in the same order, drops comments and
spare whitespace, and serves it from memory (ETag, gzip / zstd). The source files stay as they are for editing; the
bundle is rebuilt when any of them changes. KONTUR_CSS_BUNDLE=0 serves the nine files as before.

Cascade layers (@layer) were considered and rejected: the files carry 177 !important declarations, and between
layers !important works in the reverse order, so layering them would change how pages look.
"""

import base64
import hashlib
import os
import posixpath
import re
from pathlib import Path

from . import jsonx

LINK = re.compile(r'\s*<link rel="stylesheet" href="/static/css/([\w.-]+\.css)\?v=\{\{VERSION\}\}">')
_cache = {}


def enabled():
    return os.environ.get("KONTUR_CSS_BUNDLE", "1").strip() != "0"


def minify_css(text):
    """Comments and whitespace out; nothing that can change meaning (spaces inside values and selectors stay one)."""
    out, i, n = [], 0, len(text)
    while i < n:
        c = text[i]
        if c in "\"'":                                   # strings are copied as they are
            j = i + 1
            while j < n and text[j] != c:
                j += 2 if text[j] == "\\" else 1
            out.append(text[i:j + 1])
            i = j + 1
        elif text.startswith("/*", i):
            j = text.find("*/", i + 2)
            i = n if j < 0 else j + 2
        elif c.isspace():
            j = i
            while j < n and text[j].isspace():
                j += 1
            prev = out[-1][-1:] if out else ""
            nxt = text[j:j + 1]
            # a space is needed only between two things that would otherwise run together
            if prev and nxt and prev not in "{};,>" and nxt not in "{};,>!":
                out.append(" ")
            i = j
        else:
            if c == "}" and out and out[-1] == ";":      # the last ; of a block is not needed (outside strings only)
                out.pop()
            out.append(c)
            i += 1
    return "".join(out)


def stylesheets(index_html):
    """The CSS files linked by the page, in order."""
    return LINK.findall(index_html)


def bundle(static_dir):
    """(bytes, short hash, [file names]) of the glued, minified stylesheet; rebuilt when a source file changes."""
    static_dir = Path(static_dir)
    index = (static_dir / "index.html").read_text()
    files = stylesheets(index)
    key = tuple((f, (static_dir / "css" / f).stat().st_mtime_ns) for f in files)
    if _cache.get("key") == key:
        return _cache["value"]
    parts = [f"/* {f} */\n" + minify_css((static_dir / "css" / f).read_text()) for f in files]
    body = "\n".join(parts).encode()
    value = (body, hashlib.sha1(body).hexdigest()[:10], files)
    _cache.update(key=key, value=value)
    return value


def page_with_bundle(index_html, digest):
    """index.html with the nine links replaced by one."""
    links = list(LINK.finditer(index_html))
    if not links:
        return index_html
    first, last = links[0], links[-1]
    one = f'\n  <link rel="stylesheet" href="/static/css/bundle.css?v={digest}">'
    return index_html[:first.start()] + one + index_html[last.end():]


# ---------------------------------------------------------------- 1.56.2: JS modules without a request chain
#
# The page is plain ES modules. A browser learns about a module only after it has fetched the one that imports it,
# so the start of the site was a chain of round trips: app.js → core.js → nav/*.js → the page → chart.js. And every
# module was "no-cache", so even a repeat visit asked the server again, link by link.
#
# Now index.html carries an import map that gives every module a version by its content ("core.js" → "core.js?v=…",
# cached for a year, a changed file gets a new address), and <link rel="modulepreload"> for every module the start
# needs, so the browser asks for all of them at once.

IMPORT = re.compile(r"""(?:\bimport\s*(?:[\w*{}\s,$]+?\s*from\s*)?|\bexport\s+(?:\*(?:\s+as\s+\w+)?|\{[^}]*\})\s*from\s*)["'](\.{1,2}/[^"']+\.js)["']""")
DYNAMIC = re.compile(r"""\bimport\(\s*["'](\.{1,2}/[^"']+\.js)["']\s*\)""")
ENTRY = "/static/js/app.js"
_mods = {}


def _js_files(static_dir):
    root = Path(static_dir) / "js"
    return sorted(root.rglob("*.js"))


def modules(static_dir):
    """{"map": {url: versioned url}, "imports": {url: [static imports]}, "dynamic": {url: [...]}, "stamp": …}."""
    files = _js_files(static_dir)
    stamp = tuple((str(f), f.stat().st_mtime_ns) for f in files)
    hit = _mods.get(str(static_dir))
    if hit and hit["stamp"] == stamp:
        return hit
    base = Path(static_dir)
    out = {"map": {}, "imports": {}, "dynamic": {}, "stamp": stamp}
    for f in files:
        url = "/static/" + f.relative_to(base).as_posix()
        text = f.read_text()
        out["map"][url] = f"{url}?v={hashlib.sha1(text.encode()).hexdigest()[:10]}"
        folder = posixpath.dirname(url)
        out["imports"][url] = sorted({posixpath.normpath(posixpath.join(folder, s)) for s in IMPORT.findall(text)})
        out["dynamic"][url] = sorted({posixpath.normpath(posixpath.join(folder, s)) for s in DYNAMIC.findall(text)})
    out["digest"] = hashlib.sha1(repr(sorted(out["map"].values())).encode()).hexdigest()[:12]
    _mods[str(static_dir)] = out
    return out


def closure(mods, start):
    """Every module `start` needs before it runs (static imports, transitively), in a stable order."""
    seen, todo = [], [start]
    while todo:
        url = todo.pop(0)
        if url in seen or url not in mods["map"]:
            continue
        seen.append(url)
        todo.extend(mods["imports"].get(url, []))
    return seen


def import_map(mods):
    return jsonx.dumps_str({"imports": mods["map"]}, sort_keys=True)


def script_hash(text):
    """CSP source for an inline script (the import map is inline: browsers do not load external import maps)."""
    return "'sha256-" + base64.b64encode(hashlib.sha256(text.encode()).digest()).decode() + "'"


def page_with_modules(index_html, mods):
    """index.html with the import map, module preloads and a versioned entry point. Returns (html, csp hash)."""
    tag = '<script type="module" src="/static/js/app.js?v={{VERSION}}"></script>'
    if tag not in index_html:
        return index_html, None
    data = import_map(mods)
    preload = "".join(f'\n  <link rel="modulepreload" href="{mods["map"][u]}">' for u in closure(mods, ENTRY))
    head = f'  <script type="importmap">{data}</script>{preload}\n</head>'
    index_html = index_html.replace("</head>", head, 1)
    return index_html.replace(tag, f'<script type="module" src="{mods["map"][ENTRY]}"></script>'), script_hash(data)
