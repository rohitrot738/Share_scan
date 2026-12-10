# Temporary count (removed before anything is merged): how many shares jump in one session, and how many carried the
# signs of a jump the evening before. Reads the rows learner/Measure.kt wrote (kept from the measurement's run).
#
#     python3 -I learner/jump_count.py rows.csv.gz > report.txt
import sys

import numpy as np
import pandas as pd

ROWS = sys.argv[1] if len(sys.argv) > 1 else "rows.csv.gz"
MIN_TURNOVER_CR = 0.5
COLS = ["symbol", "market", "day", "turnover_cr", "range", "vol1_50", "spikes60", "since_spike",
        "n_open1", "n_high1", "n_low1", "n_o2h1", "n_o2c1"]
GLITCH = 0.6  # a move this big in one session is a data error, not a jump
LAST = 250  # about the last year of sessions


def load(path):
    d = pd.read_csv(path, usecols=COLS, dtype={"symbol": str, "market": str, "day": str})
    for c in COLS[3:]:
        d[c] = pd.to_numeric(d[c], errors="coerce").astype(np.float32)
    d = d.dropna(subset=["n_open1", "n_high1", "n_low1", "n_o2h1", "n_o2c1"])
    d["locked"] = ((d.n_high1 - d.n_low1).abs() < 1e-6) & (d.n_open1 > 0)
    bad = (d.n_high1.abs() > GLITCH) | (d.n_o2h1.abs() > GLITCH) | (d.n_low1.abs() > GLITCH)
    return d[~bad].copy(), int(bad.sum())


def spread(per_day):
    """Median, 10th and 90th percentile, lowest and highest of a count a day."""
    v = per_day.to_numpy()
    if len(v) == 0:
        return "—"
    p10, p50, p90 = np.percentile(v, [10, 50, 90])
    return f"median {p50:,.0f}   (10%-90%: {p10:,.0f}-{p90:,.0f}, lowest {v.min():,.0f}, highest {v.max():,.0f})"


def per_day(d, cond, days):
    return cond.groupby(d.day).sum().reindex(days, fill_value=0)


def jumps(d, label, days, out):
    last = days[-LAST:]
    out.append(f"\n## {label}: {d.symbol.nunique():,} shares, {len(days):,} sessions; shares a session: "
               f"{spread(d.groupby('day').size().reindex(days, fill_value=0))}")
    buy = ~d.locked
    rows = [
        ("high 5%+ above the open (buyable at the open)", buy & (d.n_o2h1 >= 0.05)),
        ("  ... and closed 5%+ above the open", buy & (d.n_o2c1 >= 0.05)),
        ("high 8%+ above the open", buy & (d.n_o2h1 >= 0.08)),
        ("  ... and closed 8%+ above the open", buy & (d.n_o2c1 >= 0.08)),
        ("high 5%+ above the previous close (gap-up counted)", d.n_high1 >= 0.05),
        ("  ... of them opened 3%+ above the close already", (d.n_high1 >= 0.05) & (d.n_open1 >= 0.03)),
        ("high 8%+ above the previous close", d.n_high1 >= 0.08),
        ("locked at the upper limit all session (couldn't buy)", d.locked),
    ]
    for name, cond in rows:
        a = per_day(d, cond, days)
        out.append(f"  {name:55s} {spread(a)};  last {LAST}: median {np.median(a.reindex(last).to_numpy()):,.0f}")


PROFILES = [
    ("everyone", lambda d: pd.Series(True, index=d.index)),
    ("A: 3+ jumps of 8% (high over the close) in 60 sessions", lambda d: d.spikes60 >= 3),
    ("B: A, and the last one within 10 sessions", lambda d: (d.spikes60 >= 3) & (d.since_spike <= 10)),
    ("C: B, and today's volume above its 50-session average",
     lambda d: (d.spikes60 >= 3) & (d.since_spike <= 10) & (d.vol1_50 >= 1)),
    ("D: C, and today's high-low range 5%+",
     lambda d: (d.spikes60 >= 3) & (d.since_spike <= 10) & (d.vol1_50 >= 1) & (d.range >= 0.05)),
    ("E: any 8% jump in the last 5 sessions", lambda d: d.since_spike <= 4),
    ("F: today's volume 2x+ its 50-session average", lambda d: d.vol1_50 >= 2),
]


def signs(d, label, days, out):
    buy = d[~d.locked]
    j5 = buy.n_o2h1 >= 0.05
    j8 = buy.n_o2h1 >= 0.08
    out.append(f"\n## the signs the evening before ({label}); the next session bought at the open")
    out.append("  sign                                                      shares a session (median)   5%+ from open: rate, "
               "mean a session | 8%+: rate, mean a session | missed 5% and closed at/below the open | of all 5%+ jumpers")
    for name, f in PROFILES:
        m = f(buy).fillna(False).astype(bool)
        n_day = per_day(buy, m, days)
        h5 = per_day(buy, m & j5, days)
        h8 = per_day(buy, m & j8, days)
        n = int(m.sum())
        r5 = (m & j5).sum() / n if n else float("nan")
        r8 = (m & j8).sum() / n if n else float("nan")
        lost = (m & ~j5 & (buy.n_o2c1 <= 0)).sum() / n if n else float("nan")
        cover = (m & j5).sum() / j5.sum() if j5.sum() else float("nan")
        out.append(f"  {name:57s} {np.median(n_day):>8,.0f} (mean {n_day.mean():,.1f}, 90%: {np.percentile(n_day, 90):,.0f})   "
                   f"{100 * r5:5.1f}%, {h5.mean():,.1f}   | {100 * r8:5.1f}%, {h8.mean():,.1f}   | "
                   f"{100 * lost:5.1f}%   | {100 * cover:5.1f}%")


def main():
    d, bad = load(ROWS)
    days = sorted(d.day.unique())
    out = [f"# How many shares jump in a session ({len(d):,} closes, {days[0]} to {days[-1]}; "
           f"{bad:,} rows over {GLITCH:.0%} in a session left out as data errors)",
           "a 'session' below is the session after an evening's close; counts are shares a session"]
    liquid = d[d.turnover_cr >= MIN_TURNOVER_CR]
    jumps(liquid, f"traded enough (median ≥ {MIN_TURNOVER_CR} crore a session)", days, out)
    jumps(d, "every share (also the thinly traded ones)", days, out)
    signs(liquid, "traded enough", days, out)
    signs(d, "every share", days, out)
    print("\n".join(out))


if __name__ == "__main__":
    main()
