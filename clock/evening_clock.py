"""The evening bot: starts each of the evening's jobs at its time (IST), runs a failed one again once, and raises an
issue when it fails again, closing it when the job next succeeds. It needs nothing but GitHub's own Actions.

GitHub starts scheduled workflows on this repository hours late (3 to 5 hours in October 2026, 7 to 15 in December,
and on some days not at all), while a run asked for by hand starts at once. So the evening's jobs have no schedule
of their own, and the bot does not wait for GitHub's either: each of its runs is a relay ([relay]). It stays awake
for [RELAY_MINUTES] and ticks every 15 minutes itself; a tick that finds a job due within [TICK_MINUTES] waits for
its time and starts it by hand, and one that finds a job's time passed with no run since starts it at once. First,
though, it asks for its own successor: a run by hand of this workflow, which GitHub holds in the queue until this
run ends (one at a time, .github/workflows/evening-clock.yml) and then starts. So one run is always awake, day and
night, with nobody to wake it. The workflow's own 15-minute schedule stays as the spare: should the relay ever
break, the first scheduled tick that GitHub delivers starts it again.

  python clock/evening_clock.py [--relay MINUTES | --within MINUTES] [--watch] [--dry]    (GH_TOKEN, GITHUB_REPOSITORY)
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
TICK_MINUTES = 20  # a tick waits for a job due this soon (ticks are 15 minutes apart)
EVERY = dt.timedelta(minutes=15)  # between two ticks of a relay
RELAY_MINUTES = 320  # a relay stays awake this long, then its successor takes over (its GitHub job may run 355)
EVENING_MINUTES = 345  # a single tick asked for by hand may wait this long
CLOCK = "evening-clock.yml"  # the bot's own workflow, whose next run each relay queues
WAITING = ("queued", "pending", "waiting", "requested")  # a run GitHub has not started yet
CATCH_UP = dt.timedelta(hours=18)  # a job whose time passed longer ago than this is left for its next evening
WATCHED = ("setups-learn.yml", "sambhavna.yml", "big-money.yml", "cr360-cache.yml")
FAILED = ("failure", "timed_out")
RECENT = dt.timedelta(hours=24)  # older runs are not looked after
NAMES = {"setups-learn.yml": "Learned setups", "sambhavna.yml": "🎯 संभावना", "big-money.yml": "बड़े पैसे की चाल",
         "cr360-cache.yml": "360CR (R/S)"}
EFFECTS = {
    "setups-learn.yml": "Learned setups इस शाम नहीं बदले; app में पिछले दिखते रहेंगे।",
    "sambhavna.yml": "🎯 संभावना की इस शाम की list नहीं बनी; app में पिछली list दिखती रहेगी।",
    "big-money.yml": "बड़े पैसे की चाल में यह दिन नहीं जुड़ा; रात की अगली कोशिश (21:15 या 00:15) फिर चलेगी।",
    "cr360-cache.yml": "360CR (R/S) का data इस शाम ताज़ा नहीं हुआ; app में पिछला दिखता रहेगा।",
}
TRIES = 3
PAUSE = 20  # seconds between two tries at GitHub


def plan(evening):
    """The jobs of the evening of the date [evening] as [(time, workflow)], in order of time."""
    out = []
    for workflow, hhmm, weekdays in SLOTS:
        if weekdays and evening.weekday() >= 5:
            continue
        hh, mm = map(int, hhmm.split(":"))
        day = evening + dt.timedelta(days=1) if hh < 12 else evening
        out.append((dt.datetime(day.year, day.month, day.day, hh, mm, tzinfo=IST), workflow))
    return sorted(out)


def run(now, sleep, ran_since, dispatch, within=TICK_MINUTES, dry=False, log=print):
    """Starts each job due within [within] minutes at its time, and each whose time passed (less than [CATCH_UP]
    ago) at once, unless it ran since its time; the workflows that could not be started."""
    start = now()
    ahead = dt.timedelta(minutes=within)
    day = start.date()
    failed = []
    for due, workflow in sorted(plan(day - dt.timedelta(days=1)) + plan(day)):
        if due > start + ahead or due < start - CATCH_UP:
            continue
        wait = (due - now()).total_seconds()
        if wait > 0:
            if dry:
                log(f"{due:%d %b %H:%M} {workflow}: would wait {wait / 60:.0f} minutes and start it")
                continue
            sleep(wait)
        try:
            if ran_since(workflow, due):
                log(f"{due:%d %b %H:%M} {workflow}: ran since its time")
                continue
            if dry:
                log(f"{due:%d %b %H:%M} {workflow}: would start it now")
                continue
            ok = dispatch(workflow)
        except Exception as e:  # GitHub did not answer; the next tick asks again
            log(f"{due:%d %b %H:%M} {workflow}: {e!r}")
            ok = False
        log(f"{due:%d %b %H:%M} {workflow}: {'started' if ok else 'COULD NOT START'} at {now():%H:%M}")
        if not ok:
            failed.append(workflow)
    return failed


def relay(now, sleep, tick, has_successor, start_successor, minutes, log=print):
    """Stays awake for [minutes], ticking every 15 minutes ([tick] gets the minutes it may wait, never past the end).
    Before each tick it makes sure a successor is queued behind this run, so that the bot is awake again the moment
    this run ends; a successor that could not be queued is asked for again at the next tick."""
    end = now() + dt.timedelta(minutes=minutes)
    while True:
        began = now()
        try:
            if not has_successor():
                log(f"{began:%d %b %H:%M} next run: {'queued' if start_successor() else 'COULD NOT QUEUE'}")
        except Exception as e:  # GitHub did not answer; the next tick asks again
            log(f"{began:%d %b %H:%M} next run: {e!r}")
        left = (end - now()).total_seconds() / 60
        try:
            tick(max(0, min(TICK_MINUTES, int(left))))
        except Exception as e:  # one tick's trouble does not stop the relay
            log(f"{began:%d %b %H:%M} tick: {e!r}")
        nxt = began + EVERY
        if nxt >= end:
            return
        wait = (nxt - now()).total_seconds()
        if wait > 0:
            sleep(wait)


def look_after(now, runs_of, rerun, open_issues, open_issue, close_issue, log=print):
    """For each watched job's latest run of the last day (by schedule or by hand): run it again once when it failed,
    open an issue when it failed again (one a job), and close the job's issue when it succeeded."""
    try:
        issues = open_issues()
    except Exception as e:
        log(f"issues: {e!r}")
        return
    for workflow in WATCHED:
        try:
            runs = [r for r in runs_of(workflow)
                    if r["event"] in ("schedule", "workflow_dispatch") and r["created"] >= now - RECENT]
            if not runs:
                continue
            last = max(runs, key=lambda r: r["created"])
            if last["status"] != "completed":
                continue
            if last["conclusion"] in FAILED:
                if last["attempt"] < 2:
                    log(f"{workflow}: run {last['id']} {last['conclusion']}, run again: {rerun(last)}")
                elif workflow not in issues:
                    log(f"{workflow}: run {last['id']} failed twice, issue opened: {open_issue(workflow, last)}")
            elif last["conclusion"] == "success" and workflow in issues:
                log(f"{workflow}: run {last['id']} succeeded, issue #{issues[workflow]} closed: "
                    f"{close_issue(workflow, issues[workflow], last)}")
        except Exception as e:  # one job's trouble does not stop the others
            log(f"{workflow}: {e!r}")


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


def _repo():
    return os.environ["GITHUB_REPOSITORY"]


def _get(path):
    status, text = _api("GET", path)
    if status != 200:
        raise RuntimeError(f"{path}: {status} {text[:200]}")
    return json.loads(text)


def _when(iso):
    return dt.datetime.fromisoformat(iso.replace("Z", "+00:00")).astimezone(IST)


def _ran_since(workflow, due):
    """Whether a run of [workflow] started by its schedule or by hand was made at or after [due]."""
    since = due.astimezone(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    got = _get(f"/repos/{_repo()}/actions/workflows/{workflow}/runs?per_page=100&created="
               + urllib.parse.quote(f">={since}"))
    return any(r.get("event") in ("schedule", "workflow_dispatch") for r in got.get("workflow_runs", []))


def _dispatch(workflow):
    status, text = _api("POST", f"/repos/{_repo()}/actions/workflows/{workflow}/dispatches", {"ref": "main"})
    if status != 204:
        print(f"  {workflow}: {status} {text[:200]}", flush=True)
    return status == 204


def _has_successor():
    """Whether a run of the bot other than this one waits in the queue (its successor, or a scheduled tick)."""
    got = _get(f"/repos/{_repo()}/actions/workflows/{CLOCK}/runs?branch=main&per_page=20")
    me = os.environ.get("GITHUB_RUN_ID", "")
    return any(str(r["id"]) != me and r.get("event") != "push" and r.get("status") in WAITING
               for r in got.get("workflow_runs", []))


def _runs_of(workflow):
    got = _get(f"/repos/{_repo()}/actions/workflows/{workflow}/runs?branch=main&per_page=20")
    return [{"id": r["id"], "created": _when(r["created_at"]), "status": r["status"], "conclusion": r["conclusion"],
             "attempt": r.get("run_attempt", 1), "event": r["event"], "url": r["html_url"]}
            for r in got.get("workflow_runs", [])]


def _rerun(run):
    status, text = _api("POST", f"/repos/{_repo()}/actions/runs/{run['id']}/rerun-failed-jobs")
    if status != 201:
        print(f"  rerun {run['id']}: {status} {text[:200]}", flush=True)
    return status == 201


def _title(workflow):
    return f"🤖 {NAMES[workflow]} का शाम वाला job दो बार टूटा ({workflow})"


def _open_issues():
    got = _get(f"/repos/{_repo()}/issues?state=open&per_page=100&creator=" + urllib.parse.quote("github-actions[bot]"))
    out = {}
    for i in got:
        for workflow in WATCHED:
            if f"({workflow})" in i.get("title", "") and "pull_request" not in i:
                out.setdefault(workflow, i["number"])
    return out


def _open_issue(workflow, run):
    owner = os.environ.get("GITHUB_REPOSITORY_OWNER", "")
    body = (f"शाम के bot ने यह job चलाया, टूटने पर अपने-आप एक बार दोबारा चलाया, पर वह फिर टूटा।\n\n"
            f"- Job: {NAMES[workflow]} (`{workflow}`)\n"
            f"- Run: {run['url']} (शुरू: {run['created']:%d %b %H:%M} IST)\n"
            f"- असर: {EFFECTS[workflow]}\n\n"
            f"यह job अगली बार सफल होते ही यह issue अपने-आप बंद हो जाएगा। वजह जाननी हो या ठीक करवाना हो तो Claude से "
            f"कहें: \"यह issue देखो\"।" + (f"\n\n@{owner}" if owner else ""))
    status, text = _api("POST", f"/repos/{_repo()}/issues", {"title": _title(workflow), "body": body})
    if status != 201:
        print(f"  issue for {workflow}: {status} {text[:200]}", flush=True)
    return status == 201


def _close_issue(workflow, number, run):
    note = f"ठीक हो गया: {run['url']} सफल रही ({run['created']:%d %b %H:%M} IST)।"
    status, text = _api("POST", f"/repos/{_repo()}/issues/{number}/comments", {"body": note})
    if status != 201:
        print(f"  comment on #{number}: {status} {text[:200]}", flush=True)
    status, text = _api("PATCH", f"/repos/{_repo()}/issues/{number}", {"state": "closed", "state_reason": "completed"})
    if status != 200:
        print(f"  close #{number}: {status} {text[:200]}", flush=True)
    return status == 200


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--relay", type=int, default=0,
                   help="stay awake this many minutes, ticking every 15, with the next run queued (not with --dry)")
    a.add_argument("--within", type=int, default=TICK_MINUTES,
                   help="a single tick: minutes ahead a job may be waited for")
    a.add_argument("--watch", action="store_true", help="also run failed jobs again and keep the issues")
    a.add_argument("--dry", action="store_true", help="read GitHub, change nothing")
    args = a.parse_args()

    def log(*m):
        print(*m, flush=True)

    def clock():
        return dt.datetime.now(IST)

    def tick(within):
        if args.watch:
            if args.dry:
                look_after(clock(), _runs_of, lambda r: "would", _open_issues, lambda w, r: "would",
                           lambda w, n, r: "would", log=log)
            else:
                look_after(clock(), _runs_of, _rerun, _open_issues, _open_issue, _close_issue, log=log)
        run(clock, time.sleep, _ran_since, _dispatch, within=within, dry=args.dry, log=log)

    if args.relay and not args.dry:
        log(f"relay from {clock():%d %b %H:%M} IST for {args.relay} minutes")
        relay(clock, time.sleep, tick, _has_successor, lambda: _dispatch(CLOCK), args.relay, log=log)
    else:
        log(f"tick {clock():%d %b %H:%M} IST, waits up to {args.within} minutes{' (dry)' if args.dry else ''}")
        tick(args.within)
    return 0  # trouble is logged and the next tick tries again; a red run would only be noise


if __name__ == "__main__":
    sys.exit(main())
