# The candles of every size 🎯 संभावना learns from and compares, next to the daily one that is its base: 1, 3, 5, 10,
# 15 and 30 minutes, 1 and 4 hours (learner/Frames.kt writes them to frames.csv.gz each evening) and a week (the rows
# carry it). Yahoo keeps 1-minute bars a few days and 5-minute ones 60 days, so the minute candles are kept here, in
# sambhavna-frames.csv.gz, one row per share and session, and fill the rows the learning reads.
#
#     python3 -I learner/frames.py merge frames.csv.gz sambhavna-frames.csv.gz
#
# The comparison (learner/sambhavna.py --compare, Saturday's check): each candle's measures are added to a target's
# learning and judged by the usual check on the windows the candle covers: COVER_SHARE of the session's rows carry it,
# all through the window and MIN_TRAIN sessions before it. A candle is better when, on those same windows, its names
# reach the target GAIN more often than the daily learning's (the base) and end at a loss no more than SLACK more
# often, with BAR_NAMED names at least. The better candle with the largest gain is kept, "all" (every candle that
# could be compared, together) among them; the kept candle's measures join the target's learning until the next
# comparison. A candle covering under NEEDED sessions waits, and touches no name.
import os
import sys

import numpy as np
import pandas as pd

INTRADAY = ["m1", "m3", "m5", "m10", "m15", "m30", "h1", "h4"]
FRAMES = INTRADAY + ["w1"]
ALL = "all"
MEASURES = ["trend", "span", "vol", "pos", "last"]
KEY = ["symbol", "market", "day"]
KEEP = 1300  # sessions the store keeps, a little over five years
COVER_SHARE = 0.5  # of a session's rows carrying a candle, for the session to count as covered
COVER_WINDOW = 0.9  # of a window's sessions covered, for the window to be judged
MIN_TRAIN = 126  # covered sessions before a window, about six months
WINDOW = 63
NEEDED = MIN_TRAIN + WINDOW
GAIN = 0.02
SLACK = 0.01
BAR_NAMED = 30


# The weekly candle's conditions in the setup mask (SetupConditions bits 27-29: weekly RSI 50+, rising weekly lows,
# the week's close near its high), unpacked by sambhavna.load as c27-c29: they come with the week, compared like it.
WEEKLY_SETUP = ["c27", "c28", "c29"]


def cols(frame):
    return [f"{frame}_{m}" for m in MEASURES] + (WEEKLY_SETUP if frame == "w1" else [])


ALL_COLS = [c for f in FRAMES for c in cols(f)]
INTRADAY_COLS = [c for f in INTRADAY for c in cols(f)]


def read(path):
    """The candles file or the store; None when it is missing or broken."""
    try:
        return pd.read_csv(path, dtype={"symbol": str, "market": str})
    except (OSError, ValueError) as err:
        print(f"{path}: not read ({err!r})", flush=True)
        return None


def merge(store, fresh, keep=KEEP):
    """[fresh] over [store]: a share-session's measure is the fresh one where it has one, else the kept one; the
    latest [keep] sessions kept."""
    parts = [x for x in (fresh, store) if x is not None and len(x)]
    if not parts:
        return None
    if len(parts) == 1:
        d = parts[0].drop_duplicates(KEY, keep="first")
    else:
        a = fresh.drop_duplicates(KEY, keep="first").set_index(KEY)
        b = store.drop_duplicates(KEY, keep="first").set_index(KEY)
        d = a.combine_first(b).reset_index()
    for c in INTRADAY_COLS:
        if c not in d.columns:
            d[c] = np.nan
    days = np.sort(d.day.unique())[-keep:]
    d = d[d.day.isin(days)]
    return d[KEY + INTRADAY_COLS].sort_values(KEY).reset_index(drop=True)


def fill(rows, store):
    """[rows] with the store's intraday candles on their share and session (blank where it has none)."""
    if store is None or not len(store):
        return rows
    have = [c for c in INTRADAY_COLS if c in store.columns]
    s = store[KEY + have].drop_duplicates(KEY).astype({"day": rows.day.dtype})
    out = rows.drop(columns=[c for c in have if c in rows.columns]).merge(s, on=KEY, how="left")
    for c in have:
        out[c] = out[c].astype(np.float32)
    return out


def present(rows, frames):
    """The columns of [frames] the rows carry."""
    return [c for f in frames for c in cols(f) if c in rows.columns]


def covered_days(rows, frame):
    """The sessions on which COVER_SHARE of the rows carry [frame], in order."""
    col = f"{frame}_trend"
    if col not in rows.columns or not len(rows):
        return np.array([], dtype=rows.day.dtype if len(rows) else np.int64)
    share = rows[col].notna().groupby(rows.day).mean()
    return np.sort(share[share >= COVER_SHARE].index.to_numpy())


def coverage(rows):
    """{candle: covered sessions}."""
    return {f: int(len(covered_days(rows, f))) for f in FRAMES}


def comparable(rows):
    """The candles covering NEEDED sessions or more: the ones a comparison can judge."""
    return [f for f in FRAMES if len(covered_days(rows, f)) >= NEEDED]


def usable(days, start, end, train_end, cover):
    """Whether the window days[start:end] can judge a candle covering [cover]: COVER_WINDOW of its sessions covered,
    and MIN_TRAIN covered sessions before the learning's end."""
    if cover is None:
        return True
    test = days[start:end]
    if not len(test) or np.isin(test, cover).mean() < COVER_WINDOW:
        return False
    return int(np.sum(cover < days[train_end])) >= MIN_TRAIN


def figures(windows):
    """The windows' names together: named, and the shares reached, lost and the mean result, by names."""
    ws = [w for w in windows if w.get("named")]
    n = sum(w["named"] for w in ws)
    if not n:
        return None
    return {"named": int(n), **{k: float(sum(w[k] * w["named"] for w in ws) / n) for k in ("hit", "lost", "mean")}}


def choose(base, results, sessions, frames_in_all=()):
    """The comparison of one target: a row per candle and "all" against [base] (the daily learning's check) on the
    candle's own windows, and the candles kept. [results] are each candle's checks, [sessions] their covered sessions.
    Returns (table, kept)."""
    table, best = [], None
    base_windows = {w["from"]: w for w in (base or {}).get("windows", []) if w.get("named")}
    for f in FRAMES + [ALL]:
        row = {"frame": f, "sessions": int(sessions.get(f, 0)), "needed": NEEDED}
        ws = [w for w in ((results.get(f) or {}).get("windows") or []) if w.get("named") and w["from"] in base_windows]
        c = figures(ws)
        b = figures([base_windows[w["from"]] for w in ws])
        if c is None or b is None:
            row["status"] = "waiting"
            table.append(row)
            continue
        gain = c["hit"] - b["hit"]
        row.update({"windows": len(ws), "named": c["named"], "hit": round(c["hit"], 4), "lost": round(c["lost"], 4),
                    "mean": round(c["mean"], 4), "base_hit": round(b["hit"], 4), "base_lost": round(b["lost"], 4),
                    "base_mean": round(b["mean"], 4)})
        better = c["named"] >= BAR_NAMED and gain >= GAIN - 1e-9 and c["lost"] - b["lost"] <= SLACK + 1e-9
        row["status"] = "better" if better else "no_gain"
        if better and (best is None or gain > best[1]):
            best = (f, gain)
        table.append(row)
    if best is None:
        return table, []
    for row in table:
        if row["frame"] == best[0]:
            row["status"] = "kept"
    return table, (list(frames_in_all) if best[0] == ALL else [best[0]])


def main():
    if len(sys.argv) == 4 and sys.argv[1] == "merge":
        fresh, store_path = read(sys.argv[2]), sys.argv[3]
        store = read(store_path) if os.path.exists(store_path) else None
        merged = merge(store, fresh)
        if merged is None:
            print("no candles to keep", flush=True)
            return 0
        merged.to_csv(store_path + ".tmp.gz", index=False, float_format="%.5g", compression="gzip")
        os.replace(store_path + ".tmp.gz", store_path)
        print(f"candles kept: {len(merged):,} share-sessions over {merged.day.nunique()} sessions", flush=True)
        return 0
    print(__doc__ or "usage: frames.py merge frames.csv.gz sambhavna-frames.csv.gz", flush=True)
    return 2


if __name__ == "__main__":
    sys.exit(main())
