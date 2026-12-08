"""Training set of the self-learning autopilot: «what a copy of each player's bet would have earned» (1.52).

Every bet of every scouted player (`scout_packs`) becomes one row:

* labels — money a $1 copy would have made, two ways:
  `r_follow` — enter `slip` worse than the player, leave when the player left (or at resolution);
  `r_hold`   — enter the same way, hold to the market's resolution (known only for decided markets);
  both after the taker fee of the market's topic on the way in (and on the way out, when sold);
* features — only what was known when the bet was opened (`opened`): the player's record over bets
  that had closed *before* that moment (overall and in the bet's topic), the bet's price, topic, time
  to the market's end and its size against the player's earlier bets.

No row looks into the future: a prior statistic only uses bets with `closed < opened` (strictly).
The rows are positions, not single fills (the Data API gives an average entry price and the first buy time).
"""

import numpy as np
import pandas as pd

from .. import categories, packs
from .. import scout

DAY = 86400.0
PRIOR_K = 10.0          # shrinkage: a player's mean copy return counts as if it had PRIOR_K extra bets at 0
PRICE_BINS = [0.0, 0.1, 0.2, 0.35, 0.5, 0.65, 0.8, 0.9, 1.0]
LABEL_COLS = ("r_follow", "r_hold", "follow_known_at", "hold_known")
FEATURES = ("entry", "horizon_d", "cat_code", "yes_side", "log_stake", "size_rel",
            "w_n", "w_mean_r", "w_shrunk_r", "w_hit", "w_excess", "w_days", "w_rate",
            "wc_n", "wc_shrunk_r", "wc_excess")


# ---------------------------------------------------------------- loading

def load_bets(db, wallets=None, limit=None):
    """All stored bets as a DataFrame with a `wallet` column (one row per outcome token a player held)."""
    q = "SELECT wallet, data FROM scout_packs"
    args = ()
    if wallets:
        q += f" WHERE wallet IN ({','.join('?' * len(wallets))})"
        args = tuple(wallets)
    if limit:
        q += f" LIMIT {int(limit)}"
    frames = []
    for wallet, blob in db.execute(q, args):
        rows = packs.unpack(blob)
        if rows:
            f = pd.DataFrame.from_records(rows, columns=packs.COLS)
            f.insert(0, "wallet", wallet)
            frames.append(f)
    if not frames:
        return pd.DataFrame(columns=("wallet",) + packs.COLS)
    df = pd.concat(frames, ignore_index=True)
    for c in ("entry", "size", "opened", "closed", "exit", "mark", "end"):
        df[c] = pd.to_numeric(df[c], errors="coerce")
    df["short"] = df["short"].fillna(0).astype(int)
    return df


def add_categories(db, df):
    """Topic of each bet's event: cached Polymarket tags first, the words of the slug and title otherwise."""
    titles = df.drop_duplicates("event_slug").set_index("event_slug")["title"].to_dict()
    cats = categories.of_events(db, {s: t for s, t in titles.items() if s}, fetch=False) if db is not None else {}
    df["cat"] = [cats.get(s) or categories.of_text(s or "", t or "") for s, t in zip(df["event_slug"], df["title"])]
    return df


# ---------------------------------------------------------------- labels

def _fee_rates(df):
    """Taker fee rate of every bet's market (short crypto rounds 0.05, the rest by topic and question)."""
    keys = list(zip(df["cat"], df["title"].fillna(""), df["short"]))
    cache = {}
    out = np.empty(len(keys))
    for i, k in enumerate(keys):
        r = cache.get(k)
        if r is None:
            r = cache[k] = 0.05 if k[2] else scout.fee_rate_of(k[0], k[1])
        out[i] = r
    return out


def label(df, slip=scout.DEFAULT_SLIP):
    """Money a $1 copy of every bet would have made (see the module docstring). Rows stay in place."""
    rate = _fee_rates(df)
    e = np.clip(df["entry"].to_numpy(float) + slip, 0.001, 0.995)
    cost = e + rate * e * (1 - e)                      # price paid per share with the fee
    state = df["state"].to_numpy(object)
    x = df["exit"].to_numpy(float)
    x = np.where(x >= 1 - scout.SETTLE_EDGE, 1.0, np.where(x <= scout.SETTLE_EDGE, 0.0, x))
    decided = (state != "open") & np.isfinite(x) & np.isfinite(df["closed"].to_numpy(float))
    paid = (state == "resolved") | (x == 0.0) | (x == 1.0)
    sell_fee = np.where(paid, 0.0, rate * x * (1 - x))
    df["r_follow"] = np.where(decided, (x - sell_fee - cost) / cost, np.nan)
    df["follow_known_at"] = np.where(decided, df["closed"].to_numpy(float), np.nan)
    # the market's own result: a resolved bet's payout, otherwise the current mark when it already sits at 0 or 1
    mark = df["mark"].to_numpy(float)
    outcome = np.where(state == "resolved", x, np.where(np.isin(mark, (0.0, 1.0)), mark, np.nan))
    df["outcome"] = outcome
    df["hold_known"] = np.isfinite(outcome)
    df["r_hold"] = np.where(df["hold_known"], (outcome - cost) / cost, np.nan)
    df["fee_rate"] = rate
    return df


# ---------------------------------------------------------------- point-in-time features

def _prior(df, by, prefix):
    """Per row: the record of the same `by` group over bets closed strictly before this row was opened."""
    done = df.loc[df["r_follow"].notna(), by + ["follow_known_at", "r_follow", "entry", "outcome"]].copy()
    done = done.sort_values("follow_known_at")
    g = done.groupby(by, sort=False)
    done[prefix + "n"] = g.cumcount() + 1
    done[prefix + "sum_r"] = g["r_follow"].cumsum()
    done["_win"] = (done["r_follow"] > 0).astype(float)
    done[prefix + "wins"] = done.groupby(by, sort=False)["_win"].cumsum()
    known = done["outcome"].notna()
    done["_ex"] = np.where(known, done["outcome"] - done["entry"], 0.0)
    done["_exn"] = known.astype(float)
    done[prefix + "ex_sum"] = done.groupby(by, sort=False)["_ex"].cumsum()
    done[prefix + "ex_n"] = done.groupby(by, sort=False)["_exn"].cumsum()
    done[prefix + "first"] = g["follow_known_at"].transform("min")
    right = done[by + ["follow_known_at", prefix + "n", prefix + "sum_r", prefix + "wins",
                       prefix + "ex_sum", prefix + "ex_n", prefix + "first"]]
    left = df[by + ["opened"]].reset_index().sort_values("opened")
    left = left[left["opened"].notna()]
    m = pd.merge_asof(left, right.rename(columns={"follow_known_at": "_t"}).sort_values("_t"),
                      left_on="opened", right_on="_t", by=by, allow_exact_matches=False, direction="backward")
    m = m.set_index("index").reindex(df.index)
    return m


def features(df):
    """Point-in-time features of every row (see FEATURES); rows without an opening time get NaN."""
    df = df.copy()
    stake = (df["entry"] * df["size"]).clip(lower=0.01)
    df["log_stake"] = np.log(stake)
    df["entry_price_bin"] = pd.cut(df["entry"], PRICE_BINS, include_lowest=True)
    df["horizon_d"] = ((df["end"] - df["opened"]) / DAY).where(df["end"].notna())
    df["yes_side"] = df["oidx"].eq(0).astype(int)
    df["cat_code"] = df["cat"].map({c: i for i, c in enumerate(sorted(categories.CATS))}).fillna(-1).astype(int)

    w = _prior(df, ["wallet"], "w_")
    n = w["w_n"].fillna(0)
    df["w_n"] = n
    df["w_mean_r"] = (w["w_sum_r"] / n).where(n > 0)
    df["w_shrunk_r"] = w["w_sum_r"].fillna(0) / (n + PRIOR_K)
    df["w_hit"] = (w["w_wins"] / n).where(n > 0)
    df["w_excess"] = (w["w_ex_sum"] / w["w_ex_n"]).where(w["w_ex_n"] > 0)
    df["w_days"] = ((df["opened"] - w["w_first"]) / DAY).where(n > 0)
    df["w_rate"] = (n / df["w_days"].clip(lower=1)).where(n > 0)

    c = _prior(df, ["wallet", "cat"], "c_")
    cn = c["c_n"].fillna(0)
    df["wc_n"] = cn
    df["wc_shrunk_r"] = c["c_sum_r"].fillna(0) / (cn + PRIOR_K)
    df["wc_excess"] = (c["c_ex_sum"] / c["c_ex_n"]).where(c["c_ex_n"] > 0)

    # the stake against the player's earlier stakes (opened before; an opening is known when it happens)
    order = df.sort_values("opened")
    g = order.groupby("wallet", sort=False)["log_stake"]
    prev_mean = (g.cumsum() - order["log_stake"]) / g.cumcount().replace(0, np.nan)
    df["size_rel"] = (df["log_stake"] - prev_mean.reindex(df.index))
    return df


def build(db, slip=scout.DEFAULT_SLIP, wallets=None, limit=None):
    """The whole training set from a database with `scout_packs` (and `event_tags` for topics)."""
    df = load_bets(db, wallets=wallets, limit=limit)
    if df.empty:
        return df
    df = add_categories(db, df)
    df = label(df, slip=slip)
    return features(df)


def usable(df):
    """Rows the copy rules could have taken: a real price, a stake of at least MIN_COST, not a short round."""
    return df[df["entry"].between(scout.PRICE_MIN, scout.PRICE_MAX) & (df["entry"] * df["size"] >= scout.MIN_COST)
              & (df["short"] == 0) & df["opened"].notna()]


def summary(df, by, label_col="r_follow"):
    """Mean money of a $1 copy, its spread and count, by a column (equal stakes)."""
    d = df[df[label_col].notna()]
    out = d.groupby(by, observed=True)[label_col].agg(["count", "mean", "median", "std"])
    out["se"] = out["std"] / np.sqrt(out["count"])
    return out

