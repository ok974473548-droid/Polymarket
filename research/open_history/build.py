"""Unbiased copy dataset from the open Polymarket trade history (vgregoire/polymarket-users).

Positions = (buyer wallet, outcome token). Copy enters at the next taker-buy price of that token
at least DELAY seconds after the wallet's first buy; held to resolution (winner). Fees = today's
schedule by topic (scout.fee_rate_of). Wallet features: only positions whose market closed strictly
before the bet's first buy; maker share and activity from days strictly before.
"""
import sys, time, duckdb

HF = sys.argv[1]
OUT = sys.argv[2]
DELAY = int(sys.argv[3]) if len(sys.argv) > 3 else 60
t0 = time.time()
c = duckdb.connect(OUT + ".duckdb")
c.execute("SET memory_limit='10GB'; SET threads=4; SET preserve_insertion_order=false")
c.execute(f"SET temp_directory='{OUT}.tmp'")

files = [l.strip() for l in open(f"{HF}/list.txt") if l.strip()]
import os
def ok(f):
    try:
        with open(f, "rb") as h:
            h.seek(-4, 2)
            return h.read(4) == b"PAR1"
    except OSError:
        return False
MAXF = int(os.environ.get("MAXF", "9999"))
files = [f"{HF}/{f}" for f in files if ok(f"{HF}/{f}")][:MAXF]
flist = "[" + ",".join(f"'{f}'" for f in files) + "]"
print(len(files), "files", flush=True)

c.execute(f"""CREATE OR REPLACE TABLE t AS
SELECT epoch(timestamp)::BIGINT ts, prediction_id pred, market_id::BIGINT mkt, event_id ev, category cat,
       price, quantity qty, price*quantity usd,
       CASE WHEN taker_bought THEN taker_address ELSE maker_address END buyer,
       NOT taker_bought buyer_maker, taker_bought, winner
FROM read_parquet({flist}) WHERE price > 0 AND price < 1 AND quantity > 0""")
print("trades", c.execute("select count(*) from t").fetchone(), round(time.time() - t0), flush=True)

c.execute(f"""CREATE OR REPLACE TABLE m AS
SELECT market_id mkt, question, epoch(close_time)::BIGINT close_ts, epoch(expiration_time)::BIGINT end_ts, has_fee, taker_base_fee
FROM read_parquet('{HF}/markets.parquet')""")

# positions: first buy, the first-second batch (what a copier sees first), totals
c.execute("""CREATE OR REPLACE TABLE p AS
WITH f AS (SELECT buyer, pred, min(ts) ts0 FROM t GROUP BY 1, 2)
SELECT t.buyer wallet, t.pred, any_value(t.mkt) mkt, any_value(t.ev) ev, any_value(t.cat) cat,
       any_value(t.winner) winner, f.ts0,
       sum(t.usd) buy_usd, sum(t.qty) buy_qty, sum(t.usd)/sum(t.qty) vwap,
       sum(CASE WHEN t.ts = f.ts0 THEN t.usd END) first_usd,
       sum(CASE WHEN t.ts = f.ts0 THEN t.usd END)/sum(CASE WHEN t.ts = f.ts0 THEN t.qty END) first_px,
       count(*) fills, avg(t.buyer_maker::INT) maker_frac
FROM t JOIN f ON t.buyer = f.buyer AND t.pred = f.pred GROUP BY t.buyer, t.pred, f.ts0""")
print("positions", c.execute("select count(*) from p").fetchone(), round(time.time() - t0), flush=True)

# copy entry: next taker buy of the same token >= DELAY s later
c.execute(f"""CREATE OR REPLACE TABLE p2 AS
SELECT p.*, nb.price copy_px, nb.ts copy_ts, m.close_ts, m.end_ts, m.question
FROM p ASOF LEFT JOIN (SELECT pred, ts, price FROM t WHERE taker_bought) nb
  ON p.pred = nb.pred AND nb.ts >= p.ts0 + {DELAY}
LEFT JOIN m ON m.mkt = p.mkt""")
print("copy px", round(time.time() - t0), flush=True)

# per-wallet daily maker share / activity (all fills, both sides as buyer)
c.execute("""CREATE OR REPLACE TABLE d AS
SELECT buyer wallet, ts//86400 dd, sum(usd) usd, sum(CASE WHEN buyer_maker THEN usd END) mk_usd, count(*) fills,
       count(DISTINCT pred) preds
FROM t GROUP BY 1, 2""")
c.execute("""CREATE OR REPLACE TABLE dc AS
SELECT wallet, dd, sum(usd) OVER w c_usd, sum(coalesce(mk_usd,0)) OVER w c_mk, sum(fills) OVER w c_fills,
       count(*) OVER w c_days, min(dd) OVER w first_day
FROM d WINDOW w AS (PARTITION BY wallet ORDER BY dd ROWS UNBOUNDED PRECEDING)""")

# resolved record per wallet, cumulative by close time (own return at vwap, no fee)
c.execute("""CREATE OR REPLACE TABLE r AS
SELECT wallet, close_ts,
  count(*) OVER w r_n,
  sum((winner::INT - vwap)/vwap) OVER w r_sum,
  sum(buy_usd*(winner::INT - vwap)/vwap) OVER w r_pnl, sum(buy_usd) OVER w r_usd,
  sum(winner::INT - vwap) OVER w r_ex,
  sum(winner::INT) OVER w r_wins
FROM p2 WHERE winner IS NOT NULL AND close_ts IS NOT NULL
  AND vwap BETWEEN 0.02 AND 0.98
WINDOW w AS (PARTITION BY wallet ORDER BY close_ts ROWS UNBOUNDED PRECEDING)""")
print("records", round(time.time() - t0), flush=True)

c.execute("""CREATE OR REPLACE TABLE ds AS
SELECT p2.*, r.r_n, r.r_sum, r.r_pnl, r.r_usd, r.r_ex, r.r_wins,
       dc.c_usd, dc.c_mk, dc.c_fills, dc.c_days, dc.first_day
FROM p2
ASOF LEFT JOIN r ON p2.wallet = r.wallet AND p2.ts0 > r.close_ts
ASOF LEFT JOIN dc ON p2.wallet = dc.wallet AND p2.ts0//86400 > dc.dd
WHERE p2.first_usd >= 10 AND p2.first_px BETWEEN 0.02 AND 0.97""")
n = c.execute("select count(*) from ds").fetchone()
c.execute(f"COPY ds TO '{OUT}.parquet' (FORMAT parquet, COMPRESSION zstd)")
print("dataset", n, round(time.time() - t0), flush=True)
