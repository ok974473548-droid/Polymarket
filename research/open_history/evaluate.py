"""Time-split evaluation of copy strategies on the unbiased open-history dataset."""
import sys
import numpy as np, pandas as pd
sys.path.insert(0, __import__("os").path.join(__import__("os").path.dirname(__file__), "..", ".."))
from kontur import scout

PATH = sys.argv[1]
MAXGAP = int(sys.argv[2]) if len(sys.argv) > 2 else 900
SPLIT = pd.Timestamp(sys.argv[3] if len(sys.argv) > 3 else "2025-11-01", tz="UTC").timestamp()
K = 10.0

d = pd.read_parquet(PATH)
d = d[d.winner.notna() & d.copy_px.notna() & d.close_ts.notna()]
d = d[~d.question.fillna("").str.contains("Up or Down", case=False)]
d = d[(d.copy_ts - d.ts0) <= MAXGAP]
d = d[d.copy_px.between(0.02, 0.97)]

CAT = {"Sports": "sports", "Politics": "politics", "Crypto": "crypto", "Culture": "culture", "Tech": "tech",
       "Finance": "finance", "Weather": "weather"}
keys = pd.Series(list(zip(d.cat.map(CAT).fillna("other"), d.question.fillna(""))), index=d.index)
rates = {k: scout.fee_rate_of(*k) for k in set(keys)}
d["fee"] = keys.map(rates)
e = d.copy_px
cost = e + d.fee * e * (1 - e)
d["r"] = (d.winner.astype(int) - cost) / cost

# point-in-time features
d["log_usd"] = np.log(d.first_usd)
d["drift"] = d.copy_px - d.first_px
d["horizon_d"] = (d.end_ts - d.ts0) / 86400
d["cat_code"] = d.cat.astype("category").cat.codes
n = d.r_n.fillna(0)
d["w_n"] = n
d["w_mean"] = (d.r_sum / n).where(n > 0)
d["w_shrunk"] = d.r_sum.fillna(0) / (n + K)
d["w_roi"] = (d.r_pnl / d.r_usd).where(n > 0)
d["w_ex"] = (d.r_ex / n).where(n > 0)
d["w_hit"] = (d.r_wins / n).where(n > 0)
d["w_maker"] = (d.c_mk / d.c_usd).where(d.c_usd > 0)
d["w_fpd"] = d.c_fills / d.c_days
d["w_age"] = d.ts0 // 86400 - d.first_day
d["w_vol"] = np.log1p(d.c_usd.fillna(0))
F = ["copy_px", "drift", "log_usd", "horizon_d", "cat_code", "w_n", "w_mean", "w_shrunk", "w_roi", "w_ex", "w_hit",
     "w_maker", "w_fpd", "w_age", "w_vol"]

d["week"] = pd.to_datetime(d.ts0, unit="s").dt.to_period("W")
tr = d[(d.ts0 < SPLIT) & (d.close_ts < SPLIT)]
te = d[d.ts0 >= SPLIT]
print(f"rows {len(d):,}  train {len(tr):,}  test {len(te):,}  wallets in test {te.wallet.nunique():,}")


def rep(name, s):
    if len(s) == 0:
        print(f"{name:42s}  —"); return
    ev = s.groupby("ev").r.mean()                          # one number per event: bets of an event move together
    se = s.r.std() / np.sqrt(len(s))
    se_ev = ev.std() / np.sqrt(len(ev)) if len(ev) > 1 else np.nan
    wk = s.groupby("week").r.mean()
    top = s.groupby("wallet").r.sum().sort_values(ascending=False)
    rest = s[~s.wallet.isin(top.index[:5])].r.mean()
    print(f"{name:42s} n={len(s):>9,} ev={len(ev):>6,} w={s.wallet.nunique():>7,}  mean {s.r.mean():+.3f} "
          f"(±{2*se_ev:.3f} by event)  weeks+ {np.mean(wk>0):.0%} of {len(wk)}  without top5 wallets {rest:+.3f}")


print("\n== test period, $1 per copy, held to resolution, today's fees ==")
rep("all bets", te)
for lo, hi in [(0.02, .1), (.1, .2), (.2, .35), (.35, .5), (.5, .65), (.65, .8), (.8, .9), (.9, .97)]:
    rep(f"  price {lo:.2f}-{hi:.2f}", te[te.copy_px.between(lo, hi, inclusive="left")])
for c in sorted(te.cat.dropna().unique()):
    rep(f"  cat {c}", te[te.cat == c])

print("\n== simple rules (wallet record before the bet) ==")
rep("n>=20 & shrunk>0", te[(te.w_n >= 20) & (te.w_shrunk > 0)])
rep("n>=20 & roi>10%", te[(te.w_n >= 20) & (te.w_roi > .10)])
rep("n>=50 & roi>10% & excess>5c", te[(te.w_n >= 50) & (te.w_roi > .10) & (te.w_ex > .05)])
rep("n>=20 & roi>10% & maker>50%", te[(te.w_n >= 20) & (te.w_roi > .10) & (te.w_maker > .5)])
rep("n>=20 & roi>10% & maker<20%", te[(te.w_n >= 20) & (te.w_roi > .10) & (te.w_maker < .2)])
rep("n>=20 & roi>10% & price>=0.5", te[(te.w_n >= 20) & (te.w_roi > .10) & (te.copy_px >= .5)])

print("\n== deciles of past record -> next copy (test) ==")
t2 = te[te.w_n >= 20].copy()
for col in ["w_shrunk", "w_roi", "w_ex", "w_maker"]:
    q = pd.qcut(t2[col], 10, labels=False, duplicates="drop")
    print(col, " ".join(f"{v:+.3f}" for v in t2.groupby(q).r.mean()))

import lightgbm as lgb
from scipy.stats import spearmanr
m = lgb.LGBMRegressor(n_estimators=500, learning_rate=0.03, num_leaves=63, min_child_samples=500, subsample=0.8,
                      subsample_freq=1, colsample_bytree=0.8, objective="huber", alpha=1.0, verbose=-1)
m.fit(tr[F], tr.r.clip(-1, 5))
ptr = m.predict(tr[F])
te = te.assign(pred=m.predict(te[F]))
print("\n== model (trained before split, labels known before split) ==")
print("spearman test", round(spearmanr(te.pred, te.r).statistic, 3))
for q in (0.9, 0.95, 0.99, 0.999):
    thr = np.quantile(ptr, q)                               # threshold fixed on train
    rep(f"model > train q{q}", te[te.pred > thr])
q = pd.qcut(te.pred, 10, labels=False, duplicates="drop")
print("pred deciles", " ".join(f"{v:+.3f}" for v in te.groupby(q).r.mean()))
imp = pd.Series(m.booster_.feature_importance("gain"), F)
print("importance", (imp / imp.sum()).sort_values(ascending=False).round(3).to_dict())
te[["wallet", "ev", "week", "copy_px", "cat", "r", "pred", "w_n", "w_roi", "w_maker"]].to_parquet(PATH + ".test.parquet")
