# Tests of learner/frames.py: the candles' store and the comparison that keeps a candle only when it helps.
import os
import sys
import tempfile
import unittest

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import frames as fr  # noqa: E402


def candles(rows):
    """A candles file: (symbol, day, {column: value}) each."""
    out = []
    for sym, day, values in rows:
        r = {"symbol": sym, "market": "NSE", "day": day}
        r.update({c: np.nan for c in fr.INTRADAY_COLS})
        r.update(values)
        out.append(r)
    return pd.DataFrame(out)


def window(start, named, hit, lost, mean=0.0):
    return {"from": start, "to": start, "named": named, "hit": hit, "lost": lost, "mean": mean}


class Store(unittest.TestCase):
    def test_a_fresh_measure_wins_and_a_blank_keeps_the_old(self):
        store = candles([("A", 1, {"m5_trend": 0.1, "m5_vol": 2.0}), ("A", 2, {"m5_trend": 0.2})])
        fresh = candles([("A", 2, {"m5_trend": 0.25}), ("A", 1, {"m5_trend": 0.15}), ("A", 3, {"m1_last": 0.01})])
        m = fr.merge(store, fresh).set_index("day")
        self.assertAlmostEqual(m.loc[1, "m5_trend"], 0.15)
        self.assertAlmostEqual(m.loc[1, "m5_vol"], 2.0)  # the fresh file had no value: the kept one stays
        self.assertAlmostEqual(m.loc[2, "m5_trend"], 0.25)
        self.assertAlmostEqual(m.loc[3, "m1_last"], 0.01)

    def test_the_store_keeps_its_latest_sessions(self):
        fresh = candles([("A", d, {"m5_trend": d}) for d in range(10)])
        self.assertEqual(sorted(fr.merge(None, fresh, keep=4).day), [6, 7, 8, 9])

    def test_the_rows_are_filled_on_share_and_session(self):
        rows = pd.DataFrame({"symbol": ["A", "A", "B"], "market": ["NSE"] * 3, "day": [1, 2, 1], "chg1": [0.0] * 3})
        filled = fr.fill(rows, candles([("A", 2, {"h1_trend": 0.3})]))
        self.assertEqual(len(filled), 3)
        got = filled.set_index(["symbol", "day"]).h1_trend
        self.assertAlmostEqual(float(got.loc[("A", 2)]), 0.3, places=5)
        self.assertTrue(np.isnan(got.loc[("A", 1)]) and np.isnan(got.loc[("B", 1)]))

    def test_merge_writes_the_store_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            src, store = os.path.join(tmp, "frames.csv.gz"), os.path.join(tmp, "store.csv.gz")
            candles([("A", 5, {"m30_pos": 0.5})]).to_csv(src, index=False, compression="gzip")
            sys.argv = ["frames.py", "merge", src, store]
            self.assertEqual(fr.main(), 0)
            self.assertAlmostEqual(float(fr.read(store).m30_pos.iloc[0]), 0.5)


class Coverage(unittest.TestCase):
    def rows(self):
        days = np.repeat(np.arange(10), 4)
        d = pd.DataFrame({"symbol": list("ABCD") * 10, "market": "NSE", "day": days})
        d["m5_trend"] = np.where(days >= 6, 0.1, np.nan)
        d.loc[(d.day == 8) & (d.symbol != "A"), "m5_trend"] = np.nan  # one share of four: not covered
        return d

    def test_a_session_counts_when_half_its_rows_carry_the_candle(self):
        self.assertEqual(list(fr.covered_days(self.rows(), "m5")), [6, 7, 9])
        self.assertEqual(list(fr.covered_days(self.rows(), "h1")), [])
        self.assertEqual(fr.coverage(self.rows())["m5"], 3)

    def test_a_window_needs_cover_through_it_and_before_it(self):
        days = np.arange(400)
        cover = days[100:]
        self.assertTrue(fr.usable(days, 300, 363, 290, cover))
        self.assertFalse(fr.usable(days, 200, 263, 190, cover))  # only 90 covered sessions to learn from
        self.assertFalse(fr.usable(days, 50, 113, 40, cover))  # the window itself not covered
        self.assertTrue(fr.usable(days, 50, 113, 40, None))  # the base: every window


class Choose(unittest.TestCase):
    base = {"windows": [window("w1", 100, 0.30, 0.50), window("w2", 100, 0.40, 0.40), window("w3", 100, 0.20, 0.60)]}

    def test_the_best_helping_candle_is_kept_and_judged_on_its_own_windows(self):
        results = {
            "w1": {"windows": [window("w1", 100, 0.33, 0.50), window("w2", 100, 0.43, 0.40), window("w3", 100, 0.23, 0.60)]},
            "h1": {"windows": [window("w1", 100, 0.36, 0.50), window("w2", 100, 0.45, 0.39)]},  # +5.5 on its two
            "m5": {"windows": []},
        }
        table, kept = fr.choose(self.base, results, {"w1": 1000, "h1": 490, "m5": 60})
        self.assertEqual(kept, ["h1"])
        rows = {r["frame"]: r for r in table}
        self.assertEqual(rows["h1"]["status"], "kept")
        self.assertAlmostEqual(rows["h1"]["base_hit"], 0.35)  # the base on w1 and w2 alone
        self.assertEqual(rows["w1"]["status"], "better")
        self.assertEqual(rows["m5"]["status"], "waiting")
        self.assertEqual(rows["m5"]["sessions"], 60)
        self.assertEqual(rows["m5"]["needed"], fr.NEEDED)
        self.assertEqual([r["frame"] for r in table], fr.FRAMES + [fr.ALL])

    def test_more_losses_or_too_small_a_gain_keep_nothing(self):
        results = {
            "w1": {"windows": [window("w1", 100, 0.40, 0.55)]},  # +10 reached, but +5 lost
            "h4": {"windows": [window("w1", 100, 0.31, 0.50)]},  # +1 only
            "h1": {"windows": [window("w1", 10, 0.90, 0.0)]},  # too few names
        }
        table, kept = fr.choose(self.base, results, {})
        self.assertEqual(kept, [])
        self.assertEqual({r["frame"]: r["status"] for r in table if r["frame"] in results},
                         {"w1": "no_gain", "h4": "no_gain", "h1": "no_gain"})

    def test_all_together_keeps_every_comparable_candle(self):
        results = {"w1": {"windows": [window("w1", 100, 0.32, 0.50)]},
                   fr.ALL: {"windows": [window("w1", 100, 0.36, 0.49)]}}
        _, kept = fr.choose(self.base, results, {}, frames_in_all=["w1", "h1", "h4"])
        self.assertEqual(kept, ["w1", "h1", "h4"])

    def test_no_base_waits(self):
        table, kept = fr.choose(None, {"w1": {"windows": [window("w1", 100, 0.5, 0.1)]}}, {})
        self.assertEqual(kept, [])
        self.assertTrue(all(r["status"] == "waiting" for r in table))


if __name__ == "__main__":
    unittest.main()
