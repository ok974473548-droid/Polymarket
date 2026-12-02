"""Compression of stored blobs (1.40, wave 3, П18): Zstandard where Python has it (3.14+: compression.zstd), zlib
otherwise. Reading looks at the first bytes, so blobs of both kinds — old zlib ones, new zstd ones — are read the
same way. A server put back on an older Python cannot read zstd blobs; they are only rebuildable market data (players'
positions, closed positions of traders, the book tape), so they are fetched again."""

import zlib

try:
    from compression import zstd as _zstd
except ImportError:          # Python before 3.14
    _zstd = None

ZSTD_MAGIC = b"\x28\xb5\x2f\xfd"
LEVEL = 19           # 1.40: on players' positions −16,5 % against zlib 9 (level 9: −6,5 %); ~0,14 s a record, written in the background


def available():
    return _zstd is not None


def pack(raw, level=LEVEL):
    if _zstd is not None:
        return _zstd.compress(raw, level=level)
    return zlib.compress(raw, min(level, 9))


def unpack(blob):
    blob = bytes(blob)
    if blob[:4] == ZSTD_MAGIC:
        if _zstd is None:
            raise ValueError("Запись сжата zstd, а этот Python его не знает (нужен 3.14+)")
        return _zstd.decompress(blob)
    return zlib.decompress(blob)
