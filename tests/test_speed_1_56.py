"""1.56: the autopilot overview and the candidate list without repeated work; no network."""

import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from kontur import db as store
from kontur import polymarket as pm
from kontur import scout
from kontur.autopilot import reporting
from test_selection_windows import NOW, policy, positions, profile


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        path = str(Path(self.tmp.name) / "k.sqlite3")
        store.init(path)
        self.db = store.connect(path)

    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()


class LeaderOutIndexTest(Base):
    def test_query_uses_covering_index(self):
        plan = " ".join(str(r[-1]) for r in self.db.execute(
            """EXPLAIN QUERY PLAN SELECT 1 FROM copy_events WHERE account_id=? AND leader=? AND side='sell' AND title=?
               AND outcome=? AND at>=? AND status!='filled' LIMIT 1""", (1, "w", "t", "Yes", 0)))
        self.assertIn("copy_events_out", plan)


class CandidatesMemoTest(Base):
    def add(self, wallet, bets, kind="sniper"):
        self.db.execute("INSERT OR REPLACE INTO scout_wallets(wallet, name, sources, added, profiled, kind, metrics) "
                        "VALUES(?,?,?,?,?,?,?)", (wallet, wallet.upper(), "[]", NOW, NOW, kind, json.dumps(profile(bets))))
        self.db.commit()

    def test_same_rows_as_without_memo_and_follows_changes(self):
        self.add("a", positions(30, wins=24, prefix="a"))
        self.add("b", positions(30, wins=10, prefix="b"))
        s = policy()
        scout._cand_memo.clear()
        first = scout.candidates(self.db, s)
        again = scout.candidates(self.db, s)
        self.assertEqual(first, again)
        again[0]["state"] = "x"  # the route writes into rows; the memo must not see it
        self.assertNotIn("state", scout.candidates(self.db, s)[0])
        self.add("b", positions(30, wins=27, prefix="b"))
        self.db.execute("UPDATE scout_wallets SET name='Renamed' WHERE wallet='a'")
        warm = scout.candidates(self.db, s)
        scout._cand_memo.clear()
        self.assertEqual(warm, scout.candidates(self.db, s))
        self.assertIn("Renamed", [r["name"] for r in warm])


class CandidatesCutMoveTest(CandidatesMemoTest):
    """1.56.2: a moved BH threshold recomputes only the rows whose «p ≤ threshold» turned."""

    def test_rows_follow_the_threshold_exactly(self):
        for i, wins in enumerate((29, 27, 24, 20, 15)):
            self.add(f"w{i}", positions(40, wins=wins, prefix=f"w{i}"), kind="directional")
        s = policy()
        scout._cand_memo.clear()
        scout.candidates(self.db, s)
        ps = sorted(r["skill_p"] for r in scout.candidates(self.db, s) if r["skill_p"] is not None)
        self.assertGreater(len(ps), 2)
        calls = []
        real = scout.judge
        for cut in (ps[0] * 1.0001, ps[1], ps[-1], 0.0, 1.0, ps[1] * 1.0001):
            with patch.object(scout, "skill_cut", return_value=cut), patch.object(scout, "cat_cut", return_value=cut), \
                    patch.object(scout, "judge", side_effect=lambda *a, **k: calls.append(1) or real(*a, **k)):
                warm = scout.candidates(self.db, s)
                saved = dict(scout._cand_memo)
                scout._cand_memo.clear()
                fresh = scout.candidates(self.db, s)
                scout._cand_memo.clear()
                scout._cand_memo.update(saved)
            self.assertEqual(warm, fresh, cut)
        calls.clear()
        with patch.object(scout, "skill_cut", return_value=ps[1] * 1.0002), patch.object(scout, "cat_cut", return_value=ps[1] * 1.0002), \
                patch.object(scout, "judge", side_effect=lambda *a, **k: calls.append(1) or real(*a, **k)):
            scout.candidates(self.db, s)
        self.assertEqual(calls, [])   # nothing turned: no verdict is recomputed


class MarketEndsTest(Base):
    def test_each_market_is_asked_once(self):
        asked = []

        def fake(chunk):
            asked.append(list(chunk))
            return {c.lower(): {"endDate": "2030-01-01T00:00:00Z"} for c in chunk}

        with patch.object(pm, "markets_by_condition", side_effect=fake):
            first = reporting._market_ends(self.db, ["c1", "c2"], now=NOW)
            second = reporting._market_ends(self.db, ["c1", "c2", "c3"], now=NOW + 60)
            reporting._market_ends(self.db, ["c1", "c3"], now=NOW + 120)
        self.assertEqual(asked, [["c1", "c2"], ["c3"]])
        self.assertEqual(first["c1"], second["c3"])
        self.assertIsNotNone(second["c2"])

    def test_outage_leaves_dates_empty_and_retries(self):
        with patch.object(pm, "markets_by_condition", side_effect=OSError("down")):
            self.assertEqual(reporting._market_ends(self.db, ["c9"], now=NOW), {"c9": None})
        with patch.object(pm, "markets_by_condition", return_value={"c9": {"endDate": "2030-01-01T00:00:00Z"}}):
            self.assertIsNotNone(reporting._market_ends(self.db, ["c9"], now=NOW + 1)["c9"])


if __name__ == "__main__":
    unittest.main()


class ModuleGraphTest(unittest.TestCase):
    """1.56.2: import map with content versions and module preloads."""

    def setUp(self):
        from kontur import assets
        self.assets = assets
        self.tmp = tempfile.TemporaryDirectory()
        root = Path(self.tmp.name)
        (root / "js" / "pages").mkdir(parents=True)
        (root / "js" / "app.js").write_text('import { a } from "./core.js";\nimport {\n  b,\n  c } from "./nav/x.js";\n'
                                            'const L = { home: () => import("./pages/home.js") };\n')
        (root / "js" / "core.js").write_text('export * from "./util.js";\nexport const a = 1;\n')
        (root / "js" / "util.js").write_text("export const u = 1;\n")
        (root / "js" / "nav").mkdir()
        (root / "js" / "nav" / "x.js").write_text('import "../core.js";\nexport const b = 1, c = 2;\n')
        (root / "js" / "pages" / "home.js").write_text('import { a } from "../core.js";\nexport const h = a;\n')
        self.root = root

    def tearDown(self):
        self.tmp.cleanup()

    def test_graph_closure_and_versions(self):
        m = self.assets.modules(self.root)
        self.assertEqual(self.assets.closure(m, "/static/js/app.js"),
                         ["/static/js/app.js", "/static/js/core.js", "/static/js/nav/x.js", "/static/js/util.js"])
        self.assertEqual(m["dynamic"]["/static/js/app.js"], ["/static/js/pages/home.js"])
        self.assertRegex(m["map"]["/static/js/core.js"], r"^/static/js/core\.js\?v=[0-9a-f]{10}$")
        before = m["map"]["/static/js/util.js"], m["map"]["/static/js/core.js"]
        (self.root / "js" / "util.js").write_text("export const u = 2;\n")
        import os
        os.utime(self.root / "js" / "util.js", ns=(1, 1))
        after = self.assets.modules(self.root)
        self.assertNotEqual(after["map"]["/static/js/util.js"], before[0])
        self.assertEqual(after["map"]["/static/js/core.js"], before[1])   # unchanged files keep their address

    def test_page_gets_map_preloads_and_csp_hash(self):
        html = ('<html><head>\n</head><body>\n  <script type="module" src="/static/js/app.js?v={{VERSION}}"></script>\n'
                '</body></html>')
        m = self.assets.modules(self.root)
        page, digest = self.assets.page_with_modules(html, m)
        data = page.split('<script type="importmap">')[1].split("</script>")[0]
        self.assertEqual(json.loads(data)["imports"], m["map"])
        self.assertEqual(digest, self.assets.script_hash(data))
        self.assertEqual(page.count('rel="modulepreload"'), 4)
        self.assertIn(f'<script type="module" src="{m["map"]["/static/js/app.js"]}">', page)
        self.assertLess(page.index("importmap"), page.index('type="module"'))

    def test_real_site_entry_needs_every_boot_module(self):
        from kontur import assets
        m = assets.modules(Path(__file__).resolve().parent.parent / "static")
        boot = assets.closure(m, assets.ENTRY)
        for name in ("core.js", "layout.js", "nav/shared.js", "ui-nav.js"):
            self.assertIn("/static/js/" + name, boot)
        for url, deps in m["imports"].items():
            for dep in deps:
                self.assertIn(dep, m["map"], f"{url} imports a missing module {dep}")
