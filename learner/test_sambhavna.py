# Tests of learner/sambhavna.py's own rules (no learning, no network):  python3 -I -m unittest learner/test_sambhavna.py
import math
import os
import sys
import tempfile
import unittest

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import sambhavna as s  # noqa: E402
import signs as sg  # noqa: E402


def frame(rows):
    return pd.DataFrame(rows)


class Naming(unittest.TestCase):
    def test_top_takes_the_surest_of_each_evening(self):
        d = frame([
            {"day": 1, "symbol": "A", "p": 0.9}, {"day": 1, "symbol": "B", "p": 0.5}, {"day": 1, "symbol": "C", "p": 0.7},
            {"day": 2, "symbol": "D", "p": 0.2}, {"day": 2, "symbol": "E", "p": 0.4},
        ])
        named = s.name(d, s.Rule(top=2))
        self.assertEqual(sorted(named.symbol), ["A", "C", "D", "E"])

    def test_floor_leaves_an_evening_with_none(self):
        d = frame([{"day": 1, "symbol": "A", "p": 0.85}, {"day": 1, "symbol": "B", "p": 0.81},
                   {"day": 1, "symbol": "C", "p": 0.95}, {"day": 2, "symbol": "D", "p": 0.79}])
        named = s.name(d, s.Rule(top=2, floor=0.8))
        self.assertEqual(sorted(named.symbol), ["A", "C"])


class Outcomes(unittest.TestCase):
    def test_locked_at_the_upper_limit_is_counted_apart(self):
        d = frame([
            {"best": 0.02, "end": 0.01, "locked": False},   # reached
            {"best": 0.005, "end": 0.003, "locked": False},  # missed, ended up
            {"best": 0.0, "end": -0.02, "locked": False},   # missed, lost
            {"best": 0.0, "end": 0.0, "locked": False},     # missed, flat: a loss (nothing gained, costs paid)
            {"best": 0.0, "end": 0.0, "locked": True},      # could not be bought
        ])
        o = s.outcome(d, 0.01)
        self.assertEqual(o["named"], 4)
        self.assertAlmostEqual(o["hit"], 0.25)
        self.assertAlmostEqual(o["rest_up"], 1 / 3)
        self.assertAlmostEqual(o["lost"], 0.5)
        self.assertAlmostEqual(o["locked"], 0.2)
        self.assertAlmostEqual(o["mean"], (0.01 + 0.003 - 0.02 + 0.0) / 4, places=6)

    def test_none_bought(self):
        self.assertIsNone(s.outcome(frame([{"best": 0.0, "end": 0.0, "locked": True}]), 0.01))

    def test_the_bar(self):
        self.assertTrue(s.meets({"named": 30, "hit": 0.60, "lost": 0.20}))
        self.assertFalse(s.meets({"named": 29, "hit": 0.90, "lost": 0.05}))
        self.assertFalse(s.meets({"named": 100, "hit": 0.59, "lost": 0.10}))
        self.assertFalse(s.meets({"named": 100, "hit": 0.70, "lost": 0.21}))
        self.assertFalse(s.meets(None))


class Locked(unittest.TestCase):
    def test_only_a_lock_above_the_close_is_unbuyable(self):
        d = frame([
            {"n_high1": 0.05, "n_low1": 0.05, "n_open1": 0.05},    # upper limit all day
            {"n_high1": -0.05, "n_low1": -0.05, "n_open1": -0.05},  # lower limit all day: a buy fills
            {"n_high1": 0.03, "n_low1": -0.01, "n_open1": 0.01},   # traded
            {"n_high1": np.nan, "n_low1": np.nan, "n_open1": np.nan},  # not yet traded
        ])
        self.assertEqual(list(s.locked(d)), [True, False, False, False])


class Why(unittest.TestCase):
    def test_reasons_where_the_share_stands_out_today(self):
        today = frame([{"symbol": f"S{i}", "spikes60": i % 3, "since_spike": 999, "range": 0.02, "vol5_50": 1.0,
                        "chg5": 0.0, "chg20": 0.0, "vs_sma20": -0.01, "vs_sma50": -0.01} for i in range(20)])
        today.loc[0, ["spikes60", "since_spike", "range", "vol5_50", "chg5"]] = [4, 3, 0.07, 2.1, 0.09]
        reasons = s.why(today, today.iloc[0])
        self.assertEqual([code for code, _ in reasons], ["spikes60", "since_spike", "range"])
        self.assertEqual(reasons[0][1], 4)
        self.assertLessEqual(len(s.why(today, today.iloc[0], most=5)), 5)

    def test_nothing_stands_out(self):
        today = frame([{"symbol": f"S{i}", "spikes60": 1, "since_spike": 999, "range": 0.02, "vol5_50": 1.0,
                        "chg5": 0.0, "chg20": 0.0, "vs_sma20": -0.01, "vs_sma50": -0.01} for i in range(20)])
        self.assertEqual(s.why(today, today.iloc[0]), [])

    def test_trend_is_one_reason(self):
        today = frame([{"symbol": f"S{i}", "spikes60": 0, "since_spike": 999, "range": 0.02, "vol5_50": 1.0,
                        "chg5": 0.0, "chg20": 0.0, "vs_sma20": -0.01, "vs_sma50": -0.01} for i in range(20)])
        today.loc[0, ["vs_sma20", "vs_sma50"]] = [0.03, 0.08]
        self.assertEqual(s.why(today, today.iloc[0]), [("trend", 1)])


class Buckets(unittest.TestCase):
    def test_past_count_of_a_like_chance(self):
        buckets = [{"lo": 0.8, "named": 40, "hit": 0.9}, {"lo": 0.7, "named": 120, "hit": 0.8}]
        self.assertEqual(s.past(buckets, 0.85, {"named": 400, "hit": 0.7}), {"named": 40, "hit": 0.9})
        self.assertEqual(s.past(buckets, 0.75, {"named": 400, "hit": 0.7}), {"named": 120, "hit": 0.8})

    def test_too_few_like_it_falls_back_to_the_whole_check(self):
        buckets = [{"lo": 0.9, "named": 12, "hit": 1.0}]
        self.assertEqual(s.past(buckets, 0.93, {"named": 400, "hit": 0.7}), {"named": 400, "hit": 0.7})


class Falls(unittest.TestCase):
    """गिरावट: a share likely to fall, sold at the next session's open; its fall is measured from that sale."""

    def test_the_falls_follow_the_rises_with_their_targets(self):
        self.assertEqual(s.ORDER[-3:], ["fall1", "fall5", "fall20"])
        self.assertEqual([(s.TARGETS[t][2], s.TARGETS[t][3]) for t in s.ORDER[-3:]], [(0.05, 1), (0.08, 5), (0.10, 20)])
        self.assertTrue({"n_low5", "n_low20"} <= s.OUTCOMES)  # what came after is never learned from

    def test_a_fall_is_measured_from_selling_at_the_open(self):
        d = s.prepare_outcomes(frame([
            {"day": 1, "n_open1": 0.0, "n_high1": 0.01, "n_low1": -0.06, "n_close1": -0.03, "n_o2h1": 0.01, "n_o2c1": -0.03,
             "n_low5": -0.10, "n_close5": -0.05, "n_low20": -0.12, "n_close20": 0.02},
            {"day": 1, "n_open1": 0.02, "n_high1": 0.03, "n_low1": -0.06, "n_close1": -0.04, "n_o2h1": 0.0098,
             "n_o2c1": -0.0588, "n_low5": -0.06, "n_close5": 0.04, "n_low20": -0.06, "n_close20": 0.04},
        ]))
        one = s.with_outcome(d, "fall1")
        self.assertAlmostEqual(float(one.best.iloc[0]), 0.06, places=5)
        self.assertAlmostEqual(float(one.end.iloc[0]), 0.03, places=5)
        self.assertAlmostEqual(float(one.best.iloc[1]), 1 - 0.94 / 1.02, places=5)  # sold at the open, 2% over the close
        five = s.with_outcome(d, "fall5")
        self.assertAlmostEqual(float(five.best.iloc[0]), 0.10, places=5)
        self.assertAlmostEqual(float(five.end.iloc[0]), 0.05, places=5)
        self.assertAlmostEqual(float(five.end.iloc[1]), 1 - 1.04 / 1.02, places=5)  # ended over the sale: selling cost
        twenty = s.with_outcome(d, "fall20")
        self.assertAlmostEqual(float(twenty.best.iloc[0]), 0.12, places=5)
        self.assertAlmostEqual(float(twenty.end.iloc[0]), -0.02, places=5)

    def test_only_a_lock_at_the_lower_limit_is_unsellable(self):
        d = frame([
            {"n_high1": 0.05, "n_low1": 0.05, "n_open1": 0.05},    # upper limit all day: a sale fills
            {"n_high1": -0.05, "n_low1": -0.05, "n_open1": -0.05},  # lower limit all day: nobody buys from you
            {"n_high1": 0.03, "n_low1": -0.01, "n_open1": 0.01},   # traded
            {"n_high1": np.nan, "n_low1": np.nan, "n_open1": np.nan},  # not yet traded
        ])
        self.assertEqual(list(s.locked_down(d)), [False, True, False, False])
        d = s.prepare_outcomes(d.assign(day=1, n_o2c1=0.0, n_o2h1=0.0))
        self.assertEqual(list(s.with_outcome(d, "fall1").locked), [False, True, False])
        self.assertEqual(list(s.with_outcome(d, "day").locked), [True, False, False])

    def test_a_fall_record_counts_a_sale_that_was_wrong_as_lost(self):
        rows = frame([
            {"symbol": "A", "market": "NSE", "day": 10, "n_open1": 0.0, "n_high1": 0.0, "n_low1": -0.06, "n_o2h1": 0.0,
             "n_o2c1": -0.04},
            {"symbol": "B", "market": "NSE", "day": 10, "n_open1": -0.05, "n_high1": -0.05, "n_low1": -0.05, "n_o2h1": 0.0,
             "n_o2c1": 0.0},
            {"symbol": "C", "market": "NSE", "day": 10, "n_open1": 0.0, "n_high1": 0.02, "n_low1": -0.02, "n_o2h1": 0.02,
             "n_o2c1": 0.01},
            {"symbol": "D", "market": "NSE", "day": 10, "n_open1": 0.0, "n_high1": 0.0, "n_low1": -0.03, "n_o2h1": 0.0,
             "n_o2c1": -0.01},
        ])
        record = [{"session": "1970-01-11", "target": "fall1", "symbol": x, "market": "NSE"} for x in "ABCD"]
        by = {e["symbol"]: e for e in s.update_record(record, s.prepare_outcomes(rows))}
        self.assertEqual(by["A"]["result"], "hit")
        self.assertAlmostEqual(by["A"]["gain"], 0.05)
        self.assertEqual(by["B"]["result"], "locked")  # locked at the lower limit: it could not be sold
        self.assertEqual(by["C"]["result"], "lost")  # it ended over the sale
        self.assertAlmostEqual(by["C"]["gain"], -0.01)
        self.assertEqual(by["D"]["result"], "up")  # fell less than 5% but ended under the sale: the sale still saved 1%
        self.assertAlmostEqual(by["D"]["gain"], 0.01)


class Record(unittest.TestCase):
    def rows(self):
        # Day 10 is the pick's close; its outcomes are known. Day 11's are not yet.
        return frame([
            {"symbol": "A", "market": "NSE", "day": 10, "n_open1": 0.01, "n_high1": 0.03, "n_low1": 0.0, "n_o2h1": 0.0198,
             "n_o2c1": 0.005, "n_high20": 0.02, "n_close20": 0.0},
            {"symbol": "B", "market": "NSE", "day": 10, "n_open1": 0.05, "n_high1": 0.05, "n_low1": 0.05, "n_o2h1": 0.0,
             "n_o2c1": 0.0, "n_high20": 0.2, "n_close20": 0.1},
            {"symbol": "C", "market": "NSE", "day": 10, "n_open1": 0.0, "n_high1": 0.004, "n_low1": -0.03, "n_o2h1": 0.004,
             "n_o2c1": -0.02, "n_high20": np.nan, "n_close20": np.nan},
        ])

    def test_outcomes_are_filled_once_known(self):
        record = [
            {"session": "1970-01-11", "target": "day", "symbol": "A", "market": "NSE"},
            {"session": "1970-01-11", "target": "day", "symbol": "B", "market": "NSE"},
            {"session": "1970-01-11", "target": "day", "symbol": "C", "market": "NSE"},
            {"session": "1970-01-11", "target": "swing", "symbol": "C", "market": "NSE"},
        ]
        done = s.update_record(record, s.prepare_outcomes(self.rows()))
        by = {(e["target"], e["symbol"]): e for e in done}
        self.assertEqual(by[("day", "A")]["result"], "hit")
        self.assertAlmostEqual(by[("day", "A")]["gain"], 0.01)
        self.assertEqual(by[("day", "B")]["result"], "locked")
        self.assertEqual(by[("day", "C")]["result"], "lost")
        self.assertAlmostEqual(by[("day", "C")]["gain"], -0.02)
        self.assertNotIn("result", by[("swing", "C")])  # 20 sessions have not passed

    def test_summary_of_the_last_sessions(self):
        record = [
            {"session": "2026-12-01", "target": "day", "symbol": "A", "result": "hit", "gain": 0.01},
            {"session": "2026-12-01", "target": "day", "symbol": "B", "result": "up", "gain": 0.004},
            {"session": "2026-12-02", "target": "day", "symbol": "C", "result": "lost", "gain": -0.01},
            {"session": "2026-12-02", "target": "day", "symbol": "D", "result": "locked"},
            {"session": "2026-12-03", "target": "day", "symbol": "E"},
            {"session": "2026-11-01", "target": "day", "symbol": "F", "result": "hit", "gain": 0.01},
            {"session": "2026-12-02", "target": "swing", "symbol": "G", "result": "hit", "gain": 0.05},
        ]
        summary = s.record_summary(record, "day", ["2026-12-01", "2026-12-02", "2026-12-03"])
        self.assertEqual(summary["named"], 3)
        self.assertEqual(summary["pending"], 1)
        self.assertAlmostEqual(summary["hit"], 1 / 3)
        self.assertAlmostEqual(summary["rest_up"], 0.5)
        self.assertAlmostEqual(summary["lost"], 1 / 3)
        self.assertAlmostEqual(summary["locked"], 1 / 4)
        self.assertEqual(summary["sessions"], 3)

    def test_a_failing_live_record_hides_a_target_once_it_has_enough(self):
        self.assertTrue(s.live_ok({"named": 29, "hit": 0.1, "lost": 0.8}))
        self.assertFalse(s.live_ok({"named": 30, "hit": 0.5, "lost": 0.1}))
        self.assertTrue(s.live_ok({"named": 30, "hit": 0.7, "lost": 0.1}))


class Shown(unittest.TestCase):
    def test_shown_only_when_check_and_record_pass(self):
        good = {"named": 400, "hit": 0.9, "lost": 0.1}
        self.assertEqual(s.hidden(good, {"named": 5, "hit": 0.0, "lost": 1.0}), None)
        self.assertEqual(s.hidden({"named": 400, "hit": 0.5, "lost": 0.1}, None), "check")
        self.assertEqual(s.hidden(None, None), "check")
        self.assertEqual(s.hidden(good, {"named": 40, "hit": 0.4, "lost": 0.3}), "record")


class CheckDue(unittest.TestCase):
    def kept(self, made="2026-12-05"):
        return {"made": made, "rules": s.rules(), "targets": {t: None for t in s.ORDER}}

    def test_a_recent_check_of_the_same_rules_stands(self):
        self.assertFalse(s.check_due(self.kept(), "2026-12-09", forced=False))

    def test_forced_old_or_missing_reruns(self):
        self.assertTrue(s.check_due(self.kept(), "2026-12-09", forced=True))
        self.assertTrue(s.check_due(self.kept("2026-12-01"), "2026-12-09", forced=False))
        self.assertTrue(s.check_due({}, "2026-12-09", forced=False))

    def test_a_changed_rule_reruns(self):
        kept = self.kept()
        kept["rules"]["swing"] = [3, 0.0, 0.05, 20]
        self.assertTrue(s.check_due(kept, "2026-12-09", forced=False))

    def test_new_news_numbers_rerun_the_check(self):
        kept = {**self.kept(), "events": ["deliv"]}
        self.assertFalse(s.check_due(kept, "2026-12-09", forced=False, events=["deliv"]))
        self.assertTrue(s.check_due(kept, "2026-12-09", forced=False, events=["deliv", "fil_any1"]))
        self.assertTrue(s.check_due(self.kept(), "2026-12-09", forced=False, events=["deliv"]))
        self.assertFalse(s.check_due(self.kept(), "2026-12-09", forced=False))


class Searchable(unittest.TestCase):
    def test_a_news_number_is_searched_tonight_only_when_two_windows_could(self):
        checked = {"windows": [{"events": ["deliv", "fil_any1"]}, {"events": ["deliv"]}, {"events": []}, {}]}
        self.assertEqual(s.searchable(checked), ["deliv"])
        self.assertEqual(s.searchable(None), [])
        self.assertEqual(s.searchable({"windows": [{"events": ["deal_net5"]}]}), [])


class NamedBuckets(unittest.TestCase):
    def test_a_card_counts_only_closes_the_rule_would_have_named(self):
        # Two evenings, three shares each; the rule names the surest one an evening, and both of those reached.
        every = pd.DataFrame({
            "day": [1, 1, 1, 2, 2, 2],
            "p": [0.65, 0.62, 0.61, 0.66, 0.63, 0.60],
            "best": [0.02, 0.0, 0.0, 0.02, 0.0, 0.0],
            "end": [0.01, -0.01, -0.01, 0.01, -0.01, -0.01],
            "locked": [False] * 6,
        })
        b = s.named_buckets(every, s.Rule(top=1), 0.01)
        self.assertEqual(len(b), 1)
        self.assertEqual(b[0]["lo"], 0.6)
        self.assertEqual(b[0]["named"], 2)
        self.assertEqual(b[0]["hit"], 1.0)


class Evening(unittest.TestCase):
    def test_every_checked_target_names_its_shares_shown_or_not(self):
        good = {"named": 400, "hit": 0.9, "lost": 0.1, "buckets": []}
        weak = {"named": 250, "hit": 0.26, "lost": 0.54, "buckets": []}
        checks = {"day": good, "spike1": weak, "month": None}
        asked = []

        def namer(tid, check):
            asked.append(tid)
            return [{"symbol": tid.upper(), "market": "NSE"}]

        out, record = s.evening(["day", "spike1", "month"], checks, [], "2026-12-09", [], namer)
        by = {o["id"]: o for o in out}
        # A target whose check failed still names its shares; it stays hidden, so the app keeps it off the list.
        self.assertEqual(by["spike1"]["hidden"], "check")
        self.assertEqual([p["symbol"] for p in by["spike1"]["picks"]], ["SPIKE1"])
        self.assertIsNone(by["day"]["hidden"])
        # With no check there is nothing to judge the names by: none.
        self.assertEqual(by["month"]["picks"], [])
        self.assertIsNone(by["month"]["check"])
        self.assertEqual(asked, ["day", "spike1"])
        # Each name goes into the track record, so a held target's live figures keep counting.
        self.assertEqual(sorted(e["target"] for e in record), ["day", "spike1"])
        self.assertNotIn("buckets", by["day"]["check"])


BASE_ROW = {"spikes60": 3, "since_spike": 2, "vol1_50": 1.5, "range": 0.06, "chg5": 0.1}


class Jump(unittest.TestCase):
    def test_a_signs_rule_names_every_share_carrying_the_signs_surest_first(self):
        d = frame([
            {"day": 1, "symbol": "A", "p": 0.2, **BASE_ROW},
            {"day": 1, "symbol": "B", "p": 0.4, **BASE_ROW},
            {"day": 1, "symbol": "C", "p": 0.9, **{**BASE_ROW, "spikes60": 2}},  # lacks a base sign
            {"day": 1, "symbol": "D", "p": 0.3, **{**BASE_ROW, "chg5": -0.1}},  # lacks the added sign
            {"day": 1, "symbol": "F", "p": 0.1, **BASE_ROW},
        ])
        rule = s.TARGETS["jump5"][4]
        self.assertEqual(list(s.name(d, rule, [["chg5", ">=", 0.0, "2026-12-05"]]).symbol), ["B", "A", "F"])
        self.assertEqual(list(s.name(d, rule).symbol), ["B", "D", "A", "F"])

    def test_the_jump_target(self):
        best_of, end_of, target, sessions, rule = s.TARGETS["jump5"]
        d = frame([{"n_o2h1": 0.06, "n_o2c1": 0.01}])
        self.assertEqual((float(best_of(d)[0]), float(end_of(d)[0]), target, sessions), (0.06, 0.01, 0.05, 1))
        self.assertTrue(rule.signs)
        self.assertIn("jump5", s.ORDER)

    def test_the_base_signs_are_part_of_the_rules(self):
        before = s.rules()
        old = [list(b) for b in sg.BASE]
        sg.BASE[0] = ["spikes60", ">=", 4]
        try:
            self.assertNotEqual(s.rules(), before)
        finally:
            sg.BASE[:] = old

    def test_the_jump_entry_carries_its_signs_pool_and_top10(self):
        checks = {"jump5": {"named": 900, "hit": 0.2, "lost": 0.58, "passes": False, "windows": [], "buckets": [],
                            "pool": {"named": 1200, "hit": 0.19, "lost": 0.58},
                            "top10": {"named": 600, "hit": 0.24, "lost": 0.55}},
                  "day": {"named": 400, "hit": 0.9, "lost": 0.1, "buckets": []}}
        live = {"added": [["chg5", ">=", 0.02, "2026-12-12"]], "tried": ["rsi", "<=", 60],
                "common": {"2": [["since_spike", 6.0, 30.0, -0.7]], "3": [], "5": []}}
        out, _ = s.evening(["day", "jump5"], checks, [], "2026-12-12", [], lambda tid, c: [], signs=live)
        day, jump = out
        self.assertEqual(jump["hidden"], "check")
        self.assertEqual(jump["top"], 0)
        self.assertEqual(jump["pool"]["hit"], 0.19)
        self.assertEqual(jump["top10"]["named"], 600)
        self.assertNotIn("pool", jump["check"])
        self.assertNotIn("top10", jump["check"])
        self.assertEqual(jump["signs"], {"base": sg.BASE, **{k: live[k] for k in ("added", "tried", "common")}})
        self.assertNotIn("signs", day)

    def test_the_check_names_each_window_by_the_signs_found_before_it(self):
        rng = np.random.default_rng(5)
        days, per = 760, 12
        n = days * per
        d = pd.DataFrame({"day": np.repeat(np.arange(days), per), "symbol": np.tile([f"S{i}" for i in range(per)], days),
                          **{k: np.full(n, v) for k, v in BASE_ROW.items()}})
        d["chg5"] = rng.normal(0, 1, n)
        d.loc[d.index % per == 0, "spikes60"] = 1  # one share a session never in the pool
        hit = rng.random(n) < np.where(d.chg5 > 0.4, 0.45, 0.1)
        d["n_o2h1"] = np.where(hit, 0.06, 0.01)
        d["n_o2c1"] = np.where(hit, 0.03, -0.01)
        d["n_open1"], d["n_high1"], d["n_low1"] = 0.0, 0.06, -0.02
        d["locked"] = False
        seen = []

        def fit_with(train, feats, target):
            seen.append(int(train.day.max()))
            self.assertTrue(bool(s.sg.holds(train, sg.BASE).all()))  # learned on the pool only
            return lambda rows: 1 / (1 + np.exp(-rows["chg5"].to_numpy()))

        c = s.check(d, "jump5", ["chg5"], log=lambda *a: None, fit_with=fit_with)
        self.assertEqual(len(c["windows"]), 4)
        for w, last in zip(c["windows"], seen):
            self.assertIn("signs", w)
            self.assertLess(last, s.iso_day(w["from"]))  # learned only from before the window
        self.assertEqual(c["windows"][0]["signs"][0][:2], ["chg5", ">="])
        self.assertGreater(c["pool"]["named"], c["named"])  # the added sign narrowed the names
        self.assertGreater(c["hit"], c["pool"]["hit"])
        self.assertLessEqual(c["top10"]["named"], c["pool"]["named"])


QUIET_ROW = {"chg1": 0.004, "chg5": -0.01, "range": 0.025, "vol1_50": 0.8}


class Quiet(unittest.TestCase):
    """उछाल से पहले: a share quiet today is named before it moves (the red mark), never once it has run (the yellow)."""

    def test_the_quiet_target_follows_the_jump(self):
        self.assertEqual(s.ORDER[s.ORDER.index("jump5") + 1], "quiet5")
        _, _, target, sessions, rule = s.TARGETS["quiet5"]
        self.assertEqual((target, sessions, rule.top, rule.quiet, rule.signs), (0.08, 5, 5, True, False))

    def test_only_a_share_quiet_today_is_named(self):
        d = frame([
            {"day": 1, "symbol": "SJVN", "p": 0.30, **QUIET_ROW},
            {"day": 1, "symbol": "UPTODAY", "p": 0.90, **{**QUIET_ROW, "chg1": 0.06}},  # rose today: the yellow mark
            {"day": 1, "symbol": "RANUP", "p": 0.80, **{**QUIET_ROW, "chg5": 0.12}},  # ran up this week
            {"day": 1, "symbol": "WIDE", "p": 0.70, **{**QUIET_ROW, "range": 0.07}},  # a wide day
            {"day": 1, "symbol": "BUSY", "p": 0.60, **{**QUIET_ROW, "vol1_50": 2.5}},  # a volume burst
            {"day": 1, "symbol": "FELL", "p": 0.50, **{**QUIET_ROW, "chg1": -0.04}},  # fell today
            {"day": 1, "symbol": "BLANK", "p": 0.95, **{**QUIET_ROW, "vol1_50": float("nan")}},
            {"day": 2, "symbol": "EDGE", "p": 0.10, "chg1": -0.02, "chg5": 0.05, "range": 0.04, "vol1_50": 1.2},
        ])
        named = s.name(d, s.TARGETS["quiet5"][4])
        self.assertEqual(list(named.symbol), ["SJVN", "EDGE"])

    def test_the_pool_is_what_a_rule_learns_from(self):
        d = frame([{"symbol": "Q", "spikes60": 4, "since_spike": 3, **QUIET_ROW}, {"symbol": "R", **QUIET_ROW, "chg1": 0.05},
                   {"symbol": "J", **BASE_ROW, "chg1": 0.05}])
        self.assertEqual(list(s.pool_of(d, s.TARGETS["quiet5"][4]).symbol), ["Q"])  # a past jumper, quiet today
        self.assertEqual(list(s.pool_of(d, s.TARGETS["jump5"][4]).symbol), ["J"])
        self.assertEqual(len(s.pool_of(d, s.TARGETS["day"][4])), 3)

    def test_the_quiet_signs_are_part_of_the_rules(self):
        self.assertEqual(s.rules()["quiet5"][4], s.QUIET)
        before = s.rules()
        old = [list(q) for q in s.QUIET]
        s.QUIET[0] = ["chg1", "<=", 0.03]
        try:
            self.assertNotEqual(s.rules(), before)
        finally:
            s.QUIET[:] = old

    def test_the_check_learns_from_quiet_closes_and_counts_their_pool(self):
        rng = np.random.default_rng(9)
        days, per = 760, 12
        n = days * per
        d = pd.DataFrame({"day": np.repeat(np.arange(days), per), "symbol": np.tile([f"S{i}" for i in range(per)], days),
                          **{k: np.full(n, v) for k, v in QUIET_ROW.items()}})
        d.loc[d.index % 3 == 0, "chg1"] = 0.05  # a third rose today: never in the pool
        d["spikes60"] = rng.integers(0, 5, n)
        hit = rng.random(n) < np.where(d.spikes60 >= 3, 0.4, 0.05)
        d["n_open1"], d["n_high1"], d["n_low1"] = 0.0, 0.03, -0.02
        d["n_high5"] = np.where(hit, 0.10, 0.03)
        d["n_close5"] = np.where(hit, 0.06, -0.01)
        d["n_o2h1"], d["n_o2c1"] = 0.03, 0.0
        d["locked"] = False
        seen = []

        def fit_with(train, feats, target):
            seen.append(len(train))
            self.assertTrue(bool(s.sg.holds(train, s.QUIET).all()))  # learned on quiet closes only
            return lambda rows: rows["spikes60"].to_numpy() / 5 + rng.random(len(rows)) / 100

        c = s.check(d, "quiet5", ["spikes60"], log=lambda *a: None, fit_with=fit_with)
        self.assertEqual(len(c["windows"]), 4)
        self.assertTrue(all(seen))
        self.assertGreater(c["pool"]["named"], c["named"])  # the surest 5 of the quiet ones
        self.assertGreater(c["hit"], c["pool"]["hit"])

    def test_the_blue_is_learned_by_the_quiet_target_alone(self):
        feats = ["chg5", "spikes60"] + s.BLUE
        self.assertEqual(s.feats_for("quiet5", feats), feats)  # learns on the blue, tells on the red
        for tid in ("day", "jump5", "spike1", "fall1"):
            self.assertEqual(s.feats_for(tid, feats), ["chg5", "spikes60"])  # the other tabs learn as before

    def test_the_rows_carry_the_blue(self):
        here = os.path.dirname(os.path.abspath(__file__))
        source = open(os.path.join(here, "SambhavnaRows.kt"), encoding="utf-8").read()
        start = source.index("private val HEADER")
        header = source[start:source.index("\n)", start)]
        for code in s.BLUE:
            self.assertIn(f'"{code}"', header)

    def test_a_quiet_card_tells_of_its_blue(self):
        today = frame([{"symbol": f"S{i}", "blue_days": 10 + i, "blue_w20": 0.20 - i / 100, "blue_pos": i / 10,
                        "spikes60": 0, "since_spike": 999, "vol5_50": 1.0} for i in range(10)])
        row = today.iloc[9]
        reasons = s.why(today, row, codes=s.QUIET_WHY)
        self.assertEqual([c for c, _ in reasons], ["blue_days", "blue_w20", "blue_pos"])
        self.assertEqual(reasons[0][1], 19)

    def test_the_quiet_entry_carries_its_pool_and_signs(self):
        checks = {"quiet5": {"named": 500, "hit": 0.2, "lost": 0.5, "passes": False, "windows": [], "buckets": [],
                             "pool": {"named": 90000, "hit": 0.04, "lost": 0.6}}}
        out, _ = s.evening(["quiet5"], checks, [], "2026-12-22", [], lambda tid, c: [])
        quiet = out[0]
        self.assertEqual(quiet["pool"]["hit"], 0.04)
        self.assertNotIn("pool", quiet["check"])
        self.assertEqual(quiet["quiet"], s.QUIET)


def candle_window(start, named, hit, lost, mean=0.0):
    return {"from": start, "to": start, "named": named, "hit": hit, "lost": lost, "mean": mean}


class Candles(unittest.TestCase):
    """The ten candles: the daily learning is the base, a candle joins a target's learning only once the comparison
    keeps it."""

    def day_rows(self, days=760, per=12, seed=4):
        rng = np.random.default_rng(seed)
        n = days * per
        d = pd.DataFrame({"day": np.repeat(np.arange(days), per), "symbol": np.tile([f"S{i}" for i in range(per)], days),
                          "market": "NSE", "chg5": rng.random(n)})
        d["n_open1"], d["n_high1"], d["n_low1"] = 0.0, 0.03, -0.02
        d["n_o2h1"] = np.where(rng.random(n) < 0.5, 0.02, 0.0)
        d["n_o2c1"] = 0.0
        d["locked"] = False
        return d

    def test_the_daily_learning_leaves_the_candles_out(self):
        d = frame([{"symbol": "A", "market": "NSE", "day": 1, "chg5": 0.1, "w1_trend": 0.2, "m5_vol": 1.0,
                    "blue_days": 3}])
        feats = s.features(d)
        self.assertEqual(feats, ["chg5", "blue_days"])
        self.assertEqual(s.feats_for("day", feats), ["chg5"])
        self.assertEqual(s.feats_for("day", feats, s.fr.cols("w1")), ["chg5"] + s.fr.cols("w1"))
        self.assertEqual(s.feats_for("quiet5", feats, ["w1_trend"]), ["chg5", "blue_days", "w1_trend"])

    def test_the_weekly_setup_conditions_join_only_with_the_week(self):
        # Bits 27-29 of the setup mask are the weekly candle's conditions: compared with the week, not in the base.
        d = frame([{"symbol": "A", "market": "NSE", "day": 1, "chg5": 0.1, "mask": (1 << 27) | (1 << 29) | (1 << 3)}])
        for bit in range(40):
            col = (d["mask"].astype(np.int64).to_numpy() >> bit) & 1
            if col.any():
                d[f"c{bit}"] = col.astype(np.int8)
        feats = s.features(d)
        self.assertIn("c3", feats)
        self.assertNotIn("c27", feats)
        self.assertNotIn("c29", feats)
        self.assertEqual(s.fr.present(d, ["w1"]), ["c27", "c29"])
        # The sign search leaves them out: the phone writes no sign of a setup bit.
        self.assertEqual(s.sign_codes(["w1_trend", "c27", "chg5", "h4_pos"]), ["w1_trend", "h4_pos"])

    def test_a_candle_is_judged_on_the_windows_it_covers(self):
        d = self.day_rows()
        d["w1_trend"] = np.where(d.day >= 400, 0.1, np.nan)
        seen = []

        def fit_with(train, feats, target):
            seen.append(list(feats))
            return lambda rows: rows["chg5"].to_numpy()

        cover = s.fr.covered_days(d, "w1")
        c = s.check(d, "day", ["chg5"], log=lambda *a: None, fit_with=fit_with, extra=["w1_trend"], cover=cover)
        self.assertEqual(len(c["windows"]), 2)  # the two older windows have too little covered before them
        self.assertTrue(all("w1_trend" in f for f in seen))
        base = s.check(d, "day", ["chg5"], log=lambda *a: None, fit_with=fit_with)
        self.assertEqual(len(base["windows"]), 4)
        self.assertEqual([w["from"] for w in c["windows"]], [w["from"] for w in base["windows"][:2]])

    def test_a_candle_without_cover_waits_and_runs_nothing(self):
        d = self.day_rows(days=300)
        called = []
        out = s.compare_frame(d, "m5", ["chg5"], "2026-12-26", tids=["day"],
                              fit_with=lambda *a: called.append(1) or (lambda rows: rows.chg5.to_numpy()))
        self.assertEqual(out["frame"], "m5")
        self.assertEqual(out["sessions"], 0)
        self.assertEqual(out["targets"], {})
        self.assertEqual(called, [])

    def test_a_comparison_checks_each_target_with_the_candle(self):
        d = self.day_rows()
        d["w1_trend"] = 0.1
        out = s.compare_frame(d, "w1", ["chg5"], "2026-12-26", tids=["day"],
                              fit_with=lambda train, feats, target: (lambda rows: rows.chg5.to_numpy()))
        self.assertEqual(out["sessions"], 760)
        self.assertEqual(len(out["targets"]["day"]["windows"]), 4)
        self.assertNotIn("buckets", out["targets"]["day"])
        base = s.compare_frame(d, "base", ["chg5"], "2026-12-26", tids=["day"],
                               fit_with=lambda train, feats, target: (lambda rows: rows.chg5.to_numpy()))
        self.assertEqual(len(base["targets"]["day"]["windows"]), 4)

    def test_all_together_takes_every_comparable_candle(self):
        d = self.day_rows()
        d["w1_trend"] = 0.1
        d["h1_trend"] = np.where(d.day >= 300, 0.2, np.nan)
        d["m5_trend"] = np.where(d.day >= 700, 0.3, np.nan)  # 60 sessions: waits
        out = s.compare_frame(d, "all", ["chg5"], "2026-12-26", tids=["day"],
                              fit_with=lambda train, feats, target: (lambda rows: rows.chg5.to_numpy()))
        self.assertEqual(out["frames"], ["h1", "w1"])
        self.assertEqual(out["sessions"], 460)

    def test_the_comparison_files_make_the_kept_candles(self):
        results = {
            "base": {"frame": "base", "targets": {"day": {"windows": [candle_window("a", 100, 0.30, 0.50)]}}},
            "w1": {"frame": "w1", "sessions": 1000, "targets": {"day": {"windows": [candle_window("a", 100, 0.35, 0.50)]}}},
            "m5": {"frame": "m5", "sessions": 60, "targets": {}},
            "all": {"frame": "all", "sessions": 1000, "frames": ["w1"], "targets": {"day": {"windows": []}}},
        }
        f = s.frames_file(results, "2026-12-26")
        self.assertEqual(f["made"], "2026-12-26")
        self.assertEqual(f["targets"]["day"]["kept"], ["w1"])
        table = {r["frame"]: r for r in f["targets"]["day"]["table"]}
        self.assertEqual(table["m5"]["status"], "waiting")
        self.assertEqual(table["m5"]["sessions"], 60)
        self.assertEqual(s.kept_frames(f), {"day": ["w1"]})
        self.assertEqual(s.kept_frames(None), {})
        self.assertIsNone(s.frames_file({"w1": results["w1"]}, "2026-12-26"))  # no base, no comparison

    def test_new_kept_candles_rerun_the_check(self):
        kept = {"made": "2026-12-05", "rules": s.rules(), "targets": {t: None for t in s.ORDER},
                "frames": {"day": ["w1"]}}
        self.assertFalse(s.check_due(kept, "2026-12-09", forced=False, frames={"day": ["w1"]}))
        self.assertTrue(s.check_due(kept, "2026-12-09", forced=False, frames={"day": ["h1"]}))

    def test_each_entry_carries_its_candle_table(self):
        checks = {"day": {"named": 500, "hit": 0.7, "lost": 0.1, "passes": True, "windows": [], "buckets": []}}
        frames = {"targets": {"day": {"kept": ["w1"], "table": [{"frame": "w1", "status": "kept"}]}}}
        out, _ = s.evening(["day"], checks, [], "2026-12-22", [], lambda tid, c: [], frames=frames)
        self.assertEqual(out[0]["frames"], {"kept": ["w1"], "table": [{"frame": "w1", "status": "kept"}]})
        out, _ = s.evening(["day"], checks, [], "2026-12-22", [], lambda tid, c: [])
        self.assertEqual(out[0]["frames"], {"kept": [], "table": []})

    def test_the_rows_carry_the_weekly_candle(self):
        here = os.path.dirname(os.path.abspath(__file__))
        source = open(os.path.join(here, "SambhavnaRows.kt"), encoding="utf-8").read()
        start = source.index("private val HEADER")
        header = source[start:source.index("\n)", start)]
        for code in s.fr.cols("w1"):
            if code not in s.fr.WEEKLY_SETUP:  # those come from the mask
                self.assertIn(f'"{code}"', header)

    def test_the_store_fills_the_rows_it_loads(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "rows.csv")
            frame([{"symbol": "A", "market": "NSE", "day": 1, "chg1": 2.5, "chg5": 12.0, "range": 0.06, "mask": 0,
                    "n_open1": 0.0, "n_high1": 0.01, "n_low1": -0.01}]).to_csv(path, index=False)
            store = frame([{"symbol": "A", "market": "NSE", "day": 1, "m5_trend": 0.04}])
            d = s.load(path, frames_store=store)
        self.assertAlmostEqual(float(d.m5_trend[0]), 0.04, places=6)


class Load(unittest.TestCase):
    def test_changes_and_the_atr_are_read_as_fractions(self):
        # The rows give the app's changes in percent (12.0 for 12%) and the ATR as a percent of the price; a card's
        # reason and a sign read every change as a fraction.
        with tempfile.TemporaryDirectory() as tmp:
            path = os.path.join(tmp, "rows.csv")
            frame([{"symbol": "A", "market": "NSE", "day": 1, "chg1": 2.5, "chg5": 12.0, "chg20": -4.0, "atr_pct": 3.1,
                    "range": 0.06, "mask": 0, "n_open1": 0.0, "n_high1": 0.01, "n_low1": -0.01}]).to_csv(path, index=False)
            d = s.load(path)
        self.assertAlmostEqual(float(d.chg1[0]), 0.025, places=6)
        self.assertAlmostEqual(float(d.chg5[0]), 0.12, places=6)
        self.assertAlmostEqual(float(d.chg20[0]), -0.04, places=6)
        self.assertAlmostEqual(float(d.atr_pct[0]), 0.031, places=6)
        self.assertAlmostEqual(float(d.range[0]), 0.06, places=6)
        self.assertAlmostEqual(float(d.mkt_chg1[0]), 0.025, places=6)

    def rows_file(self, tmp):
        path = os.path.join(tmp, "rows.csv")
        frame([{"symbol": sym, "market": "NSE", "day": s.iso_day(x), "chg1": 1.0, "chg5": 2.0, "chg20": 3.0,
                "atr_pct": 3.0, "range": 0.06, "mask": 0, "n_open1": 0.0, "n_high1": 0.01, "n_low1": -0.01}
               for x in ("2026-12-07", "2026-12-08", "2026-12-09") for sym in ("A", "B")]).to_csv(path, index=False)
        return path

    def test_the_news_numbers_join_the_rows(self):
        filings = {"v": 1, "spans": [["2026-12-01 00:00", "2026-12-09 18:40"]],
                   "filings": {"A": [["2026-12-09 10:00", "order", "x1"]]}}
        with tempfile.TemporaryDirectory() as tmp:
            d = s.load(self.rows_file(tmp), filings=filings)
        last = d[d.day == s.iso_day("2026-12-09")].set_index("symbol")
        self.assertEqual(float(last.fil_any1["A"]), 1)
        self.assertEqual(float(last.fil_any1["B"]), 0)
        self.assertNotIn("fil_any5", d.columns)  # no evening of it is covered: left out
        self.assertEqual(s.events_in(d), ["fil_any1", "fil_results1"])
        self.assertIn("fil_any1", s.features(d))

    def test_a_number_blank_on_the_latest_session_is_left_out(self):
        market = {"days": {"2026-12-05": {"A": 40.0}, "2026-12-07": {"A": 50.0}}, "none": [], "deals": {},
                  "deals_from": None, "deals_to": None}
        with tempfile.TemporaryDirectory() as tmp:
            d = s.load(self.rows_file(tmp), market=market)
        self.assertNotIn("deliv", d.columns)  # the 8th's file is missing, so the 9th has none
        self.assertEqual(s.events_in(d), [])

    def test_without_stores_the_rows_are_as_before(self):
        with tempfile.TemporaryDirectory() as tmp:
            d = s.load(self.rows_file(tmp))
        self.assertEqual(s.events_in(d), [])


class Industry(unittest.TestCase):
    def rows_file(self, tmp, sectors):
        path = os.path.join(tmp, "rows.csv")
        frame([{"symbol": sym, "market": "NSE", "sector": sec, "day": s.iso_day("2026-12-09"), "chg1": chg, "chg5": 0.0,
                "chg20": 0.0, "atr_pct": 3.0, "range": 0.06, "mask": 0, "n_open1": 0.0, "n_high1": 0.01, "n_low1": -0.01}
               for sym, sec, chg in sectors]).to_csv(path, index=False)
        return path

    def test_industry_numbers_need_three_shares(self):
        with tempfile.TemporaryDirectory() as tmp:
            d = s.load(self.rows_file(tmp, [("A", "Metals", 1.0), ("B", "Metals", 6.0), ("C", "Metals", 2.0),
                                            ("D", "Power", 9.0), ("E", "Power", 1.0), ("F", "", 3.0)]))
        d = d.set_index("symbol")
        self.assertAlmostEqual(float(d.sec_chg1["A"]), 0.02, places=6)
        self.assertAlmostEqual(float(d.sec_up5["A"]), 1 / 3, places=6)
        self.assertAlmostEqual(float(d.vs_sec["B"]), 0.04, places=6)
        self.assertTrue(np.isnan(d.sec_chg1["D"]))  # two Power shares that session: too few
        self.assertTrue(np.isnan(d.sec_chg1["F"]))  # industry unknown

    def test_sector_is_not_a_feature(self):
        with tempfile.TemporaryDirectory() as tmp:
            d = s.load(self.rows_file(tmp, [("A", "Metals", 1.0), ("B", "Metals", 6.0), ("C", "Metals", 2.0)]))
        self.assertNotIn("sector", s.features(d))
        self.assertIn("sec_chg1", s.features(d))

    def test_last_hour_numbers_joined(self):
        day = s.iso_day("2026-12-09")
        intraday = frame([{"symbol": "A", "market": "NSE", "day": day, "lh_chg": 0.012, "lh_vol": 0.3}])
        with tempfile.TemporaryDirectory() as tmp:
            d = s.load(self.rows_file(tmp, [("A", "Metals", 1.0), ("B", "Metals", 6.0), ("C", "Metals", 2.0)]),
                       intraday=intraday)
        d = d.set_index("symbol")
        self.assertAlmostEqual(float(d.lh_chg["A"]), 0.012, places=6)
        self.assertTrue(np.isnan(d.lh_vol["B"]))
        self.assertIn("lh_chg", s.features(d.reset_index()))


def jump_rows():
    """Two sessions of four shares: R rose 9% on the latest, L 10% locked all day, Q 3%; the evening before R carried
    all four base signs and was named by कल 8%."""
    prev, last = s.iso_day("2026-12-17"), s.iso_day("2026-12-18")
    base = {"market": "NSE", "sector": "Metals", "spikes60": 3, "since_spike": 4, "vol1_50": 1.4, "range": 0.06,
            "gap": 0.0, "upper_wick": 0.01, "body": 0.01, "sec_chg1": 0.01, "deliv": 0.4, "deal_net5": 0.0,
            "fil_any1": 0.0, "n_close1": np.nan}
    rows = [
        {**base, "symbol": "R", "day": prev, "chg1": 0.01, "n_close1": 0.09},
        {**base, "symbol": "L", "day": prev, "chg1": 0.0, "spikes60": 0, "n_close1": 0.10},
        {**base, "symbol": "Q", "day": prev, "chg1": 0.0, "n_close1": 0.03},
        {**base, "symbol": "R", "day": last, "chg1": 0.09, "gap": 0.05, "upper_wick": 0.0, "vol1_50": 4.7,
         "fil_any1": 1.0},
        {**base, "symbol": "L", "day": last, "chg1": 0.10, "range": 0.0, "upper_wick": 0.0, "body": 0.0},
        {**base, "symbol": "Q", "day": last, "chg1": 0.03},
    ]
    return frame(rows)


class Jumps(unittest.TestCase):
    def test_chances_rank_highest_first(self):
        today = frame([{"symbol": "A", "market": "NSE", "p": 0.1}, {"symbol": "B", "market": "BSE", "p": 0.3},
                       {"symbol": "C", "market": "NSE", "p": 0.2}])
        self.assertEqual(s.chances_of(today), {"A|NSE": [0.1, 3], "B|BSE": [0.3, 1], "C|NSE": [0.2, 2]})

    def test_riser_shows_the_evening_before(self):
        kept = {"chances": {"2026-12-17": {"R|NSE": [0.31, 4], "L|NSE": [0.02, 900]}}, "log": []}
        record = [{"session": "2026-12-17", "target": "spike1", "symbol": "R", "market": "NSE"},
                  {"session": "2026-12-16", "target": "day", "symbol": "R", "market": "NSE"}]
        out, log = s.jumps(jump_rows(), kept, record, "2026-12-18")
        self.assertEqual([r["symbol"] for r in out["risers"]], ["L", "R"])
        r = {x["symbol"]: x for x in out["risers"]}["R"]
        self.assertEqual(r["chance"], 0.31)
        self.assertEqual(r["rank"], 4)
        self.assertEqual(r["signs"], 4)
        self.assertEqual(r["named"], ["spike1"])
        self.assertAlmostEqual(r["rise"], 0.09)
        self.assertAlmostEqual(r["gap"], 0.05)
        self.assertAlmostEqual(r["vol"], 4.7)
        self.assertTrue(r["at_high"])
        self.assertFalse(r["locked"])
        self.assertEqual(r["filings_day"], 1)
        self.assertEqual(out["count"], 2)
        self.assertEqual(out["caught"], 1)
        self.assertEqual(out["top50"], 1)
        self.assertTrue(out["kept"])
        self.assertEqual(log[-1], {"session": "2026-12-18", "risers": 2, "caught": 1, "top50": 1, "kept": True})

    def test_locked_riser_marked(self):
        out, _ = s.jumps(jump_rows(), None, [], "2026-12-18")
        l = {x["symbol"]: x for x in out["risers"]}["L"]
        self.assertTrue(l["locked"])
        self.assertEqual(l["signs"], 3)

    def test_chance_blank_when_kept_for_another_evening(self):
        kept = {"chances": {"2026-12-16": {"R|NSE": [0.31, 4]}}, "log": []}
        out, log = s.jumps(jump_rows(), kept, [], "2026-12-18")
        r = {x["symbol"]: x for x in out["risers"]}["R"]
        self.assertIsNone(r["chance"])
        self.assertIsNone(r["rank"])
        self.assertFalse(out["kept"])
        self.assertEqual(out["top50"], 0)

    def test_log_keeps_sixty_and_sums_thirty(self):
        old = [{"session": f"2026-09-{d:02d}", "risers": 2, "caught": 1, "top50": 0, "kept": True} for d in range(1, 31)]
        old += [{"session": f"2026-10-{d:02d}", "risers": 3, "caught": 0, "top50": 1, "kept": True} for d in range(1, 31)]
        old += [{"session": "2026-12-18", "risers": 99, "caught": 0, "top50": 0, "kept": False}]  # tonight's again
        out, log = s.jumps(jump_rows(), {"chances": {}, "log": old}, [], "2026-12-18")
        self.assertEqual(len(log), 60)
        self.assertEqual(log[0]["session"], "2026-09-02")
        self.assertEqual(log[-1]["risers"], 2)
        self.assertEqual(out["log30"], {"sessions": 30, "risers": 29 * 3 + 2, "caught": 0, "top50": 29})

    def test_kept_chances_carry_the_evening_before(self):
        kept = {"chances": {"2026-12-17": {"R|NSE": [0.31, 4]}, "2026-12-10": {}}}
        self.assertEqual(s.chances_file(kept, "2026-12-18", "2026-12-17", {"A|NSE": [0.5, 1]}),
                         {"2026-12-17": {"R|NSE": [0.31, 4]}, "2026-12-18": {"A|NSE": [0.5, 1]}})


class Close(unittest.TestCase):
    def test_close_from_the_log_price(self):
        self.assertAlmostEqual(s.close_of({"log_price": math.log(123.45)}), 123.45, places=2)


if __name__ == "__main__":
    unittest.main()
