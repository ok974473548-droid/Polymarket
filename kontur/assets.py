"""One stylesheet instead of nine (1.41, wave 4, П20).

The page used to load nine CSS files, each overriding the ones before it. Linked files cascade exactly as if their
text followed each other in that order, so the server glues them into one file in the same order, drops comments and
spare whitespace, and serves it from memory (ETag, gzip / zstd). The source files stay as they are for editing; the
bundle is rebuilt when any of them changes. KONTUR_CSS_BUNDLE=0 serves the nine files as before.

Cascade layers (@layer) were considered and rejected: the files carry 177 !important declarations, and between
layers !important works in the reverse order, so layering them would change how pages look.
"""

import hashlib
import os
import re
from pathlib import Path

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
