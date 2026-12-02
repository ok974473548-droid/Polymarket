"""1.40 (П19): эмпирический байес против нынешнего сжатия умения игрока — что лучше предсказывает его копии за следующие 30 дней.

    PYTHONPATH=. python research/eb_check.py /path/to/db.sqlite3

Итог прогона — research/eb_check_1_40.md. Только чтение позиций; оценка на дату — по kontur/backtest.known_at.
"""
import sys, statistics, math, time
from kontur import db as store, backtest, scout
path = sys.argv[1]
db = store.connect(path)
full = backtest.load(db)
now = max(b["opened"] for bs in full.values() for b in bs)
DAY = 86400
res = {"fixed": [], "raw": [], "eb": []}
for days_back in (90, 75, 60, 45):
    as_of = now - days_back * DAY
    players = []
    for w, bets in full.items():
        kb = backtest.known_at(bets, as_of)
        if not kb:
            continue
        m = scout.metrics(kb, slip=backtest.SLIP, now=as_of, as_of=as_of)
        sk = m.get("skill")
        if not sk or not sk["t"]:
            continue
        se2 = (sk["mean"] / sk["t"]) ** 2
        fut = backtest.outcome(bets, as_of, as_of + 30 * DAY)
        dec = [x["r"] for x in fut if x["decided"]]
        if len(dec) < 5:
            continue
        players.append((sk, se2, statistics.mean(dec), len(dec)))
    means = [p[0]["mean"] for p in players]
    mu = statistics.mean(means)
    tau2 = max(0.0, statistics.pvariance(means) - statistics.mean(p[1] for p in players))
    for sk, se2, real, n in players:
        b = tau2 / (tau2 + se2) if tau2 + se2 > 0 else 0
        res["fixed"].append((sk["edge"], real, n))
        res["raw"].append((sk["mean"], real, n))
        res["eb"].append((mu + b * (sk["mean"] - mu), real, n))
    print(time.strftime("%m-%d", time.gmtime(as_of)), "игроков", len(players), "mu", round(mu, 4), "tau", round(math.sqrt(tau2), 4), flush=True)

def stats(rows):
    w = sum(n for _, _, n in rows)
    mse = sum(n * (p - r) ** 2 for p, r, n in rows) / w
    mae = sum(n * abs(p - r) for p, r, n in rows) / w
    # rank correlation: does a higher estimate mean a better future?
    xs = sorted(range(len(rows)), key=lambda i: rows[i][0]); ys = sorted(range(len(rows)), key=lambda i: rows[i][1])
    rx = {i: k for k, i in enumerate(xs)}; ry = {i: k for k, i in enumerate(ys)}
    n = len(rows); rho = 1 - 6 * sum((rx[i] - ry[i]) ** 2 for i in range(n)) / (n * (n * n - 1))
    top = sorted(rows, key=lambda r: -r[0])[: max(10, n // 20)]
    return mse, mae, rho, sum(r * k for _, r, k in top) / sum(k for _, _, k in top)

for k, rows in res.items():
    mse, mae, rho, top = stats(rows)
    print(f"{k:6} MSE {mse:.4f}  MAE {mae:.4f}  Спирмен {rho:+.3f}  лучшие 5% по оценке → реально {top:+.4f}  (n={len(rows)})")
