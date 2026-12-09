"""Web security headers and Content Security Policy reports (1.38).

The policy allows only this site's own scripts, styles, images (market pictures come through /img), fonts and
connections, plus the two embedded stream players. By default it is sent as Content-Security-Policy-Report-Only:
browsers block nothing and report what they would have blocked to /api/csp-report. KONTUR_CSP=enforce turns it on.
"""

import os
import time
from urllib.parse import urlsplit

from . import jsonx
from . import db as store

FRAMES = ("https://player.kick.com", "https://www.youtube-nocookie.com")
POLICY = "; ".join([
    "default-src 'self'",
    "script-src 'self'",
    "style-src 'self' 'unsafe-inline'",      # style="" attributes in rendered markup; no script runs from them
    "img-src 'self' data: blob:",
    "font-src 'self'",
    "connect-src 'self'",
    "worker-src 'self'",
    "manifest-src 'self'",
    "media-src 'self'",
    "frame-src " + " ".join(FRAMES),
    "object-src 'none'",
    "base-uri 'none'",
    "form-action 'self'",
    "frame-ancestors 'none'",
    "report-uri /api/csp-report",
    "report-to csp",
])
SCRIPT_HASHES = []   # 1.56.2: the inline import map of index.html (kontur/assets.py), set when the page is built
MAX_REPORT_ROWS = 300
HSTS = "max-age=31536000"


def mode():
    return "enforce" if os.environ.get("KONTUR_CSP", "").strip().lower() == "enforce" else "report"


def https(headers):
    """The request reached the site over HTTPS (Railway terminates TLS and says so in X-Forwarded-Proto)."""
    return (headers.get("X-Forwarded-Proto") or "").split(",")[0].strip().lower() == "https"


def page_headers(headers):
    """Extra headers for an HTML document."""
    name = "Content-Security-Policy" if mode() == "enforce" else "Content-Security-Policy-Report-Only"
    policy = POLICY.replace("script-src 'self'", " ".join(["script-src 'self'", *SCRIPT_HASHES]), 1)
    out = [(name, policy), ("Reporting-Endpoints", 'csp="/api/csp-report"'),
           ("Cross-Origin-Opener-Policy", "same-origin"),
           ("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=(), usb=()")]
    return out


def common_headers(headers):
    """Headers for every response."""
    return [("Strict-Transport-Security", HSTS)] if https(headers) else []


def cookie_flags(headers):
    return "; HttpOnly; SameSite=Lax" + ("; Secure" if https(headers) else "")


def _short(uri):
    """Blocked address without its path and query: enough to see what was blocked, without personal data."""
    uri = str(uri or "")
    if uri in ("inline", "eval", "data", "blob", "wasm-eval", "trusted-types-policy") or ":" not in uri:
        return uri[:40]
    p = urlsplit(uri)
    return f"{p.scheme}://{p.netloc}"[:120] if p.netloc else p.scheme[:40]


def parse_reports(raw):
    """Reports from both formats: the old `{"csp-report": {...}}` and the Reporting API list."""
    try:
        data = jsonx.loads(raw or b"null")
    except ValueError:
        return []
    items = data if isinstance(data, list) else [data]
    out = []
    for it in items[:20]:
        if not isinstance(it, dict):
            continue
        body = it.get("csp-report") or (it.get("body") if it.get("type") == "csp-violation" else None)
        if not isinstance(body, dict):
            continue
        directive = body.get("effective-directive") or body.get("effectiveDirective") or body.get("violated-directive") or ""
        blocked = body.get("blocked-uri") or body.get("blockedURL") or ""
        source = body.get("source-file") or body.get("sourceFile") or ""
        out.append((str(directive).split(" ")[0][:40], _short(blocked), urlsplit(str(source)).path[:120]))
    return out


def store_reports(db, raw):
    """Count each distinct violation; keep at most MAX_REPORT_ROWS of them."""
    now = time.time()
    rows = parse_reports(raw)
    for directive, blocked, source in rows:
        db.execute("""INSERT INTO csp_reports(directive, blocked, source, count, first, last) VALUES(?,?,?,1,?,?)
                      ON CONFLICT(directive, blocked, source) DO UPDATE SET count=count+1, last=excluded.last""",
                   (directive, blocked, source, now, now))
    if rows:
        db.execute("""DELETE FROM csp_reports WHERE rowid NOT IN
                      (SELECT rowid FROM csp_reports ORDER BY last DESC LIMIT ?)""", (MAX_REPORT_ROWS,))
    return len(rows)


def reports(db):
    return {"mode": mode(), "policy": POLICY,
            "rows": store.rows(db.execute("SELECT * FROM csp_reports ORDER BY last DESC LIMIT 100"))}
