"""Builds kontur/learn/copy_prior.json — what fast copies of proven players earned on the open history, per cell.

Input: the dataset of build.py made with a 5 s delay (`build.py <hf> <out> 5`). A copy enters at the next taker buy
within 60 s, holds to resolution, pays today's fee of its topic. Proven player = at least 20 bets decided before
this one and more than 10% made on them. Cells: price band, topic. Spread — by event (bets of one event move together).

    python research/open_history/prior.py <out>.parquet kontur/learn/copy_prior.json
"""
import json, os, sys
import numpy as np, pandas as pd
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", ".."))
from kontur import scout
from kontur.learn import prior

src, dst = sys.argv[1], sys.argv[2]
d = pd.read_parquet(src)
d = d[d.winner.notna() & d.copy_px.notna() & ~d.question.fillna("").str.contains("Up or Down", case=False)
      & ((d.copy_ts - d.ts0) <= 60) & d.copy_px.between(.02, .97)]
d["topic"] = d.cat.map(prior.HF_TOPIC).fillna("other")
keys = list(zip(d.topic, d.question.fillna("")))
rates = {k: scout.fee_rate_of(*k) for k in set(keys)}
fee = np.array([rates[k] for k in keys])
e = d.copy_px.to_numpy()
cost = e + fee * e * (1 - e)
d["r"] = (d.winner.astype(int).to_numpy() - cost) / cost
n = d.r_n.fillna(0)
d = d[(n >= 20) & (d.r_pnl / d.r_usd > 0.10)]
d["band"] = [prior.band(p) for p in d.copy_px]


def cells(by):
    out = {}
    g = d.groupby([by, "ev"]).r.agg(["sum", "count"]).reset_index()
    for key, x in g.groupby(by):
        cnt = int(x["count"].sum())
        m = x["sum"].sum() / cnt
        se = float(np.sqrt(((x["sum"] - m * x["count"]) ** 2).sum()) / cnt)
        out[str(key)] = {"n": cnt, "events": int(len(x)), "mean": round(float(m), 4), "se": round(se, 4)}
    return out


table = {"source": "vgregoire/polymarket-users, 2025-07..2025-12, copies within 60 s of proven players, held to resolution",
         "built": "2026-12-08", "rows": int(len(d)), "band": cells("band"), "topic": cells("topic")}
with open(dst, "w") as f:
    json.dump(table, f, ensure_ascii=False, indent=1)
print(json.dumps(table, ensure_ascii=False, indent=1))
