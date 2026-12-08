"""Would a limit copy at the player's price fill (a later trade at that price or lower), and what does it earn then?"""
import duckdb, pandas as pd, numpy as np, glob, sys
HF, DS = sys.argv[1], sys.argv[2]
d = pd.read_parquet(DS)
d = d[d.winner.notna() & ~d.question.fillna('').str.contains('Up or Down', case=False) & d.first_px.between(.02, .97)]
d = d[d.ts0 >= pd.Timestamp('2025-11-01', tz='UTC').timestamp()]
n = d.r_n.fillna(0); roi = d.r_pnl / d.r_usd
d["grp"] = np.select([(n >= 100) & (roi > .2), (n >= 20) & (roi > .1)], ["good", "ok"], "rest")
d["mk"] = np.select([d.maker_frac == 1, d.maker_frac == 0], ["maker", "taker"], "mixed")
d = d[d.mk != "mixed"]
d = pd.concat([d[d.grp != "rest"], d[d.grp == "rest"].sample(200000, random_state=1)])
c = duckdb.connect(); c.execute("SET memory_limit='10GB'")
c.register("pos", d[["wallet", "pred", "ts0", "first_px"]].reset_index())
files = sorted(glob.glob(f"{HF}/trades/year=2025/month=1[012]/**/*.parquet", recursive=True))
fl = "[" + ",".join(f"'{f}'" for f in files) + "]"
c.execute(f"CREATE TABLE t AS SELECT prediction_id pred, epoch(timestamp)::BIGINT ts, price FROM read_parquet({fl}) WHERE prediction_id IN (SELECT DISTINCT pred FROM pos)")
fill = c.execute("""SELECT pos.index, min(t.ts) - pos.ts0 wait FROM pos JOIN t ON t.pred = pos.pred
  AND t.ts > pos.ts0 + 5 AND t.ts <= pos.ts0 + 3600 AND t.price <= pos.first_px GROUP BY pos.index, pos.ts0""").df().set_index("index")
d["wait"] = fill["wait"]
w = d.winner.astype(int)
d["r_lim"] = (w - d.first_px) / d.first_px      # limit fills at the player's price, maker pays no fee
for (g, mk), s in d.groupby(["grp", "mk"]):
    f = s[s.wait.notna()]
    print(f"{g:5s} {mk:6s} n={len(s):>7,}  filled in 1h {len(f)/len(s):.0%}  r if filled {f.r_lim.mean():+.3f}  r of unfilled (missed) {s[s.wait.isna()].r_lim.mean():+.3f}  median wait {f.wait.median():.0f}s")
