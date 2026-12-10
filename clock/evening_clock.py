"""The evening clock: starts each of the evening's jobs at its time (IST), by the button that runs a workflow by hand.

GitHub starts scheduled workflows on this repository hours late (3 to 5 hours in October 2026, 7 to 15 in December,
and on some days not at all), while a run asked for by hand starts at once. So the evening's jobs have no schedule
of their own: a Claude scheduled task starts this clock (.github/workflows/evening-clock.yml) at 18:37 IST, and the
clock waits for each job's time and starts it, the last at 00:15. The clock's own GitHub schedule is the fallback for
an evening the task missed; it starts late, and then starts at once only what has not run since its time.

  python clock/evening_clock.py [--dry]     (GH_TOKEN, GITHUB_REPOSITORY; --dry only says what it would do)
"""
import argparse
import datetime as dt
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

IST = dt.timezone(dt.timedelta(hours=5, minutes=30))
# (workflow, time IST, weekdays only); a time before noon belongs to the night after the evening.
SLOTS = (
    ("setups-learn.yml", "18:11", True),
    ("sambhavna.yml", "18:41", True),
    ("big-money.yml", "19:15", False),
    ("cr360-cache.yml", "20:07", False),
    ("big-money.yml", "21:15", False),
    ("big-money.yml", "00:15", False),  # for a file NSE put out late
)
EVENING_FROM = dt.time(18, 0)  # a start from this time on serves today's evening; one before it, yesterday's
LONGEST = dt.timedelta(hours=5, minutes=45)  # how long the clock may wait (its job may run six hours)
TRIES = 3
PAUSE = 20  # seconds between two tries at GitHub


def evening_of(now):
    """The evening a start at [now] (IST) serves."""
    day = now.date()
    return day if now.time() >= EVENING_FROM else day - dt.timedelta(days=1)


def plan(evening):
    """The evening's jobs as [(time, workflow)], in order of time."""
    out = []
    for workflow, hhmm, weekdays in SLOTS:
        if weekdays and evening.weekday() >= 5:
            continue
        hh, mm = map(int, hhmm.split(":"))
        day = evening + dt.timedelta(days=1) if hh < 12 else evening
        out.append((dt.datetime(day.year, day.month, day.day, hh, mm, tzinfo=IST), workflow))
    return sorted(out)


def run(now, sleep, ran_since, dispatch, dry=False, log=print):
    """Waits for each job's time and starts it unless it ran since then; the workflows that could not be started."""
    start = now()
    evening = evening_of(start)
    log(f"evening of {evening}, started {start:%Y-%m-%d %H:%M} IST{' (dry)' if dry else ''}")
    failed = []
    for due, workflow in plan(evening):
        if due - start > LONGEST:
            log(f"{due:%H:%M} {workflow}: past the clock's six hours, left")
            continue
        wait = (due - now()).total_seconds()
        if wait > 0:
            if dry:
                log(f"{due:%H:%M} {workflow}: would wait {wait / 60:.0f} minutes and start it")
                continue
            sleep(wait)
        try:
            if ran_since(workflow, due):
                log(f"{due:%H:%M} {workflow}: ran since its time, not started again")
                continue
            if dry:
                log(f"{due:%H:%M} {workflow}: would start it now")
                continue
            ok = dispatch(workflow)
        except Exception as e:  # GitHub did not answer; the other jobs still start
            log(f"{due:%H:%M} {workflow}: {e!r}")
            ok = False
        log(f"{due:%H:%M} {workflow}: {'started' if ok else 'COULD NOT START'} at {now():%H:%M}")
        if not ok:
            failed.append(workflow)
    return failed


# ---- GitHub ----

def _api(method, path, body=None):
    req = urllib.request.Request(
        "https://api.github.com" + path, method=method,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Authorization": f"Bearer {os.environ['GH_TOKEN']}", "Accept": "application/vnd.github+json",
                 "X-GitHub-Api-Version": "2022-11-28", "Content-Type": "application/json"})
    for attempt in range(TRIES):
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                return r.status, r.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as e:
            if e.code < 500 or attempt == TRIES - 1:
                return e.code, e.read().decode("utf-8", "replace")
        except OSError:
            if attempt == TRIES - 1:
                raise
        time.sleep(PAUSE)


def _ran_since(workflow, due):
    """Whether a run of [workflow] started by its schedule or by hand was made at or after [due]."""
    since = due.astimezone(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    repo = os.environ["GITHUB_REPOSITORY"]
    status, text = _api("GET", f"/repos/{repo}/actions/workflows/{workflow}/runs?per_page=100&created="
                        + urllib.parse.quote(f">={since}"))
    if status != 200:
        raise RuntimeError(f"runs of {workflow}: {status} {text[:200]}")
    return any(r.get("event") in ("schedule", "workflow_dispatch") for r in json.loads(text).get("workflow_runs", []))


def _dispatch(workflow):
    repo = os.environ["GITHUB_REPOSITORY"]
    status, text = _api("POST", f"/repos/{repo}/actions/workflows/{workflow}/dispatches", {"ref": "main"})
    if status != 204:
        print(f"  {workflow}: {status} {text[:200]}", flush=True)
    return status == 204


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--dry", action="store_true")
    args = a.parse_args()
    failed = run(lambda: dt.datetime.now(IST), time.sleep, _ran_since, _dispatch, dry=args.dry,
                 log=lambda *m: print(*m, flush=True))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
