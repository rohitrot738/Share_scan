# 🎯 संभावना: each market evening (.github/workflows/sambhavna.yml), learns from the rows learner/SambhavnaRows.kt
# wrote (every close of five years of the shares that trade enough) what came before a rise, and names the shares
# likely to rise next for each of the five targets. Writes three files the app and the next evening read:
#
#   sambhavna.json         the evening's names per target, the check and the track record (the app reads this one)
#   sambhavna-check.json   the check: each target's rule judged on four three-month windows the learning never saw
#   sambhavna-record.json  every name ever published and what came of it
#   sambhavna-jumps.json.gz  tonight's "कल 8%" chance of every share, kept for tomorrow's jump check, and its log
#
#     python3 -I learner/sambhavna.py rows.csv.gz [--check]
#
# A share named in the evening is bought at the next session's open; one locked at its upper limit all that session
# (high = low, opened above the close) could not be bought and is counted apart; one locked at its lower limit is bought
# like any other. A name reaches its target when the best price within the target's sessions is the target above the
# open; else its result is the close at the end. A target is shown only when its check meets the bar (60%+ reach the
# target, at most 20% end at a loss, at least 30 named) and, once its live record has 30 names, that meets it too.
# A target that is not shown still names its shares: the app puts them on a tab marked ⚠, off the list and the notice.
#
# 🔴 "उछाल से पहले" (quiet5) names a share while it is still quiet, before it moves (the red mark on a chart, not the
# yellow one at the top of a run): a close is quiet when that session it moved under 2% either way, under 5% over five
# sessions, its high-low span was under 4% of the price and its volume under 1.2 times its 50-session average (QUIET).
# It learns only from quiet closes which of them rose 8% over the next open within five sessions, and names the surest
# five quiet shares an evening. It alone also learns from the stretch before (the blue on the chart: BLUE, how long the
# price kept within a 15% band, the span of the last 20 and 60 sessions, their volume and where the close sits in them),
# so it learns on the blue and tells on the red. Every share the rows builder reads is judged, not one.
#
# "कल 5% उछाल" (jump5) is named by signs, not by the surest few: every share carrying the user's four signs of a coming
# jump (learner/signs.py BASE) and any the weekly sign search added, ordered by the learning, which for it learns only
# from shares that carried the four. Its check names each window by the signs searched for before that window.
#
# The rows also carry the news (learner/events.py): filings, delivery and bulk/block deals, from the stores given with
# --filings and --market, each counting only what was public by the evening. The learning learns from them; the sign
# search may use one tonight only where it covered the sessions of two of the check's windows.
#
# Every row also carries how its industry moved that session (sec_chg1, sec_up5, vs_sec) and, from the 15-minute store
# learner/early.py keeps (--intraday), how the share traded in its last hour (lh_chg, lh_vol).
#
# The candles (learner/frames.py): next to the daily candle every row carries a week's (w1_...) and, from the store
# (--frames-store), 1-, 3-, 5-, 10-, 15- and 30-minute and 1- and 4-hour ones. None joins the learning by itself: the
# comparison (--compare, one candle a run, Saturday's check) judges each against the daily learning on the windows it
# covers, and --compared keeps, per target, the one that helped most (sambhavna-frames.json); that target then learns
# from it, its check included, and the jump target's sign search may use it. Each entry carries its table.
#
# 🔍 उछाल की जाँच ("jumps" in sambhavna.json): the latest session's shares that closed 8%+ over the close before, and
# what the evening before knew of each: its "कल 8%" chance and rank as computed that evening (kept overnight in
# sambhavna-jumps.json.gz, never computed again by a learning that has seen the jump), how many of the four jump signs it
# carried, whether any tab named it, and its news; with how many risers were foreseen tonight and over 30 sessions, and
# what the risers of the last 60 sessions had in common the evening before. 🚀 उछाल शुरू's table (learner/early.py,
# --early) is passed on as "early".
import argparse
import collections
import datetime
import gzip
import json
import math
import os
import sys
from dataclasses import dataclass

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import events as ev  # noqa: E402
import frames as fr  # noqa: E402
import signs as sg  # noqa: E402

WINDOW = 63  # about three months of sessions
WINDOWS = 4  # the check's windows, newest first
STEP = 126  # sessions between the windows' starts, about six months
BAR_HIT = 0.60
BAR_LOST = 0.20
BAR_NAMED = 30
RECORD_SESSIONS = 30  # the track record the app shows
RECORD_KEEP_DAYS = 400
CHECK_DAYS = 6  # the check is run again when older than this
BUCKET = 0.1  # the past count of a like chance: checked closes within this band of chance
WHY_TOP = 0.2  # a reason is given where the share is in the top fifth of all shares that evening


@dataclass(frozen=True)
class Rule:
    """Which shares an evening names: the surest [top] whose chance is at least [floor]; or, with [signs], every
    share carrying the base signs and the added ones, surest first. With [quiet], only shares quiet that session
    (QUIET) are named, and learned from."""
    top: int
    floor: float = 0.0
    signs: bool = False
    quiet: bool = False


# A quiet close (उछाल से पहले): moved under 2% that session and under 5% over five, spanned under 4% of its price, on
# volume under 1.2 times its 50-session average. Signs as learner/signs.py writes them; a blank is not quiet.
QUIET = [["chg1", "<=", 0.02], ["chg1", ">=", -0.02], ["chg5", "<=", 0.05], ["chg5", ">=", -0.05],
         ["range", "<=", 0.04], ["vol1_50", "<=", 1.2]]


def from_open(gain, d):
    """A gain over the close, as a gain over the next session's open."""
    return (1 + gain) / (1 + d.n_open1) - 1


# id: (gain to the best price, gain at the end, target, sessions, the rule)
TARGETS = {
    "day": (lambda d: d.n_o2h1, lambda d: d.n_o2c1, 0.01, 1, Rule(top=3)),
    "swing": (lambda d: from_open(d.n_high20, d), lambda d: from_open(d.n_close20, d), 0.05, 20, Rule(top=3, floor=0.8)),
    "spike5": (lambda d: from_open(d.n_high5, d), lambda d: from_open(d.n_close5, d), 0.08, 5, Rule(top=5, floor=0.7)),
    "spike1": (lambda d: d.n_o2h1, lambda d: d.n_o2c1, 0.08, 1, Rule(top=1)),
    "month": (lambda d: from_open(d.n_high125, d), lambda d: from_open(d.n_close125, d), 0.20, 125, Rule(top=1)),
    "jump5": (lambda d: d.n_o2h1, lambda d: d.n_o2c1, 0.05, 1, Rule(top=0, signs=True)),
    "quiet5": (lambda d: from_open(d.n_high5, d), lambda d: from_open(d.n_close5, d), 0.08, 5, Rule(top=5, quiet=True)),
    # गिरावट: shares likely to fall, sold at the next session's open. "Gain" is the fall from that sale: how far under
    # it the lowest price went, and how far under it the share ended (under 0: it ended over the sale, which cost).
    "fall1": (lambda d: -from_open(d.n_low1, d), lambda d: -d.n_o2c1, 0.05, 1, Rule(top=3)),
    "fall5": (lambda d: -from_open(d.n_low5, d), lambda d: -from_open(d.n_close5, d), 0.08, 5, Rule(top=5, floor=0.7)),
    "fall20": (lambda d: -from_open(d.n_low20, d), lambda d: -from_open(d.n_close20, d), 0.10, 20, Rule(top=3, floor=0.8)),
}
ORDER = ["day", "swing", "spike5", "spike1", "month", "jump5", "quiet5", "fall1", "fall5", "fall20"]
FALLS = {"fall1", "fall5", "fall20"}
OUTCOMES = {"n_open1", "n_high1", "n_low1", "n_close1", "n_o2h1", "n_o2c1", "n_high5", "n_spike5", "n_close5",
            "n_high20", "n_close20", "n_high125", "n_close125", "n_low5", "n_low20"}
NOT_FEATURES = OUTCOMES | {"symbol", "market", "sector", "day", "mask", "locked", "best", "end", "p", "p_raw"}
# The reasons a card can give, each with how it stands out: "high" values, "low" ones, or the trend's two together.
WHY = [("spikes60", "high"), ("since_spike", "low"), ("range", "high"), ("vol5_50", "high"), ("chg5", "high"),
       ("chg20", "high"), ("trend", "trend")]
# The blue (learner/SambhavnaRows.kt): the stretch before a quiet close, learned from by the quiet target alone, so the
# other tabs learn as they did. Sessions the close kept within a 15% band, the high-low span of the last 20 and 60
# sessions over the price, 20-session volume over 50, and where the close sits in the 20-session span (0 low, 1 high).
BLUE = ["blue_days", "blue_w20", "blue_w60", "blue_vol", "blue_pos"]
# A quiet card's reasons: its blue first.
QUIET_WHY = [("blue_days", "high"), ("blue_w20", "low"), ("blue_pos", "high"), ("spikes60", "high"),
             ("since_spike", "low"), ("vol5_50", "high")]


def locked(d):
    """Locked all the next session at its upper limit: nobody could buy it at the open."""
    return ((d.n_high1 - d.n_low1).abs() < 1e-6) & (d.n_open1 > 0)


def locked_down(d):
    """Locked all the next session at its lower limit: nobody would buy it from a seller at the open."""
    return ((d.n_high1 - d.n_low1).abs() < 1e-6) & (d.n_open1 < 0)


def locked_for(d, tid):
    """The closes [tid] cannot act on: a fall's could not be sold, a rise's could not be bought."""
    return locked_down(d) if tid in FALLS else d.locked


def pool_of(d, rule):
    """The rows [rule] learns from and names among: a signs rule's carry the base signs, a quiet rule's are quiet."""
    if rule.signs:
        return d[sg.holds(d, sg.BASE)]
    if rule.quiet:
        return d[sg.holds(d, QUIET)]
    return d


def name(d, rule, added=()):
    """The rows an evening names under [rule], from rows with a chance [p]; a signs rule's with the [added] signs."""
    if rule.signs:
        return d[sg.holds(d, sg.BASE + [list(a[:3]) for a in added])].sort_values("p", ascending=False)
    d = pool_of(d, rule)
    s = d[d.p >= rule.floor] if rule.floor > 0 else d
    return s.sort_values("p", ascending=False).groupby("day").head(rule.top)


def outcome(s, target):
    """Of the named rows ([best], [end], [locked]): reached, the rest up, lost, couldn't buy, the mean result."""
    if len(s) == 0:
        return None
    b = s[~s.locked.astype(bool)]
    if len(b) == 0:
        return None
    hit = b.best >= target
    up = (~hit) & (b.end > 0)
    lost = (~hit) & (b.end <= 0)
    rest = int((~hit).sum())
    result = np.where(hit, target, b.end)
    return {
        "named": int(len(b)), "hit": float(hit.mean()), "rest_up": float(up.sum() / rest) if rest else None,
        "lost": float(lost.mean()), "locked": float(s.locked.astype(bool).mean()), "mean": float(np.mean(result)),
    }


def meets(o):
    return o is not None and o["named"] >= BAR_NAMED and o["hit"] >= BAR_HIT and o["lost"] <= BAR_LOST


def rules():
    """Each target's rule as the kept check stores it: [top, floor, target, sessions], and a signs rule's base signs or
    a quiet rule's quiet ones."""
    return {tid: [t[4].top, t[4].floor, t[2], t[3]] + ([[list(b) for b in sg.BASE]] if t[4].signs else [])
            + ([[list(q) for q in QUIET]] if t[4].quiet else [])
            for tid, t in TARGETS.items()}


def check_due(kept, session, forced, events=(), frames=None):
    """Whether to run the check tonight: asked to, none kept, over [CHECK_DAYS] old, or kept for other rules, other
    news numbers ([events]) or other kept candles ([frames])."""
    made = kept.get("made")
    if forced or made is None:
        return True
    if (datetime.date.fromisoformat(session) - datetime.date.fromisoformat(made)).days > CHECK_DAYS:
        return True
    return (set(kept.get("targets", {})) != set(ORDER) or kept.get("rules") != rules()
            or sorted(kept.get("events") or []) != sorted(events) or (kept.get("frames") or {}) != (frames or {}))


def live_ok(record):
    """A live record too short to judge stands; one with enough names must meet the bar."""
    return record is None or record["named"] < BAR_NAMED or meets(record)


def hidden(check, record):
    """Why a target is not shown: "check", "record", or None when it is."""
    if not meets(check):
        return "check"
    if not live_ok(record):
        return "record"
    return None


def past(buckets, p, whole):
    """How checked closes of a like chance did; the whole check's figure when too few were like it."""
    for b in buckets:
        if b["lo"] <= p < b["lo"] + BUCKET + 1e-9 and b["named"] >= BAR_NAMED:
            return {"named": b["named"], "hit": b["hit"]}
    return {"named": whole["named"], "hit": whole["hit"]}


def why(today, row, most=3, codes=None):
    """Up to [most] plain reasons, codes with values, where [row] stands out among [today]'s rows; from [codes]
    (code, way) pairs, WHY when not given."""
    out = []
    n = len(today)
    for code, way in codes or WHY:
        if len(out) >= most:
            break
        if way == "trend":
            if row["vs_sma20"] > 0 and row["vs_sma50"] > 0 and (
                    ((today.vs_sma20 > 0) & (today.vs_sma50 > 0)).mean() <= 0.5):
                out.append(("trend", 1))
            continue
        value = row[code]
        if value is None or (isinstance(value, float) and math.isnan(value)):
            continue
        column = today[code]
        if way == "high":
            share = (column >= value).sum() / n
            stands = share <= WHY_TOP and value > column.median()
        else:
            share = (column <= value).sum() / n
            stands = share <= WHY_TOP and value < column.median()
        if stands:
            out.append((code, int(value) if code in ("spikes60", "since_spike") else round(float(value), 4)))
    return out


def close_of(row):
    return math.exp(row["log_price"])


# ---- Loading and learning ----

# The app's own numbers in the rows give a change in percent (12.0 for 12%) and the ATR as a percent of the price;
# the learner reads them as fractions, as the candles' own numbers are, so a card's reason and a sign read alike.
PERCENT = ("chg1", "chg5", "chg20", "atr_pct")


SECTOR_MIN = 3  # shares of an industry in a session for its numbers to count


def load(path, filings=None, market=None, intraday=None, frames_store=None):
    """The rows, with their industry's numbers, the news numbers of the stores given (learner/events.py), the last
    hour's from the 5-minute store ([intraday]) and the intraday candles' from theirs ([frames_store],
    learner/frames.py); a news or last-hour number with no value on the latest session is left out, so tonight's names
    never meet a blank the learning seldom saw (a candle's join only once compared)."""
    d = pd.read_csv(path, dtype={"symbol": str, "market": str, "sector": str})
    d = fr.fill(d, frames_store)
    for c in PERCENT:
        if c in d.columns:
            d[c] = d[c] / 100
    for c in d.columns:
        if c not in ("symbol", "market", "mask") and d[c].dtype == np.float64:
            d[c] = d[c].astype(np.float32)
    by_day = d.groupby("day")
    d["mkt_up"] = by_day["chg1"].transform(lambda x: (x > 0).mean()).astype(np.float32)
    d["mkt_chg1"] = by_day["chg1"].transform("median").astype(np.float32)
    d["mkt_chg5"] = by_day["chg5"].transform("median").astype(np.float32)
    if "sector" in d.columns:
        d["sector"] = d["sector"].fillna("")
        d = d.assign(_up5=(d.chg1 >= 0.05).astype(np.float32))
        group = d.groupby(["day", "sector"])
        ok = (d.sector != "") & (group["chg1"].transform("size") >= SECTOR_MIN)
        d["sec_chg1"] = group["chg1"].transform("median").where(ok).astype(np.float32)
        d["sec_up5"] = group["_up5"].transform("mean").where(ok).astype(np.float32)
        d["vs_sec"] = (d.chg1 - d.sec_chg1).astype(np.float32)
        d = d.drop(columns="_up5")
    mask = d["mask"].fillna(0).astype(np.int64).to_numpy()
    for bit in range(40):
        col = (mask >> bit) & 1
        if col.any():
            d[f"c{bit}"] = col.astype(np.int8)
    if filings is not None or market is not None:
        cols = ev.columns(d, filings, market)
        latest = (d.day == d.day.max()).to_numpy()
        for c in cols.columns:
            if cols[c][latest].notna().any():
                d[c] = cols[c].astype(np.float32)
            else:
                print(f"{c}: no value on the latest session, left out", flush=True)
    if intraday is not None and len(intraday):
        lh = intraday[["symbol", "market", "day", "lh_chg", "lh_vol"]].drop_duplicates(["symbol", "market", "day"])
        d = d.merge(lh.astype({"day": d.day.dtype}), on=["symbol", "market", "day"], how="left")
        latest = d.day == d.day.max()
        for c in ("lh_chg", "lh_vol"):
            if d.loc[latest, c].notna().any():
                d[c] = d[c].astype(np.float32)
            else:
                d = d.drop(columns=c)
                print(f"{c}: no value on the latest session, left out", flush=True)
    return prepare_outcomes(d)


def events_in(d):
    """The news numbers the rows carry."""
    return [c for c in sg.EVENT_CODES if c in d.columns]


def searchable(checked):
    """The news numbers the jump check could search in two windows or more: the ones tonight's search may use."""
    counts = collections.Counter(c for w in (checked or {}).get("windows", []) for c in w.get("events", []))
    return [c for c in sg.EVENT_CODES if counts[c] >= 2]


def prepare_outcomes(d):
    return d.assign(locked=locked(d))


def features(d):
    """The daily learning's numbers: every column but the outcomes, the keys and the candles (learner/frames.py),
    which join a target's learning only once its comparison keeps them."""
    candles = set(fr.ALL_COLS)
    return [c for c in d.columns if c not in NOT_FEATURES and c not in candles]


def feats_for(tid, feats, extra=()):
    """The features [tid] learns from: a quiet rule's take the blue too, every other's leave it out; and the [extra]
    columns, a kept candle's."""
    base = list(feats) if TARGETS[tid][4].quiet else [f for f in feats if f not in BLUE]
    return base + [c for c in extra if c not in base]


def model():
    from sklearn.ensemble import HistGradientBoostingClassifier
    return HistGradientBoostingClassifier(max_iter=400, learning_rate=0.05, max_leaf_nodes=31, min_samples_leaf=200,
                                          l2_regularization=1.0, early_stopping=True, validation_fraction=0.1,
                                          random_state=7)


def with_outcome(d, tid):
    best_of, end_of, _, _, _ = TARGETS[tid]
    known = d[best_of(d).notna() & d.n_open1.notna()]
    return known.assign(best=best_of(known).astype(np.float32), end=end_of(known).astype(np.float32),
                        locked=locked_for(known, tid).astype(bool))


def fit(train, feats, target):
    """The chance a close can be bought and reaches [target]: the chance it reaches it times the chance it is not
    locked at its upper limit next session."""
    hit = model().fit(train.loc[~train.locked, feats], (train.loc[~train.locked, "best"] >= target).to_numpy())
    lock = model().fit(train[feats], train.locked.to_numpy())

    def chance(rows):
        return hit.predict_proba(rows[feats])[:, 1] * (1 - lock.predict_proba(rows[feats])[:, 1])
    return chance


def named_buckets(every, rule, target):
    """How the closes [rule] would have named did, by their chance in tenths: what a card's "चांस" counts."""
    return buckets_of(name(every, rule), target)


def buckets_of(named, target):
    """How the [named] closes did, by their chance in tenths."""
    out = []
    for lo in np.arange(0.0, 1.0, BUCKET):
        o = outcome(named[(named.p >= lo) & (named.p < lo + BUCKET)], target)
        if o is not None:
            out.append({"lo": round(float(lo), 2), "named": o["named"], "hit": o["hit"]})
    return out


def sign_codes(extra):
    """A kept candle's columns the sign search takes: those it does not have already, the setup bits left out (the
    phone writes no sign of one)."""
    return [c for c in extra if c not in sg.CODES and c not in fr.WEEKLY_SETUP]


def check(d, tid, feats, log=print, fit_with=None, extra=(), cover=None):
    """The target's rule judged on [WINDOWS] three-month windows, each learned only from what came before it. A signs
    rule learns from the base signs' shares only, names each window by the signs searched for before it, and also
    judges the base signs alone ("pool") and the learning's first 10 an evening ("top10"); each window keeps the
    news numbers its search could use ("events"). With [extra] columns (a candle's) the learning and a signs rule's
    search take them too; with [cover] (the sessions a candle covers) only the windows it can judge are run."""
    fit_with = fit_with or fit
    _, _, target, ahead, rule = TARGETS[tid]
    feats = feats_for(tid, feats, extra)
    k = with_outcome(d, tid)
    days = np.sort(k["day"].unique())
    tested, named, windows, pools, tops = [], [], [], [], []
    for w in range(WINDOWS):
        end = len(days) - w * STEP
        start = end - WINDOW
        train_end = start - ahead  # no training outcome reaches into the window
        if train_end < 250:
            break
        if not fr.usable(days, start, end, train_end, cover):
            continue
        test = k[(k.day >= days[start]) & (k.day <= days[end - 1])]
        train = k[k.day < days[train_end]]
        added = []
        train = pool_of(train, rule)
        if rule.signs:
            added = sg.search(train, target, sg.CODES + events_in(d) + sign_codes(extra))["added"]
        chance = fit_with(train, feats, target)
        test = test.assign(p=chance(test))
        tested.append(test)
        names = name(test, rule, added)
        named.append(names)
        o = outcome(names, target)
        windows.append({"from": iso(days[start]), "to": iso(days[end - 1]), **(o or {"named": 0})})
        if rule.signs:
            windows[-1]["signs"] = added
            windows[-1]["events"] = [c for c in events_in(d) if sg.covers(train, c)]
            pools.append(name(test, rule))
            tops.append(names.groupby("day").head(10))
        if rule.quiet:
            pools.append(pool_of(test, rule))
        log(f"  {tid} window {w + 1}: {windows[-1]}")
    if not tested:
        return None
    every = pd.concat(tested)
    names = pd.concat(named)
    whole = outcome(names, target)
    if whole is None:
        return None
    buckets = buckets_of(names, target)
    random_hit = outcome(every, target)["hit"]
    out = {**whole, "evenings": int(every.day.nunique()), "random": random_hit, "windows": windows,
           "buckets": buckets, "passes": meets(whole)}
    if rule.signs:
        out["pool"] = outcome(pd.concat(pools), target)
        out["top10"] = outcome(pd.concat(tops), target)
    if rule.quiet:
        out["pool"] = outcome(pd.concat(pools), target)  # every quiet close: what the surest five are judged against
    return out


def live_signs(d, kept, session, codes=None):
    """The signs tonight's jump5 names are by: searched over every close whose outcome is known, among [codes],
    each kept from the last search with its date; with the common lists (news numbers among them) and the best sign
    that did not hold."""
    tid = "jump5"
    k = with_outcome(d, tid)
    found = sg.search(k[sg.holds(k, sg.BASE)], TARGETS[tid][2], codes or sg.CODES)
    known = k[~k.locked.astype(bool)]
    return {"made": session, "added": sg.keep_since(found["added"], (kept or {}).get("added"), session),
            "tried": found["tried"], "common": sg.common(known, known.best, codes=sg.CODES + events_in(d))}


def chance_today(d, tid, feats, extra=()):
    """The latest session's rows with their chance [p] for [tid]: learned from every close whose outcome is known (a
    signs rule's from the base signs' closes), with the [extra] columns of a kept candle."""
    _, _, target, _, rule = TARGETS[tid]
    k = pool_of(with_outcome(d, tid), rule)
    today = d[d.day == d.day.max()]
    return today.assign(p=fit(k, feats_for(tid, feats, extra), target)(today))


def picks(d, tid, feats, checked, added=(), keep=None, extra=()):
    """The evening's names for [tid]: learned from every close whose outcome is known, applied to the latest; a signs
    rule's learned from the base signs' closes, and named with the [added] signs. Every share's chance goes into
    [keep] when given ([chances_of])."""
    rule = TARGETS[tid][4]
    today = chance_today(d, tid, feats, extra)
    if keep is not None:
        keep.update(chances_of(today))
    out = []
    for _, row in name(today, rule, added).iterrows():
        out.append({
            "symbol": row["symbol"], "market": row["market"], "close": round(close_of(row), 2),
            "chance": round(float(row["p"]), 3), "past": past(checked["buckets"], row["p"], checked),
            "why": [[code, value] for code, value in why(today, row, codes=QUIET_WHY if rule.quiet else None)],
        })
    return out


# ---- the candles' comparison (learner/frames.py) ----

def compare_frame(d, frame, feats, session, tids=None, fit_with=None, log=print):
    """Each target's check with [frame]'s measures added, on the windows the candle covers: "base" is the daily
    learning's own check, "all" every comparable candle together. A candle covering under fr.NEEDED sessions runs
    nothing. The checks keep their windows and whole figures."""
    tids = tids or ORDER
    out = {"frame": frame, "made": session}
    if frame == "base":
        extra, cover = [], None
        out["sessions"] = int(d.day.nunique())
    elif frame == fr.ALL:
        frames = fr.comparable(d)
        out["frames"] = frames
        covers = [fr.covered_days(d, f) for f in frames]
        cover = covers[0] if covers else np.array([])
        for c in covers[1:]:
            cover = np.intersect1d(cover, c)
        extra = fr.present(d, frames)
        out["sessions"] = int(len(cover))
    else:
        cover = fr.covered_days(d, frame)
        extra = fr.present(d, [frame])
        out["sessions"] = int(len(cover))
    targets = {}
    if frame == "base" or (out["sessions"] >= fr.NEEDED and extra):
        for tid in tids:
            try:
                c = check(d, tid, feats, log=log, fit_with=fit_with, extra=extra, cover=cover)
            except Exception as e:  # one target's failure leaves the others
                log(f"comparison of {tid} with {frame} failed: {e!r}")
                c = None
            targets[tid] = None if c is None else {k: v for k, v in c.items() if k not in ("buckets", "pool", "top10")}
    out["targets"] = targets
    return out


def frames_file(results, made):
    """The candles' comparison as sambhavna-frames.json keeps it, from each candle's compare file ([results], keyed
    by candle, "base" and "all" among them): per target the table and the candles kept. None without the base."""
    base = results.get("base")
    if not base:
        return None
    sessions = {f: (results.get(f) or {}).get("sessions", 0) for f in fr.FRAMES + [fr.ALL]}
    in_all = (results.get(fr.ALL) or {}).get("frames") or []
    targets = {}
    for tid in ORDER:
        per = {f: ((results.get(f) or {}).get("targets") or {}).get(tid) for f in fr.FRAMES + [fr.ALL]}
        table, kept = fr.choose((base.get("targets") or {}).get(tid), per, sessions, in_all)
        targets[tid] = {"kept": kept, "table": table}
    return {"version": 1, "made": made, "needed": fr.NEEDED, "targets": targets}


def kept_frames(file):
    """{target: the candles its comparison kept}, the ones with any."""
    return {tid: t["kept"] for tid, t in ((file or {}).get("targets") or {}).items() if t.get("kept")}


# ---- 🔍 उछाल की जाँच ----

JUMP_RISE = 0.08  # a riser closed this far over the close before
JUMP_LIST = 60  # risers listed, highest first
JUMP_TOP = 50  # "in the top 50" by tonight's "कल 8%" chance
JUMP_LOG = 60  # sessions the log keeps
JUMP_RECENT = 30  # sessions the tab sums
JUMP_COMMON = 60  # sessions of risers the common list is of
JUMP_TID = "spike1"


def chances_of(today):
    """Each share's chance [p] and its rank among all (1 = the likeliest): {"SYM|MARKET": [p, rank]}."""
    rank = today.p.rank(ascending=False, method="first").astype(int)
    return {f"{sym}|{mkt}": [round(float(p), 4), int(r)] for sym, mkt, p, r in zip(today.symbol, today.market, today.p, rank)}


def chances_file(kept, session, before, tonight):
    """The chances to keep: the evening before's (a run again tonight still finds them) and tonight's."""
    old = (kept or {}).get("chances") or {}
    out = {before: old[before]} if before in old else {}
    out[session] = tonight
    return out


def num(value, places=4):
    """A number for the file; None when blank."""
    if value is None:
        return None
    try:
        v = float(value)
    except (TypeError, ValueError):
        return None
    return None if math.isnan(v) else round(v, places)


def jumps(d, kept, record, session):
    """The jump check of [session] ("jumps" in sambhavna.json) and the log to keep. [kept] is the chances file
    (sambhavna-jumps.json.gz), [record] the track record with every name each evening published."""
    days = np.sort(d.day.unique())
    latest = days[-1]
    before = iso(days[-2]) if len(days) > 1 else None
    today = d[d.day == latest]
    prev = d[d.day == days[-2]].drop_duplicates(["symbol", "market"]).set_index(["symbol", "market"]) \
        if len(days) > 1 else None
    chances = ((kept or {}).get("chances") or {}).get(before)
    named = collections.defaultdict(set)
    for e in record:
        if e.get("session") == before:
            named[(e["symbol"], e.get("market", "NSE"))].add(e["target"])
    risers = today[today.chg1 >= JUMP_RISE - 1e-9].sort_values("chg1", ascending=False)
    rows = []
    caught = top = 0
    for _, r in risers.iterrows():
        key = (r["symbol"], r["market"])
        b = prev.loc[key] if prev is not None and key in prev.index else None
        c = chances.get(f"{key[0]}|{key[1]}") if chances else None
        tabs = sorted(named.get(key, ()), key=lambda t: ORDER.index(t) if t in ORDER else 99)
        caught += bool(tabs)
        top += bool(c and c[1] <= JUMP_TOP)

        def before_of(code):
            return num(b[code]) if b is not None and code in b.index else None
        signs = None
        if b is not None:
            one = pd.DataFrame([b])
            signs = int(sum(bool(sg.holds(one, [sign]).iloc[0]) for sign in sg.BASE))
        rows.append({
            "symbol": key[0], "market": key[1], "sector": str(r.get("sector") or "") if "sector" in r else "",
            "rise": num(r["chg1"]), "gap": num(r.get("gap")), "vol": num(r.get("vol1_50"), 2),
            "at_high": bool(num(r.get("upper_wick")) is not None and r["upper_wick"] <= 0.001
                            and (num(r.get("body")) or 0) >= 0),
            "locked": bool(num(r.get("range")) is not None and r["range"] < 1e-4),
            "sec_chg1": num(r.get("sec_chg1")), "chance": c[0] if c else None, "rank": c[1] if c else None,
            "signs": signs, "named": tabs, "deliv": before_of("deliv"), "deal_net5": before_of("deal_net5"),
            "filings": before_of("fil_any1"), "filings_day": num(r.get("fil_any1")),
        })
    entry = {"session": session, "count": len(rows), "caught": caught, "top50": top, "kept": chances is not None,
             "risers": rows[:JUMP_LIST]}
    log = [x for x in ((kept or {}).get("log") or []) if x.get("session") != session]
    log = (log + [{"session": session, "risers": len(rows), "caught": caught, "top50": top,
                   "kept": chances is not None}])[-JUMP_LOG:]
    recent = log[-JUMP_RECENT:]
    entry["log30"] = {"sessions": len(recent), "risers": sum(x["risers"] for x in recent),
                      "caught": sum(x["caught"] for x in recent), "top50": sum(x["top50"] for x in recent)}
    entry["common"] = jump_common(d)
    return entry, log


def jump_common(d):
    """What the closes followed by an 8%+ close over close had in common, over the latest [JUMP_COMMON] sessions
    whose next close is known."""
    if "n_close1" not in d.columns:
        return {}
    known = d[d.n_close1.notna()]
    days = np.sort(known.day.unique())[-JUMP_COMMON:]
    rows = known[known.day.isin(days)]
    if not len(rows):
        return {}
    codes = sg.CODES + events_in(d) + [c for c in ("sec_chg1", "sec_up5", "vs_sec", "lh_chg", "lh_vol") if c in d.columns]
    return sg.common(rows, rows.n_close1, codes=codes, thresholds=(JUMP_RISE,))


# ---- The track record ----

def update_record(record, d):
    """Fills in what came of each name whose sessions have passed; [d] holds the rows with [locked]."""
    rows = d.set_index(["symbol", "market", "day"])
    out = []
    for e in record:
        if "result" in e or e["target"] not in TARGETS:
            out.append(e)
            continue
        best_of, end_of, target, _, _ = TARGETS[e["target"]]
        day = iso_day(e["session"])
        key = (e["symbol"], e.get("market", "NSE"), day)
        if key not in rows.index:
            out.append(e)
            continue
        r = rows.loc[[key]]
        best, end = best_of(r).iloc[0], end_of(r).iloc[0]
        if pd.isna(best) or pd.isna(end) or pd.isna(r.n_open1.iloc[0]):
            out.append(e)
            continue
        if bool(locked_for(r, e["target"]).iloc[0]):
            out.append({**e, "result": "locked"})
        elif best >= target:
            out.append({**e, "result": "hit", "gain": target})
        else:
            out.append({**e, "result": "up" if end > 0 else "lost", "gain": round(float(end), 4)})
    return out


def record_summary(record, tid, sessions):
    """How the names of [tid] on [sessions] (ISO dates) did."""
    mine = [e for e in record if e["target"] == tid and e["session"] in set(sessions)]
    done = [e for e in mine if "result" in e]
    bought = [e for e in done if e["result"] != "locked"]
    hit = sum(e["result"] == "hit" for e in bought)
    up = sum(e["result"] == "up" for e in bought)
    lost = sum(e["result"] == "lost" for e in bought)
    n = len(bought)
    return {
        "named": n, "hit": hit / n if n else None, "rest_up": up / (n - hit) if n - hit else None,
        "lost": lost / n if n else None, "locked": (len(done) - n) / len(done) if done else None,
        "mean": float(np.mean([e["gain"] for e in bought])) if n else None,
        "pending": len(mine) - len(done), "sessions": len(set(sessions)),
    }


# ---- The evening ----

def iso(day):
    return (datetime.date(1970, 1, 1) + datetime.timedelta(days=int(day))).isoformat()


def iso_day(text):
    """An ISO date as the rows' day: days since 1970-01-01."""
    return (datetime.date.fromisoformat(text) - datetime.date(1970, 1, 1)).days


def read_json(path, default):
    try:
        with open(path) as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def read_gz(path):
    """A gzipped JSON store; None when it is missing or broken (the rows then go without its numbers)."""
    try:
        with gzip.open(path, "rt", encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        print(f"{path}: not read, its numbers are left out", flush=True)
        return None


def write_json(path, value):
    with open(path + ".tmp", "w") as f:
        json.dump(value, f, ensure_ascii=False, separators=(",", ":"))
    os.replace(path + ".tmp", path)


def evening(tids, checks, record, session, sessions, namer, signs=None, frames=None):
    """Each target's entry in the file, and [record] with tonight's names added. Every target whose check ran names
    its shares by its rule, shown or not: the app gives a held target a tab marked ⚠ and keeps its names off the list
    and the notice, and its live record keeps counting. [namer] (target id, its check) gives the names. A signs rule's
    entry also carries its check's "pool" and "top10" and the [signs] tonight's names are by. Each entry carries its
    candles' comparison ([frames], learner/frames.py): the table and the candles kept."""
    out = []
    for tid in tids:
        _, _, target, ahead, rule = TARGETS[tid]
        summary = record_summary(record, tid, sessions)
        why_hidden = hidden(checks.get(tid), summary)
        named = namer(tid, checks[tid]) if checks.get(tid) else []
        record = record + [{"session": session, "target": tid, "symbol": p["symbol"], "market": p["market"]} for p in named]
        check_out = {k: v for k, v in (checks.get(tid) or {}).items() if k not in ("buckets", "pool", "top10")}
        entry = {"id": tid, "target": target, "sessions": ahead, "top": rule.top, "floor": rule.floor,
                 "hidden": why_hidden, "check": check_out or None, "record": summary, "picks": named}
        compared = ((frames or {}).get("targets") or {}).get(tid) or {}
        entry["frames"] = {"kept": compared.get("kept") or [], "table": compared.get("table") or []}
        if rule.signs:
            entry["pool"] = (checks.get(tid) or {}).get("pool")
            entry["top10"] = (checks.get(tid) or {}).get("top10")
            entry["signs"] = {"base": sg.BASE, "added": (signs or {}).get("added", []),
                              "tried": (signs or {}).get("tried"), "common": (signs or {}).get("common", {})}
        if rule.quiet:
            entry["pool"] = (checks.get(tid) or {}).get("pool")
            entry["quiet"] = QUIET
        out.append(entry)
        print(f"{tid}: hidden={why_hidden}, {len(named)} named", flush=True)
    return out, record


def main():
    a = argparse.ArgumentParser()
    a.add_argument("rows")
    a.add_argument("--check", action="store_true", help="run the check even when the kept one is recent")
    a.add_argument("--out", default="sambhavna.json")
    a.add_argument("--check-file", default="sambhavna-check.json")
    a.add_argument("--record-file", default="sambhavna-record.json")
    a.add_argument("--filings", help="sambhavna-filings.json.gz (learner/events_fetch.py)")
    a.add_argument("--market", help="sambhavna-market.json.gz (learner/events_fetch.py)")
    a.add_argument("--intraday", help="sambhavna-intraday.csv.gz (learner/early.py)")
    a.add_argument("--early", help="early.json, the morning table (learner/early.py)")
    a.add_argument("--jumps-file", default="sambhavna-jumps.json.gz")
    a.add_argument("--frames-store", help="sambhavna-frames.csv.gz, the intraday candles (learner/frames.py)")
    a.add_argument("--frames-file", default="sambhavna-frames.json", help="the candles' comparison: the kept ones")
    a.add_argument("--compared", help="a folder of compare-*.json (--compare): tonight's comparison is made from them")
    a.add_argument("--compare", help="compare one candle (base, all, m1 … w1) and write --compare-out, nothing else")
    a.add_argument("--compare-out", help="where --compare writes (compare-<candle>.json)")
    args = a.parse_args()

    filings = read_gz(args.filings) if args.filings else None
    market = read_gz(args.market) if args.market else None
    intraday = None
    if args.intraday and os.path.exists(args.intraday):
        try:
            intraday = pd.read_csv(args.intraday, usecols=["symbol", "market", "day", "lh_chg", "lh_vol"],
                                   dtype={"symbol": str, "market": str})
        except (OSError, ValueError) as err:
            print(f"{args.intraday}: not read ({err!r}), the last hour is left out", flush=True)
    store = fr.read(args.frames_store) if args.frames_store and os.path.exists(args.frames_store) else None
    d = load(args.rows, filings, ev.unpack_market(market) if market else None, intraday, store)
    events = events_in(d)
    print(f"news numbers: {events}", flush=True)
    feats = features(d)
    latest = int(d.day.max())
    session = iso(latest)
    print(f"{len(d):,} closes of {d.symbol.nunique():,} shares, latest session {session}", flush=True)
    coverage = fr.coverage(d)
    print(f"candles: sessions covered {coverage}", flush=True)

    if args.compare:
        out = compare_frame(d, args.compare, feats, session)
        write_json(args.compare_out or f"compare-{args.compare}.json", out)
        print(f"compared {args.compare}: {len(out['targets'])} targets over {out['sessions']} sessions", flush=True)
        return 0

    frames = read_json(args.frames_file, None)
    if args.compared and os.path.isdir(args.compared):
        results = {}
        for name in sorted(os.listdir(args.compared)):
            if name.startswith("compare-") and name.endswith(".json"):
                r = read_json(os.path.join(args.compared, name), None)
                if isinstance(r, dict) and r.get("frame"):
                    results[r["frame"]] = r
        made = frames_file(results, session)
        if made is not None:
            frames = made
            write_json(args.frames_file, frames)
        print(f"candles compared: {sorted(results)}; kept {kept_frames(frames)}", flush=True)
    kept_map = kept_frames(frames)

    def extra_of(tid):
        return fr.present(d, kept_map.get(tid, []))

    kept = read_json(args.check_file, {})
    if check_due(kept, session, args.check, events, kept_map):
        targets = {}
        for tid in ORDER:
            try:
                targets[tid] = check(d, tid, feats, extra=extra_of(tid))
            except Exception as e:  # one target's failure leaves the others
                print(f"check of {tid} failed: {e!r}", flush=True)
                targets[tid] = None
        try:
            found = live_signs(d, kept.get("signs"), session,
                               sg.CODES + searchable(targets.get("jump5")) + sign_codes(extra_of("jump5")))
        except Exception as e:  # the jump target is then named by its base signs alone
            print(f"sign search failed: {e!r}", flush=True)
            found = None
        kept = {"made": session, "rules": rules(), "events": events, "frames": kept_map, "targets": targets,
                "signs": found}
        write_json(args.check_file, kept)
    checks = kept["targets"]
    found = kept.get("signs") or {"added": [], "tried": None, "common": {}}
    print(f"signs: added {found['added']}, tried {found['tried']}", flush=True)

    record = update_record(read_json(args.record_file, []), d)
    keep_from = (datetime.date.fromisoformat(session) - datetime.timedelta(days=RECORD_KEEP_DAYS)).isoformat()
    record = [e for e in record if e["session"] >= keep_from and e["session"] != session]
    sessions = [iso(x) for x in np.sort(d.day.unique())[-RECORD_SESSIONS - 1:-1]]

    record_before = record
    tonight = {}
    out, record = evening(ORDER, checks, record, session, sessions,
                          lambda tid, c: picks(d, tid, feats, c, found["added"],
                                               keep=tonight if tid == JUMP_TID else None, extra=extra_of(tid)),
                          signs=found, frames=frames)

    jumps_kept = read_gz(args.jumps_file) if os.path.exists(args.jumps_file) else None
    try:
        jump_check, log = jumps(d, jumps_kept, record_before, session)
        print(f"jumps: {jump_check['count']} risers, {jump_check['caught']} named, {jump_check['top50']} in the top "
              f"{JUMP_TOP}, chances kept {jump_check['kept']}", flush=True)
    except Exception as e:  # the rest of the evening stands without it
        print(f"jump check failed: {e!r}", flush=True)
        jump_check, log = None, (jumps_kept or {}).get("log") or []
    if not tonight:
        try:
            tonight = chances_of(chance_today(d, JUMP_TID, feats, extra_of(JUMP_TID)))
        except Exception as e:
            print(f"tonight's chances not kept: {e!r}", flush=True)
    days = np.sort(d.day.unique())
    with gzip.open(args.jumps_file + ".tmp", "wt", encoding="utf-8") as f:
        json.dump({"v": 1, "session": session,
                   "chances": chances_file(jumps_kept, session, iso(days[-2]) if len(days) > 1 else None, tonight),
                   "log": log}, f, separators=(",", ":"))
    os.replace(args.jumps_file + ".tmp", args.jumps_file)

    early = read_json(args.early, None) if args.early else None
    if not (isinstance(early, dict) and early.get("version") == 1):
        early = None

    write_json(args.record_file, record)
    write_json(args.out, {"version": 1, "session": session, "checked": kept["made"],
                          "made": datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=5, minutes=30)))
                          .isoformat(timespec="minutes"), "targets": out, "jumps": jump_check, "early": early,
                          "frames": {"made": (frames or {}).get("made"), "needed": fr.NEEDED, "coverage": coverage}})


if __name__ == "__main__":
    sys.exit(main())
