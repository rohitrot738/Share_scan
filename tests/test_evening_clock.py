"""The evening clock (clock/evening_clock.py): which jobs an evening has, and that each is started once, at its time
or, when the clock itself starts late, at once."""
import datetime as dt
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "clock"))
import evening_clock as ec  # noqa: E402

IST = ec.IST


def at(y, m, d, hh, mm):
    return dt.datetime(y, m, d, hh, mm, tzinfo=IST)


class Fake:
    """A clock that moves only when slept, and the runs GitHub holds."""

    def __init__(self, start, runs=()):
        self.t = start
        self.runs = list(runs)  # (workflow, created)
        self.slept = 0.0
        self.started = []  # (workflow, when)

    def now(self):
        return self.t

    def sleep(self, seconds):
        self.slept += seconds
        self.t += dt.timedelta(seconds=seconds)

    def ran_since(self, workflow, since):
        return any(w == workflow and c >= since for w, c in self.runs)

    def dispatch(self, workflow):
        self.runs.append((workflow, self.t))
        self.started.append((workflow, self.t))
        return True

    def go(self, dry=False):
        return ec.run(self.now, self.sleep, self.ran_since, self.dispatch, dry=dry, log=lambda *a: None)


class Plan(unittest.TestCase):
    def test_a_weekday_evening_in_order_with_the_late_file_after_midnight(self):
        got = ec.plan(dt.date(2026, 12, 10))  # a Thursday
        self.assertEqual(got, [
            (at(2026, 12, 10, 18, 11), "setups-learn.yml"),
            (at(2026, 12, 10, 18, 41), "sambhavna.yml"),
            (at(2026, 12, 10, 19, 15), "big-money.yml"),
            (at(2026, 12, 10, 20, 7), "cr360-cache.yml"),
            (at(2026, 12, 10, 21, 15), "big-money.yml"),
            (at(2026, 12, 11, 0, 15), "big-money.yml"),
        ])

    def test_a_weekend_evening_has_no_learning(self):
        got = [w for _, w in ec.plan(dt.date(2026, 12, 12))]  # a Saturday
        self.assertEqual(got, ["big-money.yml", "cr360-cache.yml", "big-money.yml", "big-money.yml"])

    def test_the_evening_a_start_serves(self):
        self.assertEqual(ec.evening_of(at(2026, 12, 10, 18, 37)), dt.date(2026, 12, 10))
        self.assertEqual(ec.evening_of(at(2026, 12, 11, 0, 20)), dt.date(2026, 12, 10))
        self.assertEqual(ec.evening_of(at(2026, 12, 11, 9, 30)), dt.date(2026, 12, 10))
        self.assertEqual(ec.evening_of(at(2026, 12, 11, 17, 59)), dt.date(2026, 12, 10))


class Run(unittest.TestCase):
    def test_on_time_each_job_starts_at_its_time_and_a_passed_one_at_once(self):
        f = Fake(at(2026, 12, 10, 18, 37))
        f.go()
        self.assertEqual(f.started, [
            ("setups-learn.yml", at(2026, 12, 10, 18, 37)),
            ("sambhavna.yml", at(2026, 12, 10, 18, 41)),
            ("big-money.yml", at(2026, 12, 10, 19, 15)),
            ("cr360-cache.yml", at(2026, 12, 10, 20, 7)),
            ("big-money.yml", at(2026, 12, 10, 21, 15)),
            ("big-money.yml", at(2026, 12, 11, 0, 15)),
        ])
        self.assertLess(f.slept, ec.LONGEST.total_seconds())

    def test_a_late_start_starts_what_did_not_run_once_and_waits_for_nothing(self):
        f = Fake(at(2026, 12, 11, 9, 30))
        f.go()
        self.assertEqual([w for w, _ in f.started], ["setups-learn.yml", "sambhavna.yml", "big-money.yml",
                                                     "cr360-cache.yml"])
        self.assertEqual(f.slept, 0)

    def test_what_already_ran_is_not_started_again(self):
        ran = [("setups-learn.yml", at(2026, 12, 10, 18, 39)), ("sambhavna.yml", at(2026, 12, 10, 18, 41)),
               ("big-money.yml", at(2026, 12, 10, 19, 15)), ("cr360-cache.yml", at(2026, 12, 10, 20, 7)),
               ("big-money.yml", at(2026, 12, 10, 21, 16)), ("big-money.yml", at(2026, 12, 11, 0, 15))]
        f = Fake(at(2026, 12, 11, 9, 30), ran)
        f.go()
        self.assertEqual(f.started, [])
        g = Fake(at(2026, 12, 10, 18, 37), [("setups-learn.yml", at(2026, 12, 10, 18, 20))])
        g.go()
        self.assertNotIn("setups-learn.yml", [w for w, _ in g.started])

    def test_a_run_from_before_the_time_does_not_count(self):
        f = Fake(at(2026, 12, 10, 21, 0), [("big-money.yml", at(2026, 12, 10, 19, 15)),
                                           ("setups-learn.yml", at(2026, 12, 10, 18, 11)),
                                           ("sambhavna.yml", at(2026, 12, 10, 18, 41)),
                                           ("cr360-cache.yml", at(2026, 12, 10, 20, 7))])
        f.go()
        self.assertEqual(f.started, [("big-money.yml", at(2026, 12, 10, 21, 15)),
                                     ("big-money.yml", at(2026, 12, 11, 0, 15))])

    def test_a_dry_run_neither_waits_nor_starts(self):
        f = Fake(at(2026, 12, 10, 18, 37))
        f.go(dry=True)
        self.assertEqual((f.started, f.slept), ([], 0))

    def test_a_start_that_fails_is_reported_and_the_rest_still_start(self):
        f = Fake(at(2026, 12, 11, 9, 30))
        real = f.dispatch
        f.dispatch = lambda w: False if w == "sambhavna.yml" else real(w)
        failed = f.go()
        self.assertEqual(failed, ["sambhavna.yml"])
        self.assertIn("cr360-cache.yml", [w for w, _ in f.started])


if __name__ == "__main__":
    unittest.main()
