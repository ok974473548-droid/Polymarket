"""WebSocket client for Polymarket's public streams (1.54: the `websockets` package).

Until 1.53 this was a hand-written RFC 6455 client. Now the protocol — handshake, masking, ping/pong, fragments,
close, permessage-deflate (RFC 7692) — is `websockets.sync.client`; this module keeps the small interface the
streams use (`WebSocket(url)`, `settimeout`, `send`, `recv`, `close`, `WsError`) and the byte counters for the
admin panel: `rx_wire` (bytes from the socket, compressed) and `rx_plain` (message bytes after decompression).

The system HTTPS proxy (HTTPS_PROXY / NO_PROXY, read by `websockets` itself) is used for wss:// addresses.
"""

from urllib.parse import urlsplit

from websockets.exceptions import ConnectionClosed, InvalidHandshake, InvalidURI, WebSocketException
from websockets.sync.client import ClientConnection, connect


MAX_MESSAGE = 8 * 1024 * 1024


class WsError(ConnectionError):
    """The stream broke or the server refused the upgrade."""


class _Counting:
    """The connection's socket, counting received bytes; everything else is passed through."""

    def __init__(self, sock):
        self._sock = sock
        self.received = 0

    def recv(self, size, *args):
        data = self._sock.recv(size, *args)
        self.received += len(data)
        return data

    def __getattr__(self, name):
        return getattr(self._sock, name)


class _Connection(ClientConnection):
    def __init__(self, sock, protocol, **kwargs):
        self.counter = _Counting(sock)
        super().__init__(self.counter, protocol, **kwargs)


class WebSocket:
    def __init__(self, url, *, timeout=15, headers=None, compress=True):
        u = urlsplit(url)
        if u.scheme not in ("ws", "wss"):
            raise ValueError("Нужен адрес ws:// или wss://")
        self.timeout = None
        self.rx_plain = 0
        self.closed = False
        try:
            self.conn = connect(url, additional_headers=headers or None, compression="deflate" if compress else None,
                                max_size=MAX_MESSAGE, open_timeout=timeout, close_timeout=2,
                                proxy=True if u.scheme == "wss" else None,
                                ping_interval=None, create_connection=_Connection, legacy=True)
        except (InvalidHandshake, InvalidURI) as exc:
            raise WsError(f"Сервер отказал в WebSocket: {exc}") from exc
        except WebSocketException as exc:
            raise WsError(str(exc)) from exc
        self.deflate = self.conn.protocol.extensions[0].name if self.conn.protocol.extensions else None

    @property
    def rx_wire(self):
        return self.conn.counter.received

    def settimeout(self, seconds):
        """recv waits at most this long and raises TimeoutError; nothing is lost, the next recv continues."""
        self.timeout = seconds

    def send(self, text):
        try:
            self.conn.send(text)
        except ConnectionClosed as exc:
            self.closed = True
            raise WsError("Соединение закрыто") from exc

    def recv(self):
        """Next text message (str). Raises TimeoutError after settimeout seconds, WsError when the stream ends."""
        try:
            msg = self.conn.recv(timeout=self.timeout)
        except ConnectionClosed as exc:
            self.closed = True
            raise WsError("Сервер закрыл поток") from exc
        if isinstance(msg, bytes):
            msg = msg.decode("utf-8", "replace")
        self.rx_plain += len(msg.encode())
        return msg

    def close(self):
        if self.closed:
            return
        self.closed = True
        try:
            self.conn.close()
        except (OSError, WebSocketException):
            pass
