# Tests of learner/early.py, the morning table of 🚀 उछाल शुरू (no network):  python3 -I learner/test_early.py
import os
import sys
import unittest

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import early as e  # noqa: E402


def line(day, symbol="A", prev=100.0, high=105.0, close=104.0, jumper=0, k=30, p=103.0, rise=None, pace=0.6,
         off=-0.005, cand=1, market="NSE", lh_chg=0.01, lh_vol=0.2):
    """One snapshot line with a single checkpoint [k] filled in."""
    row = {"symbol": symbol, "market": market, "day": day, "prev_close": prev, "high": high, "close": close,
           "vol50": 1000.0, "jumper": jumper, "lh_chg": lh_chg, "lh_vol": lh_vol}
    for c in e.CHECKPOINTS:
        for f in ("p", "rise", "pace", "off", "cand"):
            row[f"{f}{c}"] = np.nan
    row.update({f"p{k}": p, f"rise{k}": p / prev - 1 if rise is None else rise, f"pace{k}": pace, f"off{k}": off,
                f"cand{k}": cand})
    return row


def store(rows):
    return pd.DataFrame(rows)


class Candidates(unittest.TestCase):
    def test_locked_or_eight_percent_never_candidate(self):
        # The rows builder marks those cand 0 (EarlyMove); the table never counts a row it did not mark.
        c = e.candidates(store([line(1, cand=0, p=105.0), line(1, symbol="B")]))
        self.assertEqual(list(c.symbol), ["B"])

    def test_result_to_eight_or_close(self):
        c = e.candidates(store([
            line(1, symbol="R", high=108.0, close=106.0, p=103.0),   # reached 8%: bought at 103, out at 108
            line(1, symbol="U", high=107.0, close=104.0, p=103.0),   # missed, closed up from the buy
            line(1, symbol="L", high=104.0, close=101.0, p=103.0),   # missed, closed below the buy: lost
        ])).set_index("symbol")
        self.assertTrue(c.loc["R", "reached"])
        self.assertAlmostEqual(c.loc["R", "result"], 108 / 103 - 1)
        self.assertFalse(c.loc["U", "reached"])
        self.assertAlmostEqual(c.loc["U", "result"], 104 / 103 - 1)
        self.assertFalse(c.loc["U", "lost"])
        self.assertTrue(c.loc["L", "lost"])

    def test_bands_match_edges(self):
        # The same cases as the app's EarlyMoveTest.bandCountsEdgesAtOrBelow.
        self.assertEqual(list(e.band(np.array([0.03, 0.0299, 0.07]), e.BANDS["rise"])), [1, 0, 4])
        self.assertEqual(list(e.band(np.array([-0.005, -0.02, -0.031]), e.BANDS["off"])), [2, 1, 0])


def many(n, day0=0, symbol="S", reached=True, k=30, **kw):
    """[n] candidates on [n] sessions from [day0], one share each, all reaching 8% (or all missing, closing below)."""
    high, close = (108.5, 107.0) if reached else (104.0, 101.0)
    return [line(day0 + i, symbol=f"{symbol}{i}", high=high, close=close, k=k, **kw) for i in range(n)]


class Cells(unittest.TestCase):
    def test_cell_falls_back_under_forty(self):
        # 30 jumpers and 30 others in one rise/pace/off cell: neither level-0 cell has 40, the level-1 cell has 60.
        rows = many(30, jumper=1) + many(30, day0=100, symbol="T", jumper=0)
        c = e.candidates(store(rows))
        cells = e.cells(c)
        self.assertFalse(any(level == 0 for level, _ in cells))
        level, key = e.lookup(cells, c.iloc[0])
        self.assertEqual(level, 1)
        self.assertEqual(cells[(level, key)]["n"], 60)

    def test_cell_alerts_on_half_reached_and_a_point(self):
        rows = many(25, reached=True) + many(25, day0=50, symbol="M", reached=False)
        cell = next(iter(e.cells(e.candidates(store(rows))).values()))
        self.assertAlmostEqual(cell["hit"], 0.5)
        # Reached: +4.85% from 103 to 108; missed: −1.94%; mean ≈ +1.45%.
        self.assertTrue(cell["alert"])


class Check(unittest.TestCase):
    def test_check_counts_first_alert_per_share_day(self):
        learn = many(60, k=30) + many(60, day0=0, symbol="Q", k=45)
        test = [line(200 + i, symbol=f"X{i}", high=108.5, close=107.0, k=30) for i in range(30)]
        # The same shares on the same days, again at 45 minutes: one alert each, not two.
        test += [line(200 + i, symbol=f"X{i}", high=108.5, close=107.0, k=45) for i in range(30)]
        # A third of 90 sessions is 30: learn on 0..59, test on 200..229.
        out = e.check(e.candidates(store(learn + test)))
        self.assertEqual(out["alerts"], 30)
        self.assertTrue(out["passes"])

    def test_bar_needs_thirty_alerts(self):
        # 58 + 29 sessions: the latest third is the 29.
        learn = many(58)
        test = [line(200 + i, symbol=f"X{i}", high=108.5, close=107.0) for i in range(29)]
        out = e.check(e.candidates(store(learn + test)))
        self.assertEqual(out["alerts"], 29)
        self.assertFalse(out["passes"])


class Store(unittest.TestCase):
    def test_merge_keeps_400_and_fresh_wins(self):
        old = store([line(d, rise=0.01) for d in range(400)])
        fresh = store([line(399, high=110.0, rise=0.03), line(400)])
        merged = e.merge(old, fresh)
        self.assertEqual(merged.day.nunique(), 400)
        self.assertEqual(merged.day.min(), 1)
        self.assertEqual(float(merged.loc[merged.day == 399, "high"].iloc[0]), 110.0)

    def test_merge_blanks_snapshots_that_never_rose_two_percent(self):
        merged = e.merge(None, store([line(1, rise=0.01, p=101.0), line(1, symbol="B")]))
        a = merged[merged.symbol == "A"].iloc[0]
        self.assertTrue(np.isnan(a["p30"]))
        self.assertAlmostEqual(a["lh_chg"], 0.01)
        self.assertFalse(np.isnan(merged[merged.symbol == "B"].iloc[0]["p30"]))


class Table(unittest.TestCase):
    def test_table_lists_cells_with_their_level_and_key(self):
        rows = many(60) + [line(200 + i, symbol=f"X{i}", high=108.5, close=107.0) for i in range(30)]
        t = e.table(store(rows))
        self.assertEqual(t["version"], 1)
        self.assertEqual(t["checkpoints"], e.CHECKPOINTS)
        self.assertEqual(t["sessions"], 90)
        levels = sorted({c["level"] for c in t["cells"]})
        self.assertEqual(levels, [0, 1, 2, 3])
        top = [c for c in t["cells"] if c["level"] == 0][0]
        self.assertEqual(len(top["key"]), 4)
        self.assertEqual(top["k"], 30)

    def test_the_five_minute_checkpoints_come_first(self):
        self.assertEqual(e.CHECKPOINTS[:5], [5, 10, 15, 20, 30])
        self.assertEqual(e.CHECKPOINTS[-1], 180)

    def test_an_old_store_without_the_early_checkpoints_still_merges(self):
        old = store([line(1)]).drop(columns=[f"{f}{k}" for k in (5, 10, 15, 20) for f in e.FIELDS])
        merged = e.merge(old, store([line(2, k=5, p=102.5)]))
        self.assertEqual(sorted(merged.day), [1, 2])
        self.assertTrue(np.isnan(merged.loc[merged.day == 1, "p5"].iloc[0]))
        self.assertAlmostEqual(float(merged.loc[merged.day == 2, "p5"].iloc[0]), 102.5)

    def test_the_table_tells_how_each_time_did(self):
        rows = many(60) + [line(200 + i, symbol=f"X{i}", high=108.5, close=107.0) for i in range(30)]
        rows += [line(100 + i, symbol=f"F{i}", high=103.0, close=101.0, k=5, p=102.2) for i in range(10)]
        t = e.table(store(rows))
        times = {x["k"]: x for x in t["times"]}
        self.assertEqual([x["k"] for x in t["times"]], e.CHECKPOINTS)
        self.assertEqual(times[5]["n"], 10)
        self.assertEqual(times[5]["hit"], 0.0)
        self.assertEqual(times[30]["n"], 90)
        self.assertEqual(times[10]["n"], 0)
        self.assertIsNone(times[10]["hit"])
        self.assertEqual(times[30]["alerts"], 30)  # the check's alerts raised at this time
        self.assertEqual(times[30]["alert_hit"], 1.0)
        self.assertEqual(times[5]["alerts"], 0)

    def test_empty_store_has_no_table(self):
        self.assertIsNone(e.table(store([line(1, cand=0)])))


if __name__ == "__main__":
    unittest.main()
