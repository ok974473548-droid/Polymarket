"""Own limit bids on the open history: does a patient buyer earn where copiers lose?

Every hour, for every outcome token that traded in the previous hour, a bid is placed `d` cents below the last
price and kept for the hour. It fills at the bid when a trade in that hour prints *below* it (trade-through: the
queue at our price is surely gone; a touch at the price is not counted — conservative). A filled bid is held to
the market's result; a maker pays no fee. Short «Up or Down» rounds and the last hour before close are left out.

    python -I research/open_history/maker.py <dataset dir> [from=2025-11-01]
"""
import glob, sys
import duckdb

HF = sys.argv[1]
START = sys.argv[2] if len(sys.argv) > 2 else "2025-11-01"
files = sorted(glob.glob(f"{HF}/trades/year=2025/month=*/day=*/data.parquet"))
fl = "[" + ",".join(f"'{f}'" for f in files) + "]"
c = duckdb.connect()
c.execute("SET memory_limit='10GB'; SET threads=4")
c.execute(f"""CREATE TABLE h AS
SELECT prediction_id pred, any_value(market_id)::BIGINT mkt, any_value(category) cat, any_value(winner) winner,
       epoch(timestamp)::BIGINT // 3600 hr, arg_max(price, timestamp) last_px, min(price) lo, sum(price*quantity) usd, count(*) n
FROM read_parquet({fl}) WHERE price > 0 AND price < 1 GROUP BY prediction_id, hr""")
c.execute(f"""CREATE TABLE m AS SELECT market_id mkt, question, epoch(close_time)::BIGINT close_ts
             FROM read_parquet('{HF}/markets.parquet')""")
c.execute(f"""CREATE TABLE o AS
SELECT a.pred, a.cat, a.winner, a.hr + 1 hr, a.last_px, a.usd prev_usd, b.lo next_lo, b.usd next_usd, m.close_ts
FROM h a LEFT JOIN h b ON b.pred = a.pred AND b.hr = a.hr + 1 JOIN m ON m.mkt = a.mkt
WHERE a.winner IS NOT NULL AND (a.hr + 2) * 3600 < m.close_ts AND m.question NOT ILIKE '%up or down%'
  AND (a.hr + 1) * 3600 >= epoch(TIMESTAMPTZ '{START}') AND a.last_px BETWEEN 0.03 AND 0.97""")
print("bid opportunities", c.execute("select count(*) from o").fetchone()[0])

q = """
WITH b AS (SELECT *, last_px - {d} bid FROM o),
f AS (SELECT *, (winner::INT - bid) / bid r FROM b WHERE next_lo < bid - 1e-9 AND bid > 0.01)
SELECT {grp} g, count(*) fills, count(DISTINCT pred) tokens, avg(r) mean_r,
       stddev(r) / sqrt(count(DISTINCT pred)) se_token,
       (SELECT count(*) FROM b) bids
FROM f GROUP BY 1 ORDER BY 1"""
bands = ("CASE WHEN last_px < .2 THEN 'a <20' WHEN last_px < .5 THEN 'b 20-50' WHEN last_px < .8 THEN 'c 50-80' "
         "WHEN last_px < .9 THEN 'd 80-90' ELSE 'e 90+' END")
for d in (0.01, 0.02, 0.03, 0.05):
    print(f"\n== bid {d * 100:.0f}c below the last price ==")
    print(c.execute(q.format(d=d, grp="'all'")).df().round(4).to_string(index=False))
    print(c.execute(q.format(d=d, grp=bands)).df().drop(columns="bids").round(4).to_string(index=False))
    print(c.execute(q.format(d=d, grp="cat")).df().drop(columns="bids").round(4).to_string(index=False))
