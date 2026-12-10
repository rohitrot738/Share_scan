# Tests of learner/signs.py (no learning, no network):  python3 -I learner/test_signs.py
import os
import sys
import unittest

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import signs as sg  # noqa: E402


def pool(sessions, per_session, seed=1, planted=None, noise=0.15):
    """Rows of a pool: [sessions] sessions of [per_session] shares; with [planted] (lift), shares whose "chg5" is in
    the top third reach the target far more often, before and after any cut."""
    rng = np.random.default_rng(seed)
    n = sessions * per_session
    d = pd.DataFrame({
        "day": np.repeat(np.arange(sessions), per_session),
        "chg5": rng.normal(0, 1, n),
        "rsi": rng.normal(50, 10, n),
        "locked": False,
    })
    p = np.full(n, noise)
    if planted is not None:
        p = np.where(d.chg5 > np.quantile(d.chg5, 2 / 3), noise + planted, noise)
    hit = rng.random(n) < p
    d["best"] = np.where(hit, 0.06, rng.uniform(0, 0.04, n))
    d["end"] = np.where(hit, 0.03, rng.normal(-0.01, 0.02, n))
    return d


class Holds(unittest.TestCase):
    def test_every_sign_must_hold_and_a_blank_fails(self):
        d = pd.DataFrame({"spikes60": [3, 4, 2, np.nan], "range": [0.05, 0.02, 0.09, 0.09]})
        self.assertEqual(list(sg.holds(d, [["spikes60", ">=", 3], ["range", ">=", 0.05]])), [True, False, False, False])

    def test_a_code_the_rows_lack_fails_every_row(self):
        d = pd.DataFrame({"spikes60": [3, 4]})
        self.assertEqual(list(sg.holds(d, [["spikes60", ">=", 3], ["deals5", ">=", 1]])), [False, False])

    def test_no_signs_hold_everywhere(self):
        self.assertEqual(list(sg.holds(pd.DataFrame({"x": [1, 2]}), [])), [True, True])

    def test_the_base_signs_are_the_users_four(self):
        self.assertEqual(sg.BASE, [["spikes60", ">=", 3], ["since_spike", "<=", 10], ["vol1_50", ">=", 1.0],
                                   ["range", ">=", 0.05]])


class Common(unittest.TestCase):
    def test_finds_what_the_risers_had_and_survives_a_flat_code(self):
        rng = np.random.default_rng(3)
        n = 4000
        d = pd.DataFrame({"since_spike": rng.integers(0, 60, n).astype(float), "rsi": rng.normal(50, 10, n),
                          "score": np.full(n, 70.0)})
        best = pd.Series(rng.uniform(0, 0.015, n))
        risers = d.since_spike < 10
        best[risers] = rng.uniform(0.02, 0.08, risers.sum())
        out = sg.common(d, best, most=2)
        self.assertEqual(set(out), {"2", "3", "5"})
        top = out["2"][0]
        self.assertEqual(top[0], "since_spike")
        self.assertLess(top[1], top[2])  # risers' median below the rest's
        self.assertTrue(all(row[0] != "score" for rows in out.values() for row in rows))


class Search(unittest.TestCase):
    def test_a_sign_that_holds_on_unseen_sessions_is_added(self):
        d = pool(500, 40, planted=0.25)
        out = sg.search(d, 0.05)
        self.assertGreaterEqual(len(out["added"]), 1)
        code, op, value = out["added"][0]
        self.assertEqual((code, op), ("chg5", ">="))

    def test_noise_adds_nothing(self):
        out = sg.search(pool(500, 40, seed=2), 0.05)
        self.assertEqual(out["added"], [])
        self.assertIsNotNone(out["tried"])

    def test_too_few_sessions_add_nothing(self):
        out = sg.search(pool(300, 40, planted=0.25), 0.05)
        self.assertEqual(out, {"added": [], "tried": None})

    def test_a_sign_that_leaves_fewer_than_five_names_a_session_is_not_added(self):
        out = sg.search(pool(500, 6, planted=0.25), 0.05)
        self.assertEqual(out["added"], [])

    def test_locked_shares_are_left_out(self):
        d = pool(500, 40, planted=0.25)
        d["locked"] = True
        self.assertEqual(sg.search(d, 0.05), {"added": [], "tried": None})


class Since(unittest.TestCase):
    def test_a_sign_kept_from_last_week_keeps_its_date(self):
        previous = [["chg5", ">=", 0.4, "2026-12-05"], ["rsi", "<=", 60, "2026-11-28"]]
        out = sg.keep_since([["chg5", ">=", 0.5], ["gap", ">=", 0.01]], previous, "2026-12-12")
        self.assertEqual(out, [["chg5", ">=", 0.5, "2026-12-05"], ["gap", ">=", 0.01, "2026-12-12"]])

    def test_nothing_kept(self):
        self.assertEqual(sg.keep_since([["chg5", ">=", 0.5]], None, "2026-12-12"), [["chg5", ">=", 0.5, "2026-12-12"]])


class Events(unittest.TestCase):
    def test_the_event_codes_are_the_rows_event_numbers(self):
        import events as ev
        self.assertEqual(list(sg.EVENT_CODES), list(ev.CODES))
        self.assertEqual(sg.FLAGS, set(ev.FILING_CODES))
        self.assertTrue(sg.FLAGS <= sg.WHOLE)

    def test_a_code_blank_on_most_sessions_is_not_searched(self):
        d = pool(500, 40, planted=0.25)
        d["fil_any5"] = np.where(d.chg5 > np.quantile(d.chg5, 2 / 3), 2.0, 0.0)
        d.loc[d.day < 300, "fil_any5"] = np.nan  # the source began late
        self.assertFalse(sg.covers(d, "fil_any5"))
        self.assertTrue(sg.covers(d, "chg5"))
        self.assertFalse(sg.covers(d, "deliv"))  # not in the rows
        out = sg.search(d, 0.05, codes=["fil_any5"])
        self.assertEqual(out, {"added": [], "tried": None})
        d["fil_any5"] = np.where(d.chg5 > np.quantile(d.chg5, 2 / 3), 2.0, 0.0)
        self.assertTrue(sg.covers(d, "fil_any5"))
        self.assertEqual(sg.search(d, 0.05, codes=["fil_any5"])["added"][0][:2], ["fil_any5", ">="])

    def test_a_filing_count_is_compared_as_the_share_with_one(self):
        rng = np.random.default_rng(4)
        n = 4000
        d = pd.DataFrame({"fil_any1": (rng.random(n) < 0.05).astype(float), "rsi": rng.normal(50, 10, n)})
        best = pd.Series(rng.uniform(0, 0.015, n))
        risers = rng.random(n) < 0.2
        d.loc[risers, "fil_any1"] = (rng.random(risers.sum()) < 0.4).astype(float)
        best[risers] = rng.uniform(0.02, 0.08, risers.sum())
        out = sg.common(d, best, codes=["fil_any1", "rsi"])
        row = out["2"][0]
        self.assertEqual(row[0], "fil_any1")
        self.assertEqual(row[4], "share")
        self.assertAlmostEqual(row[1], 0.4, delta=0.05)
        self.assertAlmostEqual(row[2], 0.05, delta=0.02)


if __name__ == "__main__":
    unittest.main()
