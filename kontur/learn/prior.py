"""«Копия по истории» (1.52): skip copies of a kind that lost money on the open Polymarket history.

`copy_prior.json` (built by `research/open_history/prior.py`) holds, per price band and per topic, what fast copies
of proven players earned there after today's fees: mean per $1 and its spread by event. A copy is skipped only when
its cell lost with confidence — the mean plus two spreads is still below zero and the cell has enough copies.
Standard library only: the server checks it on every copy.
"""
import json
import os

PATH = os.path.join(os.path.dirname(__file__), "copy_prior.json")
BANDS = (0.10, 0.20, 0.35, 0.50, 0.65, 0.80, 0.90)
BAND_NAMES = ("<10", "10-20", "20-35", "35-50", "50-65", "65-80", "80-90", "90+")
MIN_COPIES = 300
Z = 2.75            # one-sided, Bonferroni over the ~16 cells at 5%
# the open dataset's topics -> ours (esports sits in Sports there, geopolitics in Politics)
HF_TOPIC = {"Sports": "sports", "Politics": "politics", "Crypto": "crypto", "Culture": "culture", "Tech": "tech",
            "Finance": "finance", "Weather": "weather"}
OUR_TOPIC = {"esports": "sports", "geopolitics": "politics"}

_TABLE = None


def table():
    global _TABLE
    if _TABLE is None:
        try:
            with open(PATH, encoding="utf-8") as f:
                _TABLE = json.load(f)
        except (OSError, ValueError):
            _TABLE = {}
    return _TABLE


def band(price):
    for edge, name in zip(BANDS, BAND_NAMES):
        if price < edge:
            return name
    return BAND_NAMES[-1]


def _losing(cell):
    return bool(cell) and cell["n"] >= MIN_COPIES and cell["mean"] + Z * cell["se"] < 0


def check(price, topic=None):
    """None when the copy may go; otherwise {"what", "mean", "se", "n"} of the cell that lost on history."""
    t = table()
    name = band(price)
    cell = (t.get("band") or {}).get(name)
    if _losing(cell):
        lo, _, hi = name.partition("-")
        what = f"по цене до {lo[1:]}¢" if name.startswith("<") else f"по цене {lo}–{hi}¢" if hi else f"по цене от {lo[:-1]}¢"
        return {"what": what, **cell}
    key = OUR_TOPIC.get(topic, topic)
    cell = (t.get("topic") or {}).get(key) if key and key != "other" else None
    if _losing(cell):
        return {"what": f"в теме «{key}»", "topic": key, **cell}
    return None
