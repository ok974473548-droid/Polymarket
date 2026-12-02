"""1.39 (П15): the point-in-time history check. The trap: whatever happens after the selection date — outcomes
flipped, new positions, today's prices — the selection at that date must not change."""
import copy
import random
import unittest

from kontur import autopilot, backtest, scout

DAY = 86400
NOW = 1_790_000_000.0
AS_OF = NOW - 30 * DAY


def wallet_bets(seed, skill, n=260, days=200):
    """A player who enters at 40–60¢; `skill` is how often the bought outcome wins."""
    rng = random.Random(seed)
    out = []
    for i in range(n):
        opened = NOW - rng.uniform(1, days) * DAY
        entry = round(rng.uniform(0.40, 0.60), 3)
        hold = rng.uniform(0.5, 6) * DAY
        closed = opened + hold
        win = rng.random() < skill
        state = "resolved" if closed < NOW else "open"
        out.append({"token": f"{seed}-{i}", "condition": f"c{seed}-{i}", "oidx": 0, "outcome": "Yes", "title": f"Event {i}",
                    "event_slug": f"ev-{seed}-{i}", "entry": entry, "size": 100.0, "opened": opened,
                    "closed": closed if state != "open" else None, "exit": (1.0 if win else 0.0) if state != "open" else None,
                    "state": state, "mark": round(rng.uniform(0.2, 0.8), 3) if state == "open" else None,
                    "end": closed, "short": 0})
    return out


def universe():
    full = {f"0x{i:040x}": wallet_bets(i, 0.80 if i < 4 else 0.5) for i in range(16)}
    return full


def settings():
    s = dict(scout.DEFAULTS)
    s.update(autopilot.SETTINGS)
    return s


class KnownAtTest(unittest.TestCase):
    def test_future_is_cut_or_reopened(self):
        bets = wallet_bets(1, 0.6, n=80)
        known = backtest.known_at(bets, AS_OF)
        self.assertTrue(all(b["opened"] <= AS_OF for b in known))
        for b in known:
            if b["state"] != "open":
                self.assertLessEqual(b["closed"], AS_OF)
            else:
                self.assertIsNone(b["mark"])
                self.assertIsNone(b["exit"])
        reopened = [b for b in known if b["state"] == "open"]
        self.assertTrue(reopened, "some positions were still open at the date")


class TrapTest(unittest.TestCase):
    def test_changing_the_future_does_not_change_the_selection(self):
        full = universe()
        s = settings()
        first = backtest.select_at({w: backtest.known_at(b, AS_OF) for w, b in full.items()}, AS_OF, s, 10)
        self.assertTrue(first[0], "the skilled players are picked, so the trap is not an empty comparison")
        future = copy.deepcopy(full)
        rng = random.Random(7)
        for w, bets in future.items():
            for b in bets:
                if b["closed"] and b["closed"] > AS_OF:
                    b["exit"] = 1.0 - b["exit"]                # every later outcome flipped
                if b["state"] == "open":
                    b["mark"] = rng.random()
            bets += wallet_bets(hash(w) % 1000, 0.99, n=40, days=25)   # new winning positions after the date
        second = backtest.select_at({w: backtest.known_at(b, AS_OF) for w, b in future.items()}, AS_OF, s, 10)
        self.assertEqual(first, second)

    def test_walk_forward_shape(self):
        res = backtest.walk_forward(universe(), settings(), 4, now=NOW, windows=2, horizon_days=10)
        self.assertEqual(len(res["windows"]), 2)
        self.assertTrue(res["point_in_time"])
        w = res["windows"][0]
        self.assertLess(w["as_of"], w["until"])
        self.assertLessEqual(w["until"], NOW)
        self.assertTrue(res["limitations"])


if __name__ == "__main__":
    unittest.main()
