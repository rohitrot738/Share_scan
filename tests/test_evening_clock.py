"""The evening bot (clock/evening_clock.py): which jobs an evening has; that each starts once, at its time or, when
no tick came then, at the next; and that a failed job is run again once and, failing again, raises an issue that
closes when it next succeeds."""
import datetime as dt
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "clock"))
import evening_clock as ec  # noqa: E402

IST = ec.IST
TICK = ec.TICK_MINUTES
EVENING = ec.EVENING_MINUTES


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

    def go(self, within=TICK, dry=False):
        return ec.run(self.now, self.sleep, self.ran_since, self.dispatch, within=within, dry=dry,
                      log=lambda *a: None)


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


class Ticks(unittest.TestCase):
    def test_a_tick_starts_a_passed_job_at_once_and_waits_only_for_one_due_soon(self):
        f = Fake(at(2026, 12, 10, 18, 37))
        f.go()
        self.assertEqual(f.started, [("setups-learn.yml", at(2026, 12, 10, 18, 37)),
                                     ("sambhavna.yml", at(2026, 12, 10, 18, 41))])
        self.assertEqual(f.slept, 4 * 60)

    def test_ticks_through_the_evening_start_each_job_once_at_its_time(self):
        f = Fake(at(2026, 12, 10, 17, 4), [("big-money.yml", at(2026, 12, 10, 0, 15))])  # the night before
        while f.t < at(2026, 12, 11, 2, 0):
            before = f.t
            f.go()
            f.t = before + dt.timedelta(minutes=15) if f.t < before + dt.timedelta(minutes=15) else f.t
        self.assertEqual(f.started, [
            ("setups-learn.yml", at(2026, 12, 10, 18, 11)),
            ("sambhavna.yml", at(2026, 12, 10, 18, 41)),
            ("big-money.yml", at(2026, 12, 10, 19, 15)),
            ("cr360-cache.yml", at(2026, 12, 10, 20, 7)),
            ("big-money.yml", at(2026, 12, 10, 21, 15)),
            ("big-money.yml", at(2026, 12, 11, 0, 15)),
        ])

    def test_a_late_tick_starts_what_did_not_run_once_and_waits_for_nothing(self):
        f = Fake(at(2026, 12, 11, 9, 30))
        f.go()
        self.assertEqual([w for w, _ in f.started], ["setups-learn.yml", "sambhavna.yml", "big-money.yml",
                                                     "cr360-cache.yml"])
        self.assertEqual(f.slept, 0)

    def test_an_evening_too_long_gone_is_left(self):
        f = Fake(at(2026, 12, 11, 13, 0))  # 18:41 was over 18 hours ago
        f.go()
        self.assertEqual([w for w, _ in f.started], ["big-money.yml", "cr360-cache.yml"])

    def test_what_already_ran_is_not_started_again(self):
        ran = [("setups-learn.yml", at(2026, 12, 10, 18, 39)), ("sambhavna.yml", at(2026, 12, 10, 18, 41)),
               ("big-money.yml", at(2026, 12, 10, 19, 15)), ("cr360-cache.yml", at(2026, 12, 10, 20, 7)),
               ("big-money.yml", at(2026, 12, 10, 21, 16)), ("big-money.yml", at(2026, 12, 11, 0, 15))]
        f = Fake(at(2026, 12, 11, 9, 30), ran)
        f.go()
        self.assertEqual(f.started, [])

    def test_a_run_from_before_the_time_does_not_count(self):
        f = Fake(at(2026, 12, 10, 21, 0), [("big-money.yml", at(2026, 12, 10, 19, 15)),
                                           ("setups-learn.yml", at(2026, 12, 10, 18, 11)),
                                           ("sambhavna.yml", at(2026, 12, 10, 18, 41)),
                                           ("cr360-cache.yml", at(2026, 12, 10, 20, 7))])
        f.go()
        self.assertEqual(f.started, [("big-money.yml", at(2026, 12, 10, 21, 15))])

    def test_a_start_by_hand_can_wait_out_the_whole_evening(self):
        f = Fake(at(2026, 12, 10, 18, 37))
        f.go(within=EVENING)
        self.assertEqual(len(f.started), 6)
        self.assertEqual(f.started[-1], ("big-money.yml", at(2026, 12, 11, 0, 15)))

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


def evening_ran(evening):
    """Every job of the evening of [evening] as run at its time."""
    return [(w, due) for due, w in ec.plan(evening)]


class Relay(unittest.TestCase):
    """A run that stays awake, ticks every 15 minutes itself, and keeps its successor queued."""

    def go(self, f, minutes, successor=None):
        queued = [] if successor is None else successor
        ticks = []

        def tick(within):
            ticks.append((f.t, within))
            f.go(within=within)
        ec.relay(f.now, f.sleep, tick, lambda: bool(queued), lambda: queued.append(f.t) or True, minutes,
                 log=lambda *a: None)
        return ticks, queued

    def test_it_ticks_every_15_minutes_for_its_time_and_queues_one_successor(self):
        f = Fake(at(2026, 12, 10, 12, 0))
        ticks, queued = self.go(f, 60)
        self.assertEqual([t for t, _ in ticks], [at(2026, 12, 10, 12, 0), at(2026, 12, 10, 12, 15),
                                                 at(2026, 12, 10, 12, 30), at(2026, 12, 10, 12, 45)])
        self.assertEqual(queued, [at(2026, 12, 10, 12, 0)])

    def test_it_never_outlives_its_time(self):
        f = Fake(at(2026, 12, 10, 17, 55), evening_ran(dt.date(2026, 12, 9)))  # 18:11 is due 16 minutes after the end
        ticks, _ = self.go(f, 15)
        self.assertLessEqual(f.t, at(2026, 12, 10, 18, 10))
        self.assertEqual(f.started, [])
        self.assertTrue(all(within <= 15 for _, within in ticks))

    def test_one_relay_after_another_starts_each_job_at_its_time(self):
        f = Fake(at(2026, 12, 10, 9, 7), evening_ran(dt.date(2026, 12, 9)))
        while f.t < at(2026, 12, 11, 2, 0):
            self.go(f, ec.RELAY_MINUTES, successor=[])
        self.assertEqual(f.started, [
            ("setups-learn.yml", at(2026, 12, 10, 18, 11)),
            ("sambhavna.yml", at(2026, 12, 10, 18, 41)),
            ("big-money.yml", at(2026, 12, 10, 19, 15)),
            ("cr360-cache.yml", at(2026, 12, 10, 20, 7)),
            ("big-money.yml", at(2026, 12, 10, 21, 15)),
            ("big-money.yml", at(2026, 12, 11, 0, 15)),
        ])

    def test_a_successor_that_could_not_be_queued_is_tried_again_at_the_next_tick(self):
        f = Fake(at(2026, 12, 10, 12, 0))
        tries = []
        ec.relay(f.now, f.sleep, lambda within: None, lambda: len(tries) >= 2,
                 lambda: tries.append(f.t) or len(tries) >= 2, 45, log=lambda *a: None)
        self.assertEqual(tries, [at(2026, 12, 10, 12, 0), at(2026, 12, 10, 12, 15)])

    def test_trouble_with_github_does_not_stop_the_ticks(self):
        f = Fake(at(2026, 12, 10, 12, 0))
        ticks = []

        def broken():
            raise OSError("GitHub did not answer")

        def tick(within):
            ticks.append(f.t)
            if len(ticks) == 1:
                raise RuntimeError("runs: 502")
        ec.relay(f.now, f.sleep, tick, broken, broken, 30, log=lambda *a: None)
        self.assertEqual(ticks, [at(2026, 12, 10, 12, 0), at(2026, 12, 10, 12, 15)])

    def test_a_relay_fits_in_a_github_job_with_room_to_spare(self):
        self.assertLessEqual(ec.RELAY_MINUTES + ec.TICK_MINUTES, 340)  # the job may run 355 minutes


class Successor(unittest.TestCase):
    """Which runs of the bot count as the one queued behind this run."""

    def has(self, runs):
        real_get, real_env = ec._get, dict(os.environ)
        ec._get = lambda path: {"workflow_runs": runs}
        os.environ.update(GITHUB_RUN_ID="7", GITHUB_REPOSITORY="o/r")
        try:
            return ec._has_successor()
        finally:
            ec._get = real_get
            os.environ.clear()
            os.environ.update(real_env)

    def test_a_run_by_hand_or_a_tick_waiting_in_the_queue_counts(self):
        self.assertTrue(self.has([{"id": 8, "event": "workflow_dispatch", "status": "pending"}]))
        self.assertTrue(self.has([{"id": 9, "event": "schedule", "status": "queued"}]))

    def test_this_run_a_pushed_one_and_ones_already_going_or_done_do_not(self):
        self.assertFalse(self.has([{"id": 7, "event": "workflow_dispatch", "status": "queued"},
                                   {"id": 8, "event": "push", "status": "queued"},
                                   {"id": 9, "event": "workflow_dispatch", "status": "in_progress"},
                                   {"id": 10, "event": "schedule", "status": "completed"}]))


def a_run(rid, created, conclusion="failure", attempt=1, status="completed", event="workflow_dispatch"):
    return {"id": rid, "created": created, "status": status, "conclusion": conclusion, "attempt": attempt,
            "event": event, "url": f"https://github.com/o/r/actions/runs/{rid}"}


class Watch:
    """GitHub's runs and the bot's open issues, for look_after."""

    def __init__(self, runs, issues=None):
        self.runs = runs  # workflow → [run]
        self.issues = dict(issues or {})  # workflow → issue number
        self.reran, self.opened, self.closed = [], [], []

    def go(self, now):
        return ec.look_after(now, lambda w: self.runs.get(w, []), self.rerun, lambda: dict(self.issues),
                             self.open_issue, self.close_issue, log=lambda *a: None)

    def rerun(self, run):
        self.reran.append(run["id"])
        return True

    def open_issue(self, workflow, run):
        self.opened.append((workflow, run["id"]))
        self.issues[workflow] = 100 + len(self.opened)
        return True

    def close_issue(self, workflow, number, run):
        self.closed.append((workflow, number, run["id"]))
        del self.issues[workflow]
        return True


class LookAfter(unittest.TestCase):
    NOW = at(2026, 12, 10, 21, 0)

    def test_a_failed_job_is_run_again_once(self):
        w = Watch({"sambhavna.yml": [a_run(1, at(2026, 12, 10, 18, 41))]})
        w.go(self.NOW)
        self.assertEqual((w.reran, w.opened), ([1], []))

    def test_failing_again_it_opens_one_issue(self):
        w = Watch({"sambhavna.yml": [a_run(1, at(2026, 12, 10, 18, 41), attempt=2)]})
        w.go(self.NOW)
        w.go(self.NOW + dt.timedelta(minutes=15))
        self.assertEqual((w.reran, w.opened), ([], [("sambhavna.yml", 1)]))

    def test_a_later_success_closes_the_issue(self):
        w = Watch({"big-money.yml": [a_run(2, at(2026, 12, 10, 21, 15), "success"),
                                     a_run(1, at(2026, 12, 10, 19, 15), attempt=2)]},
                  issues={"big-money.yml": 7})
        w.go(self.NOW)
        self.assertEqual((w.reran, w.opened, w.closed), ([], [], [("big-money.yml", 7, 2)]))

    def test_only_the_latest_run_counts_and_one_still_going_waits(self):
        w = Watch({"cr360-cache.yml": [a_run(3, at(2026, 12, 10, 20, 7), None, status="in_progress"),
                                       a_run(2, at(2026, 12, 9, 20, 7))]})
        w.go(self.NOW)
        self.assertEqual((w.reran, w.opened), ([], []))

    def test_old_cancelled_and_pushed_runs_are_left(self):
        w = Watch({"setups-learn.yml": [a_run(4, at(2026, 12, 9, 18, 11))],  # over a day old
                   "sambhavna.yml": [a_run(5, at(2026, 12, 10, 18, 41), "cancelled")],
                   "big-money.yml": [a_run(6, at(2026, 12, 10, 19, 15), event="push")]})
        w.go(self.NOW)
        self.assertEqual((w.reran, w.opened, w.closed), ([], [], []))

    def test_a_timed_out_job_counts_as_failed(self):
        w = Watch({"cr360-cache.yml": [a_run(8, at(2026, 12, 10, 14, 37), "timed_out")]})
        w.go(self.NOW)
        self.assertEqual(w.reran, [8])

    def test_trouble_with_one_job_does_not_stop_the_others(self):
        w = Watch({"setups-learn.yml": [a_run(9, at(2026, 12, 10, 18, 11))],
                   "sambhavna.yml": [a_run(10, at(2026, 12, 10, 18, 41))]})

        def rerun(run):
            if run["id"] == 9:
                raise OSError("GitHub did not answer")
            w.reran.append(run["id"])
            return True
        w.rerun = rerun
        w.go(self.NOW)
        self.assertEqual(w.reran, [10])


if __name__ == "__main__":
    unittest.main()
