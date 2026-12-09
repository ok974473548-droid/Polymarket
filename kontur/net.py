"""Shared HTTPS client (1.54: urllib3): persistent connections, gzip, proxies, byte accounting.

Connection pools per host, keep-alive, TLS and the HTTPS proxy tunnel are urllib3's (until 1.53 they were
hand-written on http.client). This module keeps what is ours: answers are asked gzip-compressed and inflated here
under a hard size budget (wire and plain separately), bytes are counted per route for the admin panel, and the
system proxy settings (HTTPS_PROXY / NO_PROXY or the OS settings, as urllib reads them) still apply.
"""

import base64
import re
import ssl
import threading
import zlib
from urllib.parse import unquote, urlsplit
from urllib.request import getproxies, proxy_bypass

import urllib3
from urllib3.exceptions import HTTPError as Urllib3Error

from . import jsonx

IDLE_PER_HOST = 16          # idle connections kept per host
_ctx = ssl.create_default_context()
_lock = threading.Lock()
_managers = {}              # proxy url or "" -> PoolManager / ProxyManager
STATS = {"requests": 0, "reused": 0, "opened": 0, "bytes": 0, "bytes_plain": 0}
ROUTES = {}                 # "host/route" -> [requests, bytes on the wire, bytes after decompression]
_ID = re.compile(r"/(0x[0-9a-fA-F]{8,}|[0-9]{6,}|[^/]*-[^/]*-[^/]*|[^/]{40,})")
# one retry for a connection that broke before an answer (a reused keep-alive the server had closed);
# redirects are not followed and HTTP statuses are returned as they are
RETRY = urllib3.Retry(total=1, redirect=False, status=0, raise_on_redirect=False, raise_on_status=False)


def top_routes(n=12):
    """Heaviest endpoints by bytes on the wire: [route, requests, wire bytes, plain bytes]."""
    with _lock:
        items = sorted(ROUTES.items(), key=lambda kv: -kv[1][1])[:n]
    return [[k, *v] for k, v in items]


def route_of(host, path):
    """Short name of an endpoint for traffic statistics: ids and slugs are collapsed."""
    short = host.split(".")[0].replace("-api", "")
    return short + _ID.sub("/*", path.split("?", 1)[0])


class NetError(OSError):
    """Network failure (no answer, broken connection, timeout)."""


class ResponseTooLarge(NetError):
    """A source exceeded the wire or decompressed response budget."""

    def __init__(self):
        super().__init__("Слишком большой ответ источника")


def proxy_for(host):
    """(proxy_host, proxy_port, auth_header or None) for an HTTPS host, or None for a direct connection."""
    try:
        if proxy_bypass(host):
            return None
    except OSError:
        pass
    proxy = getproxies().get("https")
    if not proxy:
        return None
    p = urlsplit(proxy if "://" in proxy else "http://" + proxy)
    auth = None
    if p.username:
        token = base64.b64encode(f"{unquote(p.username)}:{unquote(p.password or '')}".encode()).decode()
        auth = "Basic " + token
    return p.hostname, p.port or 80, auth


def _manager(host):
    proxy = proxy_for(host)
    key = f"{proxy[0]}:{proxy[1]}" if proxy else ""
    with _lock:
        m = _managers.get(key)
        if m is None:
            if proxy:
                m = urllib3.ProxyManager(f"http://{key}", proxy_headers={"Proxy-Authorization": proxy[2]} if proxy[2] else None,
                                         maxsize=IDLE_PER_HOST, ssl_context=_ctx)
            else:
                m = urllib3.PoolManager(maxsize=IDLE_PER_HOST, ssl_context=_ctx)
            _managers[key] = m
    return m


def _pool(url):
    """The connection pool of url's host (through the proxy when one applies)."""
    return _manager(urlsplit(url).hostname).connection_from_url(url)


def close_all():
    with _lock:
        for m in _managers.values():
            m.clear()
        _managers.clear()


def _inflate(body, encoding, limit):
    if encoding == "gzip":
        d = zlib.decompressobj(16 + zlib.MAX_WBITS)
    elif encoding == "deflate":
        d = zlib.decompressobj()
    else:
        return body
    try:
        out = d.decompress(body, limit + 1)
    except zlib.error as exc:
        raise NetError("Повреждённый сжатый ответ") from exc
    return out


def get(url, *, headers=None, timeout=15, limit=16 * 1024 * 1024):
    """GET over a pooled HTTPS connection. Returns (status, headers, body) with the body decompressed.

    A connection that broke before the answer is retried once (urllib3 Retry).
    """
    return request("GET", url, headers=headers, timeout=timeout, limit=limit)


def post_json(url, payload, *, headers=None, timeout=15, limit=16 * 1024 * 1024):
    """POST a JSON body (read-only queries such as batch prices) over the same pooled connections."""
    body = jsonx.dumps(payload)
    return request("POST", url, body=body, headers={"Content-Type": "application/json", **(headers or {})},
                   timeout=timeout, limit=limit)


def request(method, url, *, body=None, headers=None, timeout=15, limit=16 * 1024 * 1024):
    u = urlsplit(url)
    if u.scheme != "https":
        raise ValueError("Поддерживается только https")
    path = (u.path or "/") + ("?" + u.query if u.query else "")
    hdrs = {"Accept-Encoding": "gzip", **(headers or {})}
    pool = _pool(url)
    opened = getattr(pool, "num_connections", 0)
    resp = None
    try:
        resp = pool.urlopen(method, path, body=body, headers=hdrs, retries=RETRY, redirect=False,
                            timeout=urllib3.Timeout(connect=timeout, read=timeout), preload_content=False,
                            decode_content=False, assert_same_host=False)
        declared = resp.headers.get("Content-Length")
        if declared and declared.isdigit() and int(declared) > limit:
            resp.close()
            raise ResponseTooLarge()
        # A chunked response needs the same hard cap as one with Content-Length.
        raw = resp.read(limit + 1, decode_content=False)
        if len(raw) > limit:
            resp.close()
            raise ResponseTooLarge()
        resp.release_conn()
    except ResponseTooLarge:
        raise
    except (Urllib3Error, OSError) as exc:
        if resp is not None:
            resp.close()
        raise NetError(str(exc) or "Источник недоступен") from exc
    new = max(0, getattr(pool, "num_connections", 0) - opened) if isinstance(getattr(pool, "num_connections", None), int) else 0
    plain = _inflate(raw, resp.headers.get("Content-Encoding"), limit)
    with _lock:
        STATS["requests"] += 1
        STATS["opened"] += new
        STATS["reused"] += int(not new)
        STATS["bytes"] += len(raw)
        STATS["bytes_plain"] += len(plain)
        r = ROUTES.setdefault(route_of(u.hostname, u.path or "/"), [0, 0, 0])
        r[0] += 1
        r[1] += len(raw)
        r[2] += len(plain)
    if len(plain) > limit:
        raise ResponseTooLarge()
    return resp.status, resp.headers, plain
