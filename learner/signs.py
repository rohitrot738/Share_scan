# The signs behind "⚠ कल 5% उछाल" (learner/sambhavna.py's jump5 target), and the learning's own search for more.
#
# A sign is [code, op, value]: a number of the row ("spikes60", the 8% jumps of the last 60 sessions), ">=" or "<=",
# and a value. The tab names every share carrying the user's four BASE signs and any the search added.
#
# What is common (common): of the shares that rose 2%, 3% and 5% above the next open, each code's median against the
# rest's (for a filing count, the share with one or more against the rest's), the largest gaps first. Shown, never
# used to name.
#
# The search (search), once a week and for each of the check's windows on what came before it: on the pool's rows,
# the last TEST sessions are kept apart; on the rest it picks the code, direction and value that most raise the share
# reaching the target, and adds it only when, on the kept-apart sessions, that share rises by HIT_GAIN or more, the
# share lost rises by LOST_SLACK or less, and a session still names MIN_NAMES or more. At most MAX_SIGNS; it stops at
# the first that does not hold. So a sign is in only when it held on sessions it was not found in, and next week's
# search starts again from nothing: a sign that stops holding goes. A code is searched only where it covers the
# sessions (COVER): the news numbers (EVENT_CODES, learner/events.py) are blank before their source's first day.
import math
import operator

import numpy as np
import pandas as pd

BASE = [["spikes60", ">=", 3], ["since_spike", "<=", 10], ["vol1_50", ">=", 1.0], ["range", ">=", 0.05]]
# The codes the search may use and the app can say: each has a Hindi label in the app (SambhavnaSigns).
CODES = ["chg1", "chg5", "chg20", "chg60", "gap", "body", "upper_wick", "day_pos", "range", "vol1_50", "vol5_50",
         "spikes60", "since_spike", "max_up20", "up_streak", "vs_low10", "high_close_20", "vs_sma20", "vs_sma50",
         "rsi", "atr_pct", "turnover_cr", "score", "mkt_chg1", "mkt_up"]
# The news numbers of learner/events.py, by their source; searched and listed like the others where they cover.
EVENT_CODES = {"fil_any1": "filings", "fil_results1": "filings", "fil_any5": "filings", "fil_order5": "filings",
               "deliv": "delivery", "deliv_20": "delivery", "deal_net5": "deals"}
FLAGS = {"fil_any1", "fil_results1", "fil_any5", "fil_order5"}  # counts mostly 0: compared as the share with one
WHOLE = {"spikes60", "since_spike", "up_streak"} | FLAGS  # counts: a sign's value is a whole number
COVER = 0.95  # of the rows' sessions where a code has a value, for it to be searched
THRESHOLDS = (0.02, 0.03, 0.05)  # the rises the common lists are of, above the next open
TEST = 126  # sessions kept apart to judge a sign, about six months
MIN_LEARN = 250  # sessions before them to find it in, about a year
MAX_SIGNS = 3
MIN_NAMES = 5  # a session's names (median) a sign may not go below
HIT_GAIN = 0.02
LOST_SLACK = 0.01
QUANTILES = (0.3, 0.5, 0.7)
MIN_ROWS = 30  # of risers and of the rest, for a code's medians to count
OPS = {">=": operator.ge, "<=": operator.le}


def holds(d, signs):
    """Rows carrying every sign of [signs]; a blank fails, and a code the rows lack fails every row."""
    m = pd.Series(True, index=d.index)
    for sign in signs:
        code, op, value = sign[0], sign[1], sign[2]
        if code not in d.columns:
            return pd.Series(False, index=d.index)
        m &= OPS[op](d[code], value).fillna(False).astype(bool)
    return m


def covers(rows, code):
    """Whether [code] has a value on at least COVER of [rows]' sessions."""
    if code not in rows.columns or len(rows) == 0:
        return False
    return float(rows[code].notna().groupby(rows.day).any().mean()) >= COVER


def rounded(code, value):
    """A median as the file keeps it: a count to one place, any other number to four."""
    return round(float(value), 1 if code in WHOLE else 4)


def threshold(code, op, value):
    """A sign's value: a count to the whole number the sign means (">= 2.5" is ">= 3"), any other to four places."""
    if code in WHOLE:
        return int(math.ceil(value) if op == ">=" else math.floor(value))
    return round(float(value), 4)


def common(d, best, most=5, codes=CODES, thresholds=THRESHOLDS):
    """For each of [thresholds] ("2", "3", "5"): the [most] codes whose median among rows with [best] at or over it
    differs most from the rest's, as [code, risers' median, rest's median, gap in the code's spread]."""
    out = {}
    for t in thresholds:
        up = (best >= t).to_numpy()
        rows = []
        for code in codes:
            if code not in d.columns:
                continue
            x = d[code].to_numpy(dtype=float)
            ok = np.isfinite(x)
            a, b = x[ok & up], x[ok & ~up]
            if len(a) < MIN_ROWS or len(b) < MIN_ROWS:
                continue
            if code in FLAGS:
                pa, pb, p = float((a >= 1).mean()), float((b >= 1).mean()), float((x[ok] >= 1).mean())
                if 0 < p < 1 and pa != pb:
                    rows.append([code, round(pa, 4), round(pb, 4), round((pa - pb) / math.sqrt(p * (1 - p)), 3),
                                 "share"])
                continue
            q1, q3 = np.percentile(x[ok], [25, 75])
            spread = (q3 - q1) or float(np.std(x[ok]))
            if not spread:
                continue
            ma, mb = float(np.median(a)), float(np.median(b))
            if ma == mb:
                continue
            rows.append([code, rounded(code, ma), rounded(code, mb), round((ma - mb) / spread, 3)])
        rows.sort(key=lambda r: -abs(r[3]))
        out[str(round(t * 100))] = rows[:most]
    return out


def per_session(days, sessions):
    """The median names a session, sessions with none counted as none."""
    counts = pd.Series(days).value_counts().reindex(sessions, fill_value=0)
    return float(counts.median()) if len(counts) else 0.0


def candidate(learn, hit, cur, codes, added):
    """The sign that most raises the learn span's share reaching the target among the current names, keeping
    MIN_NAMES a session; None when none does."""
    names = learn[cur]
    h = hit[cur]
    sessions = np.sort(learn.day.unique())
    used = {(s[0], s[1]) for s in added}
    best, best_rate = None, -1.0
    for code in codes:
        if code not in names.columns:
            continue
        x = names[code].to_numpy(dtype=float)
        ok = np.isfinite(x)
        a, b = x[ok & h], x[ok & ~h]
        if len(a) < MIN_ROWS or len(b) < MIN_ROWS:
            continue
        ma, mb = np.median(a), np.median(b)
        if ma == mb:
            continue
        op = ">=" if ma > mb else "<="
        if (code, op) in used:
            continue
        for q in QUANTILES:
            value = threshold(code, op, np.quantile(x[ok], q))
            m = OPS[op](x, value) & ok
            if not m.any() or per_session(names.day.to_numpy()[m], sessions) < MIN_NAMES:
                continue
            rate = float(h[m].mean())
            if rate > best_rate:
                best, best_rate = [code, op, value], rate
    return best


def search(rows, target, codes=CODES):
    """The signs to add to the pool's: [rows] are the pool's rows with a known outcome ("best", "end"), all before
    whatever they will name. {"added": [[code, op, value]...], "tried": the first that did not hold, or None}."""
    rows = rows[~rows.locked.astype(bool)]
    codes = [c for c in codes if covers(rows, c)]
    sessions = np.sort(rows.day.unique())
    if len(sessions) < MIN_LEARN + TEST:
        return {"added": [], "tried": None}
    cut = sessions[-TEST]
    learn, test = rows[rows.day < cut], rows[rows.day >= cut]
    hit_l = (learn.best >= target).to_numpy()
    hit_t = (test.best >= target).to_numpy()
    lost_t = ~hit_t & (test.end <= 0).to_numpy()
    test_sessions = np.sort(test.day.unique())
    cur_l = np.ones(len(learn), dtype=bool)
    cur_t = np.ones(len(test), dtype=bool)
    added, tried = [], None
    for _ in range(MAX_SIGNS):
        sign = candidate(learn, hit_l, cur_l, codes, added)
        if sign is None:
            break
        m_t = holds(test, [sign]).to_numpy()
        after = cur_t & m_t
        holds_up = (after.any() and per_session(test.day.to_numpy()[after], test_sessions) >= MIN_NAMES
                    and hit_t[after].mean() >= hit_t[cur_t].mean() + HIT_GAIN
                    and lost_t[after].mean() <= lost_t[cur_t].mean() + LOST_SLACK)
        if not holds_up:
            tried = sign
            break
        added.append(sign)
        cur_l &= holds(learn, [sign]).to_numpy()
        cur_t = after
    return {"added": added, "tried": tried}


def keep_since(added, previous, today):
    """[added] with the day each sign came in: a sign of the same code and direction as last week's keeps its date."""
    since = {(p[0], p[1]): p[3] for p in previous or [] if len(p) >= 4}
    return [[code, op, value, since.get((code, op), today)] for code, op, value in (s[:3] for s in added)]
