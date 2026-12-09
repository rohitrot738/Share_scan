# Temporary measurement (removed before anything is merged): reads the rows learner/Measure.kt wrote and reports, for
# each kind of "going up", how sure learning can be about which shares will do it, judged only on the latest months it
# never learned from.
#
# The user's bar ("confirm"): of the shares named, 60-70% reach the target; of the rest, 40-50% still end above the
# price they were bought at.
#
#     python3 -I learner/measure.py rows.csv.gz > report.txt
import sys

import numpy as np
import pandas as pd
from sklearn.ensemble import HistGradientBoostingClassifier

ROWS = sys.argv[1] if len(sys.argv) > 1 else "rows.csv.gz"
HOLDOUT_DAYS = 63  # about three months of sessions
MIN_TURNOVER_CR = 0.5  # the app's own floor (SetupBook.MIN_TURNOVER_CR)

# name: (what it means, hit, positive when not hit, sessions ahead)
TARGETS = {
    "spike1": ("next session's high 8%+ above today's close", lambda d: d.n_high1 >= 0.08, lambda d: d.n_close1 > 0, 1),
    "spike5": ("a one-day jump of 8%+ within 5 sessions, 8%+ above today's close", lambda d: (d.n_high5 >= 0.08) & (d.n_spike5 >= 0.08), lambda d: d.n_close5 > 0, 5),
    "day": ("bought at next open: 1%+ above it during that session (daily candles; whether the low came first is unknown)", lambda d: d.n_o2h1 >= 0.01, lambda d: d.n_o2c1 > 0, 1),
    "swing": ("5%+ above today's close within 20 sessions", lambda d: d.n_high20 >= 0.05, lambda d: d.n_close20 > 0, 20),
    "month": ("20%+ above today's close within 125 sessions", lambda d: d.n_high125 >= 0.20, lambda d: d.n_close125 > 0, 125),
}
LABEL_COLUMN = {"spike1": "n_high1", "spike5": "n_high5", "day": "n_o2h1", "swing": "n_high20", "month": "n_high125"}


def pct(x):
    return "—" if x is None or not np.isfinite(x) else f"{100 * x:.1f}%"


def load():
    d = pd.read_csv(ROWS, dtype={"symbol": str, "market": str})
    for c in d.columns:
        if c not in ("symbol", "market", "mask") and d[c].dtype == np.float64:
            d[c] = d[c].astype(np.float32)
    # The market that day: how many shares rose, and the middle share's move.
    by_day = d.groupby("day")
    d["mkt_up"] = by_day["chg1"].transform(lambda s: (s > 0).mean()).astype(np.float32)
    d["mkt_chg1"] = by_day["chg1"].transform("median").astype(np.float32)
    d["mkt_chg5"] = by_day["chg5"].transform("median").astype(np.float32)
    d["mkt_spikes"] = by_day["n_high1"].transform("size").astype(np.float32)  # rows that day (coverage)
    # The app's setup conditions, one column each.
    mask = d["mask"].fillna(0).astype(np.int64).to_numpy()
    for bit in range(40):
        col = (mask >> bit) & 1
        if col.any():
            d[f"c{bit}"] = col.astype(np.int8)
    return d


OUTCOMES = {"n_open1", "n_high1", "n_low1", "n_close1", "n_o2h1", "n_o2c1", "n_high5", "n_spike5", "n_close5",
            "n_high20", "n_close20", "n_high125", "n_close125"}


def features(d):
    return [c for c in d.columns if c not in OUTCOMES and c not in ("symbol", "market", "day", "mask", "mkt_spikes")]


def evaluate(name, d, feats, out):
    meaning, hit_of, pos_of, ahead = TARGETS[name]
    d = d[d[LABEL_COLUMN[name]].notna()]
    days = np.sort(d["day"].unique())
    if len(days) < HOLDOUT_DAYS + ahead + 60:
        out.append(f"\n## {name}: too few sessions ({len(days)})")
        return
    test_from = days[-HOLDOUT_DAYS]
    train_until = days[max(0, len(days) - HOLDOUT_DAYS - ahead)]  # a gap, so no training outcome reaches into the test
    train = d[d["day"] < train_until]
    test = d[d["day"] >= test_from]
    y_train = hit_of(train).to_numpy()
    y_test = hit_of(test).to_numpy()
    pos_test = pos_of(test).to_numpy()

    model = HistGradientBoostingClassifier(max_iter=400, learning_rate=0.05, max_leaf_nodes=31, min_samples_leaf=200,
                                           l2_regularization=1.0, early_stopping=True, validation_fraction=0.1,
                                           random_state=7)
    model.fit(train[feats], y_train)
    p = model.predict_proba(test[feats])[:, 1]
    test = test.assign(p=p, hit=y_test, pos=pos_test)

    base_hit = y_test.mean()
    rest = test[~test.hit]
    out.append(f"\n## {name}: {meaning}")
    out.append(f"learned on {len(train):,} closes ({pd.to_datetime(train.day.min(), unit='D').date()} to "
               f"{pd.to_datetime(train.day.max(), unit='D').date()}), judged on {len(test):,} closes of the "
               f"{HOLDOUT_DAYS} sessions from {pd.to_datetime(test_from, unit='D').date()} it never saw")
    out.append(f"any share, no learning: target {pct(base_hit)}; of the rest, ended up {pct(rest.pos.mean())}; "
               f"lost {pct(((~test.hit) & (~test.pos)).mean())}")

    out.append("by how sure the learning was (its own number) → what really happened:")
    out.append("  sure     closes   days with one   target   rest up   lost")
    n_days = test.day.nunique()
    for lo in (0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9):
        s = test[test.p >= lo]
        if len(s) == 0:
            out.append(f"  ≥{lo:.1f}   0")
            continue
        r = s[~s.hit]
        lost = ((~s.hit) & (~s.pos)).mean()
        out.append(f"  ≥{lo:.1f}  {len(s):7,}   {s.day.nunique():3}/{n_days}        {pct(s.hit.mean()):>6}   "
                   f"{pct(r.pos.mean()) if len(r) else '—':>6}   {pct(lost):>6}")

    out.append("the K most likely shares each evening:")
    out.append("   K   target   rest up   lost   days at least one hit   random K: target / days with a hit")
    rng = np.random.default_rng(7)
    for k in (1, 2, 3, 5, 10):
        top = test.sort_values("p", ascending=False).groupby("day").head(k)
        r = top[~top.hit]
        days_hit = top.groupby("day").hit.any().mean()
        rnd = test.assign(r=rng.random(len(test))).sort_values("r").groupby("day").head(k)
        rnd_days = rnd.groupby("day").hit.any().mean()
        out.append(f"  {k:2}   {pct(top.hit.mean()):>6}   {pct(r.pos.mean()) if len(r) else '—':>6}   "
                   f"{pct(((~top.hit) & (~top.pos)).mean()):>6}   {pct(days_hit):>6}                  "
                   f"{pct(rnd.hit.mean())} / {pct(rnd_days)}")

    # The user's bar on the evenings' top picks and on the surest closes.
    passes = []
    for lo in np.arange(0.3, 0.96, 0.05):
        s = test[test.p >= lo]
        if len(s) < 30:
            continue
        r = s[~s.hit]
        if s.hit.mean() >= 0.60 and (len(r) == 0 or r.pos.mean() >= 0.40):
            passes.append(f"sure ≥{lo:.2f}: {len(s)} closes on {s.day.nunique()} of {n_days} days, target {pct(s.hit.mean())}, "
                          f"rest up {pct(r.pos.mean()) if len(r) else '—'}")
    out.append("meets the bar (target 60%+, rest up 40%+, at least 30 closes): " + ("; ".join(passes[:3]) if passes else "no"))

    # What the shares that hit had before, against the ones that did not (learning period), the clearest first.
    hits = train[hit_of(train)]
    others = train[~hit_of(train)]
    rows = []
    for c in feats:
        a, b = hits[c].astype(np.float64), others[c].astype(np.float64)
        sd = np.nanstd(np.concatenate([a.to_numpy(), b.to_numpy()]))
        if not np.isfinite(sd) or sd == 0:
            continue
        rows.append((abs(np.nanmean(a) - np.nanmean(b)) / sd, c, np.nanmedian(a), np.nanmedian(b)))
    rows.sort(reverse=True)
    out.append("before the hits, against the rest (median), the clearest differences:")
    for gap, c, a, b in rows[:10]:
        out.append(f"  {c:14} {a:10.4g} vs {b:10.4g}   (gap {gap:.2f} sd)")


def main():
    d = load()
    out = [f"# Can learning pick the shares that go up next? ({len(d):,} closes of {d.symbol.nunique():,} shares, "
           f"{pd.to_datetime(d.day.min(), unit='D').date()} to {pd.to_datetime(d.day.max(), unit='D').date()})"]
    jumps = d.assign(h=d.n_high1 >= 0.08, c=d.n_close1 >= 0.08).groupby("day")[["h", "c"]].sum()
    out.append(f"shares whose next session's high was 8%+ over the close, a day (all shares): median {jumps.h.median():.0f}, "
               f"fewest {jumps.h.min():.0f}; that closed 8%+ up: median {jumps.c.median():.0f}")
    feats = features(d)
    liquid = d[d.turnover_cr >= MIN_TURNOVER_CR]
    out.append(f"traded enough for the app (median ≥ {MIN_TURNOVER_CR} crore a session): {len(liquid):,} closes of {liquid.symbol.nunique():,} shares")
    for name in TARGETS:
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


if __name__ == "__main__":
    main()
