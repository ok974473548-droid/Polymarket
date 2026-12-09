"""JSON through orjson (1.54): parsing and writing several times faster than the standard `json` module.

`loads` takes str or bytes. orjson is stricter than `json` (no NaN/Infinity tokens, integers within 64 bits);
for such rare inputs the standard parser is used, so nothing that parsed before stops parsing.

`dumps` returns bytes (UTF-8, no spaces). Non-string dict keys become strings and numpy numbers are written as
numbers, like `json` with `default=str` would; NaN and infinities become null (the standard module either wrote
invalid JSON or, with allow_nan=False, failed the whole answer).
"""

import json

import orjson

OPTS = orjson.OPT_NON_STR_KEYS | orjson.OPT_SERIALIZE_NUMPY


def loads(data):
    try:
        return orjson.loads(data)
    except orjson.JSONDecodeError:
        return json.loads(data)


def _default(obj):
    return str(obj)


def dumps(obj, *, sort_keys=False):
    """Compact UTF-8 bytes."""
    opts = OPTS | (orjson.OPT_SORT_KEYS if sort_keys else 0)
    try:
        return orjson.dumps(obj, default=_default, option=opts)
    except TypeError:      # integers wider than 64 bits and other things orjson refuses
        return json.dumps(obj, ensure_ascii=False, separators=(",", ":"), default=str, sort_keys=sort_keys).encode()


def dumps_str(obj, *, sort_keys=False):
    return dumps(obj, sort_keys=sort_keys).decode()
