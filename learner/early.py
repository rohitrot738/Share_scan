# 🎯 संभावना's 🚀 उछाल शुरू: every market evening (.github/workflows/sambhavna.yml) keeps the 5-minute snapshots the
# rows builder wrote (learner/Intraday.kt: per share and session, at 5, 10, 15, 20, 30, 45, 60, 90, 120 and 180 minutes
# after 09:15 (sessions kept from before 23 Dec 2026 have 15-minute ones, from 30 minutes on),
# how far the share had risen, how fast its volume was coming, how far under its high it stood) and learns from them
# how shares already 2–8% up went on that day:
#
#   - a candidate is a share-session at a checkpoint 2% to under 8% up, never 8% up before it, not locked at a limit,
#     its 50-session volume known (the rows builder marks it, with the phone's own code, app EarlyMove.kt);
#   - it reached when the day's high was 8% or more over the previous close; bought at the checkpoint's price its result
#     is the gain to that 8% when reached, else the close; it lost when it did not reach and closed below that price;
#   - candidates fall in cells by checkpoint, rise, pace, distance from the high and whether the share jumped 8% in
#     the 60 sessions before; a cell with under 40 candidates gives way to a coarser one (without the jump, then without
#     the distance, then by checkpoint and rise alone);
#   - a cell alerts when half or more of its candidates reached 8% and the mean result was +1% or more;
#   - the check: cells learned on the first two thirds of the sessions, and the alerts they raise counted on the last
#     third (a share once a day, at its first alert, as the phone tells of it); the phone notifies only when those
#     alerts number 30 or more, half or more reached and they averaged +1% or more;
#   - the table also tells how each checkpoint did ("times"): its candidates and the check's alerts raised at it.
#
#     python3 -I learner/early.py intraday.csv.gz sambhavna-intraday.csv.gz early.json
#
# The store (sambhavna-intraday.csv.gz, 400 sessions) also keeps every share-session's last hour, which
# learner/sambhavna.py gives the evening learning. The band edges go out in the file, and the phone bands by them.
import datetime
import json
import os
import sys

import numpy as np
import pandas as pd

CHECKPOINTS = [5, 10, 15, 20, 30, 45, 60, 90, 120, 180]
FIELDS = ("p", "rise", "pace", "off", "cand")
KEEP = 400
FROM = 0.02
JUMP = 0.08
BANDS = {"rise": [0.03, 0.04, 0.05, 0.06], "pace": [0.25, 0.5, 1.0], "off": [-0.03, -0.01]}
# Each level's bands after the checkpoint, finest first.
LEVELS = [("r", "p", "o", "j"), ("r", "p", "o"), ("r", "p"), ("r",)]
MIN_CELL = 40
CELL_HIT = 0.5
CELL_MEAN = 0.01
BAR_ALERTS = 30
BAR_HIT = 0.5
BAR_MEAN = 0.01
KEY = ["symbol", "market", "day"]


def snapshot_columns():
    return [f"{f}{k}" for k in CHECKPOINTS for f in FIELDS]


def read(path):
    """A snapshot file or the store; None when it is missing or broken."""
    try:
        return pd.read_csv(path, dtype={"symbol": str, "market": str})
    except (OSError, ValueError) as err:
        print(f"{path}: not read ({err!r})", flush=True)
        return None


def merge(store, fresh, keep=KEEP):
    """[fresh] added to [store] (fresh wins on share and session), the latest [keep] sessions kept; a row's
    snapshots are blanked where no checkpoint was 2% up, its last hour kept."""
    parts = [x for x in (fresh, store) if x is not None and len(x)]
    if not parts:
        return None
    d = pd.concat(parts, ignore_index=True).drop_duplicates(KEY, keep="first")
    days = np.sort(d.day.unique())[-keep:]
    d = d[d.day.isin(days)].copy()
    for col in snapshot_columns():  # a store from before a checkpoint was added
        if col not in d.columns:
            d[col] = np.nan
    rises = d[[f"rise{k}" for k in CHECKPOINTS]].to_numpy(dtype=float)
    never = ~(np.nan_to_num(rises, nan=-1.0) >= FROM).any(axis=1)
    d.loc[never, snapshot_columns()] = np.nan
    return d.sort_values(KEY).reset_index(drop=True)


def band(values, edges):
    """The band of each value: how many of the rising [edges] are at or below it (the phone's EarlyMove.band)."""
    return np.searchsorted(np.asarray(edges, dtype=float), np.asarray(values, dtype=float), side="right")


def candidates(store):
    """One row per candidate share-session and checkpoint, with its bands and what came of it."""
    out = []
    for k in CHECKPOINTS:
        if f"cand{k}" not in store.columns:
            continue
        s = store[store[f"cand{k}"].fillna(0).astype(int) == 1]
        if not len(s):
            continue
        p = s[f"p{k}"].to_numpy(dtype=float)
        prev = s.prev_close.to_numpy(dtype=float)
        target = prev * (1 + JUMP)
        reached = s.high.to_numpy(dtype=float) >= target * (1 - 1e-9)
        close = s.close.to_numpy(dtype=float)
        out.append(pd.DataFrame({
            "day": s.day.to_numpy(), "symbol": s.symbol.to_numpy(), "market": s.market.to_numpy(), "k": k,
            "rise": s[f"rise{k}"].to_numpy(dtype=float), "pace": s[f"pace{k}"].to_numpy(dtype=float),
            "off": s[f"off{k}"].to_numpy(dtype=float), "jumper": s.jumper.fillna(0).astype(int).to_numpy(),
            "reached": reached, "result": np.where(reached, target / p - 1, close / p - 1),
            "lost": (~reached) & (close < p),
        }))
    if not out:
        return pd.DataFrame(columns=["day", "symbol", "market", "k", "rise", "pace", "off", "jumper", "reached",
                                     "result", "lost", "r", "p", "o", "j"])
    c = pd.concat(out, ignore_index=True)
    return c.assign(r=band(c.rise, BANDS["rise"]), p=band(c.pace, BANDS["pace"]), o=band(c.off, BANDS["off"]),
                    j=c.jumper)


def figures(rows):
    n = len(rows)
    if not n:
        return None
    hit = float(rows.reached.mean())
    mean = float(rows.result.mean())
    return {"n": int(n), "hit": round(hit, 4), "mean": round(mean, 4), "lost": round(float(rows.lost.mean()), 4)}


def cells(c):
    """Every cell of every level with [MIN_CELL] candidates or more: (level, (k, bands...)) → its figures."""
    out = {}
    for level, bands in enumerate(LEVELS):
        cols = ["k", *bands]
        for key, rows in c.groupby(cols):
            if len(rows) < MIN_CELL:
                continue
            f = figures(rows)
            f["alert"] = bool(f["hit"] >= CELL_HIT and f["mean"] >= CELL_MEAN)
            out[(level, tuple(int(x) for x in key))] = f
    return out


def lookup(table, row):
    """The finest cell [row] falls in, as (level, key); None when no level has one."""
    for level, bands in enumerate(LEVELS):
        key = tuple(int(row[x]) for x in ("k", *bands))
        if (level, key) in table:
            return level, key
    return None


def alerting(table, c):
    """Whether each candidate's finest cell ([lookup]) alerts; False where it has none."""
    decided = np.zeros(len(c), dtype=bool)
    alert = np.zeros(len(c), dtype=bool)
    for level, bands in enumerate(LEVELS):
        keys = zip(*(c[x].astype(int).to_numpy() for x in ("k", *bands)))
        for i, key in enumerate(keys):
            if decided[i]:
                continue
            f = table.get((level, tuple(int(v) for v in key)))
            if f is not None:
                decided[i] = True
                alert[i] = f["alert"]
    return alert


def check_alerts(c):
    """The check's alerts: cells learned on the first two thirds of the sessions, their alerts raised on the last
    third, a share once a session at its first alert. (alerts, sessions, cut); None under three sessions."""
    days = np.sort(c.day.unique())
    if len(days) < 3:
        return None
    cut = days[int(len(days) * 2 / 3)]
    learn, test = c[c.day < cut], c[c.day >= cut].sort_values("k", kind="stable")
    return test[alerting(cells(learn), test)].drop_duplicates(KEY, keep="first"), days, cut


def check(c):
    """Cells learned on the first two thirds of the sessions, their alerts counted on the last third: a share once a
    session, at its first alert."""
    made = check_alerts(c)
    if made is None:
        return None
    alerts, days, cut = made
    f = figures(alerts) or {"n": 0, "hit": None, "mean": None, "lost": None}
    passes = bool(f["n"] >= BAR_ALERTS and f["hit"] >= BAR_HIT and f["mean"] >= BAR_MEAN)
    return {"alerts": f["n"], "hit": f["hit"], "mean": f["mean"], "lost": f["lost"],
            "sessions": int(len(days) - int(len(days) * 2 / 3)), "from": iso(cut), "to": iso(days[-1]),
            "passes": passes}


def times(c):
    """Per checkpoint: its candidates' figures and the check's alerts raised at it, with how many of them reached."""
    made = check_alerts(c)
    alerts = made[0] if made is not None else c.iloc[0:0]
    out = []
    for k in CHECKPOINTS:
        f = figures(c[c.k == k]) or {"n": 0, "hit": None, "mean": None, "lost": None}
        a = alerts[alerts.k == k]
        out.append({"k": k, **f, "alerts": int(len(a)),
                    "alert_hit": round(float(a.reached.mean()), 4) if len(a) else None})
    return out


def iso(day):
    return (datetime.date(1970, 1, 1) + datetime.timedelta(days=int(day))).isoformat()


def table(store):
    """The morning table the app reads ("early" in sambhavna.json); None without a candidate."""
    if store is None:
        return None
    c = candidates(store)
    if not len(c):
        return None
    days = np.sort(store.day.unique())
    whole = cells(c)
    out = []
    for (level, key), f in sorted(whole.items()):
        out.append({"k": key[0], "level": level, "key": list(key[1:]), **f})
    base = figures(c)
    return {"version": 1, "from": iso(days[0]), "to": iso(days[-1]), "sessions": int(len(days)),
            "checkpoints": CHECKPOINTS, "bands": BANDS, "min_cell": MIN_CELL, "from_rise": FROM, "jump": JUMP,
            "base": {"n": base["n"], "hit": base["hit"], "mean": base["mean"]}, "check": check(c), "times": times(c),
            "cells": out}


def write_json(path, value):
    with open(path + ".tmp", "w") as f:
        json.dump(value, f, ensure_ascii=False, separators=(",", ":"))
    os.replace(path + ".tmp", path)


def main(argv):
    if len(argv) != 4:
        print(__doc__ or "early.py intraday.csv.gz store.csv.gz early.json")
        return 2
    fresh_path, store_path, out_path = argv[1:]
    fresh = read(fresh_path) if os.path.exists(fresh_path) else None
    store = read(store_path) if os.path.exists(store_path) else None
    merged = merge(store, fresh)
    if merged is None:
        print("no 5-minute snapshots yet", flush=True)
        return 0
    merged.to_csv(store_path + ".tmp.gz", index=False, float_format="%.5g", compression="gzip")
    os.replace(store_path + ".tmp.gz", store_path)
    t = table(merged)
    print(f"store: {len(merged):,} share-sessions over {merged.day.nunique()} sessions; "
          f"table: {len(t['cells']) if t else 0} cells, check {t and t['check']}", flush=True)
    if t is not None:
        write_json(out_path, t)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
