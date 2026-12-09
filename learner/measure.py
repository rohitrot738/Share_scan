# Temporary measurement (removed before anything is merged): reads the rows learner/Measure.kt wrote and reports, for
# each kind of "going up", how sure learning can be about which shares will do it, judged only on months it never
# learned from.
#
# Round three, as round two (bought at the next open, four windows) with two corrections:
# - only a share locked all the next session at its UPPER limit (high = low, opened above the close) could not be
#   bought; one locked at its lower limit is bought at that price like any other (sellers wait, a buy fills);
# - in round two half the top names were locked shares nobody could buy. Now a second model learns the chance a share
#   is locked at its upper limit next session, and the evening ranks by the chance it can be bought and reaches the
#   target (p_target x (1 - p_locked)); the round-two ranking (p_target alone) is shown beside it.
# - four separate three-month windows (each learned only from what came before it), not one;
# - the result a trade: the target when it was reached, else the close at the end (no stop; daily candles do not say
#   whether the low came before the high).
#
# The user's bar ("confirm"): of the shares named, 60-70% reach the target; of the rest, 40-50% still end above the
# price they were bought at. Together that is at most about one in five named shares ending at a loss.
#
#     python3 -I learner/measure.py rows.csv.gz > report.txt
import sys

import numpy as np
import pandas as pd
from sklearn.ensemble import HistGradientBoostingClassifier

ROWS = sys.argv[1] if len(sys.argv) > 1 else "rows.csv.gz"
WINDOW = 63  # about three months of sessions
WINDOWS = 4  # test windows, newest first
STEP = 126  # sessions between the windows' starts, about six months
MIN_TURNOVER_CR = 0.5  # the app's own floor
KS = (1, 2, 3, 5, 10)


def from_open(gain, d):
    """A gain over today's close, as a gain over the next session's open."""
    return (1 + gain) / (1 + d.n_open1) - 1


# name: (what it means, gain to the best price, gain at the end, target, sessions ahead)
TARGETS = {
    "spike1": ("8%+ above the next open, the same session", lambda d: d.n_o2h1, lambda d: d.n_o2c1, 0.08, 1),
    "spike5": ("8%+ above the next open within 5 sessions", lambda d: from_open(d.n_high5, d),
               lambda d: from_open(d.n_close5, d), 0.08, 5),
    "day": ("1%+ above the next open, the same session (sold at the close if not)", lambda d: d.n_o2h1,
            lambda d: d.n_o2c1, 0.01, 1),
    "swing": ("5%+ above the next open within 20 sessions", lambda d: from_open(d.n_high20, d),
              lambda d: from_open(d.n_close20, d), 0.05, 20),
    "month": ("20%+ above the next open within 125 sessions", lambda d: from_open(d.n_high125, d),
              lambda d: from_open(d.n_close125, d), 0.20, 125),
}
OUTCOMES = {"n_open1", "n_high1", "n_low1", "n_close1", "n_o2h1", "n_o2c1", "n_high5", "n_spike5", "n_close5",
            "n_high20", "n_close20", "n_high125", "n_close125"}


def pct(x):
    return "—" if x is None or not np.isfinite(x) else f"{100 * x:.1f}%"


def load():
    d = pd.read_csv(ROWS, dtype={"symbol": str, "market": str})
    for c in d.columns:
        if c not in ("symbol", "market", "mask") and d[c].dtype == np.float64:
            d[c] = d[c].astype(np.float32)
    by_day = d.groupby("day")
    d["mkt_up"] = by_day["chg1"].transform(lambda s: (s > 0).mean()).astype(np.float32)
    d["mkt_chg1"] = by_day["chg1"].transform("median").astype(np.float32)
    d["mkt_chg5"] = by_day["chg5"].transform("median").astype(np.float32)
    mask = d["mask"].fillna(0).astype(np.int64).to_numpy()
    for bit in range(40):
        col = (mask >> bit) & 1
        if col.any():
            d[f"c{bit}"] = col.astype(np.int8)
    # Locked all the next session at its upper limit (a circuit, opened above the close): nobody could buy it.
    # Locked at the lower limit, a buy at the open fills: that one counts as bought.
    d["locked"] = ((d.n_high1 - d.n_low1).abs() < 1e-6) & (d.n_open1 > 0)
    return d


def features(d):
    return [c for c in d.columns if c not in OUTCOMES and c not in ("symbol", "market", "day", "mask", "locked")]


def model():
    return HistGradientBoostingClassifier(max_iter=400, learning_rate=0.05, max_leaf_nodes=31, min_samples_leaf=200,
                                          l2_regularization=1.0, early_stopping=True, validation_fraction=0.1,
                                          random_state=7)


def outcome(s, target):
    """Hit, ended up, lost and the result a trade, over the shares that could be bought."""
    b = s[~s.locked]
    if len(b) == 0:
        return None
    hit = b.best >= target
    up = (~hit) & (b.end > 0)
    lost = (~hit) & (b.end <= 0)
    result = np.where(hit, target, b.end)
    rest = (~hit).sum()
    return {
        "n": len(b), "locked": s.locked.mean(), "hit": hit.mean(), "rest_up": up.sum() / rest if rest else np.nan,
        "lost": lost.mean(), "mean": float(np.mean(result)), "median": float(np.median(result)),
    }


def line(o):
    if o is None:
        return "     (none could be bought)"
    return (f"{o['n']:6,}  {pct(o['hit']):>6}  {pct(o['rest_up']):>6}  {pct(o['lost']):>6}  "
            f"{pct(o['mean']):>6}  {pct(o['median']):>6}  {pct(o['locked']):>6}")


HEAD = "   bought  target  rest up   lost  a trade (mean, median)  couldn't buy"


def meets(o):
    return o is not None and o["n"] >= 30 and o["hit"] >= 0.60 and o["lost"] <= 0.20


def evaluate(name, d, feats, out):
    meaning, best_of, end_of, target, ahead = TARGETS[name]
    d = d[d[{"spike1": "n_o2h1", "spike5": "n_high5", "day": "n_o2h1", "swing": "n_high20",
             "month": "n_high125"}[name]].notna() & d.n_open1.notna()]
    d = d.assign(best=best_of(d).astype(np.float32), end=end_of(d).astype(np.float32))
    days = np.sort(d["day"].unique())
    out.append(f"\n## {name}: {meaning}")
    pooled_top = {k: [] for k in KS}
    pooled_raw = {k: [] for k in KS}
    pooled_rand = {k: [] for k in KS}
    pooled_all = []
    rng = np.random.default_rng(7)
    for w in range(WINDOWS):
        end = len(days) - w * STEP
        start = end - WINDOW
        train_end = start - ahead  # no training outcome reaches into the window
        if train_end < 250:
            out.append(f"window {w + 1}: too few sessions before it")
            continue
        test = d[(d.day >= days[start]) & (d.day < days[end - 1] + 1)]
        before = d[d.day < days[train_end]]
        train = before[~before.locked]
        m = model()
        m.fit(train[feats], (train.best >= target).to_numpy())
        lock = model()
        lock.fit(before[feats], before.locked.to_numpy())
        p_hit = m.predict_proba(test[feats])[:, 1]
        p_lock = lock.predict_proba(test[feats])[:, 1]
        test = test.assign(p=p_hit * (1 - p_lock), p_raw=p_hit)
        all_o = outcome(test, target)
        out.append(f"window {w + 1}: {pd.to_datetime(days[start], unit='D').date()} to "
                   f"{pd.to_datetime(days[end - 1], unit='D').date()}, learned on {len(train):,} closes before "
                   f"{pd.to_datetime(days[train_end], unit='D').date()}")
        out.append("      " + HEAD)
        out.append("  any " + line(all_o))
        pooled_all.append(test)
        ranked = test.sort_values("p", ascending=False)
        ranked_raw = test.sort_values("p_raw", ascending=False)
        shuffled = test.assign(r=rng.random(len(test))).sort_values("r")
        for k in KS:
            top = ranked.groupby("day").head(k)
            rnd = shuffled.groupby("day").head(k)
            pooled_top[k].append(top)
            pooled_raw[k].append(ranked_raw.groupby("day").head(k))
            pooled_rand[k].append(rnd)
            if k in (1, 3, 5):
                out.append(f"  top{k:<2}" + line(outcome(top, target)) + f"   random {k}: target "
                           f"{pct(outcome(rnd, target)['hit']) if outcome(rnd, target) else '—'}")
    if not pooled_all:
        return
    allw = pd.concat(pooled_all)
    out.append(f"all {len(pooled_all)} windows together ({allw.day.nunique()} evenings):")
    out.append("      " + HEAD)
    out.append("  any " + line(outcome(allw, target)))
    for k in KS:
        top = pd.concat(pooled_top[k])
        rnd = pd.concat(pooled_rand[k])
        o = outcome(top, target)
        days_hit = top[~top.locked].assign(h=lambda x: x.best >= target).groupby("day").h.any().mean()
        out.append(f"  top{k:<2}" + line(o) + f"   evenings with a hit {pct(days_hit)}; random {k}: target "
                   f"{pct(outcome(rnd, target)['hit'])}" + ("   ← meets the bar" if meets(o) else ""))
    out.append("  ranked as in round two (the chance of the target alone, locked or not):")
    for k in (1, 3, 5):
        o = outcome(pd.concat(pooled_raw[k]), target)
        out.append(f"  top{k:<2}" + line(o) + ("   ← meets the bar" if meets(o) else ""))
    out.append("  by how sure the learning was (every close, all windows):")
    for lo in (0.5, 0.6, 0.7, 0.8, 0.9):
        s = allw[allw.p >= lo]
        if len(s) == 0:
            continue
        o = outcome(s, target)
        out.append(f"  ≥{lo:.1f}" + line(o) + f"   on {s.day.nunique()} of {allw.day.nunique()} evenings"
                   + ("   ← meets the bar" if meets(o) else ""))


def main():
    d = load()
    out = [f"# Round three: can learning pick the shares that go up next? ({len(d):,} closes of {d.symbol.nunique():,} "
           f"shares, {pd.to_datetime(d.day.min(), unit='D').date()} to {pd.to_datetime(d.day.max(), unit='D').date()})",
           "bought at the next open; a trade's result is the target when reached, else the close at the end; "
           "the bar: target 60%+ and lost 20% or less, on at least 30 bought",
           f"shares locked all the next session at the upper limit (couldn't be bought): {pct(d.locked.mean())} "
           f"of all closes; at the lower limit (bought): "
           f"{pct((((d.n_high1 - d.n_low1).abs() < 1e-6) & (d.n_open1 <= 0)).mean())}",
           "ranked by the chance a share can be bought and reaches the target; 'p' below is that chance"]
    feats = features(d)
    liquid = d[d.turnover_cr >= MIN_TURNOVER_CR]
    out.append(f"traded enough (median ≥ {MIN_TURNOVER_CR} crore a session): {len(liquid):,} closes of "
               f"{liquid.symbol.nunique():,} shares")
    print("\n".join(out), flush=True)
    out.clear()
    for name in ("spike1", "spike5", "day", "swing"):  # month failed rounds one and two
        try:
            evaluate(name, liquid, feats, out)
        except Exception as e:  # one target's failure leaves the others
            out.append(f"\n## {name}: failed: {e!r}")
        print("\n".join(out), flush=True)
        out.clear()
    out.append("\n# Spikes again, with every share (also the thinly traded ones)")
    for name in ("spike1", "spike5"):
        try:
            evaluate(name, d, feats, out)
        except Exception as e:
            out.append(f"\n## {name}: failed: {e!r}")
        print("\n".join(out), flush=True)
        out.clear()


if __name__ == "__main__":
    main()
