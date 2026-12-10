# The news 🎯 संभावना's learning reads (learner/sambhavna.py): companies' filings, delivery and bulk/block deals, as
# numbers in every row, each counting only what was public by the evening. learner/events_fetch.py keeps the stores.
#
#   filings (sambhavna-filings.json.gz): NSE's RSS feed of announcements, read every hour from 10 Dec 2026 on;
#       {"v": 1, "spans": [[from, to]...], "filings": {symbol: [[time, kind, id]...]}}, times "YYYY-MM-DD HH:MM" IST.
#       The spans are the stretches held without a gap.
#   market (sambhavna-market.json.gz): NSE's delivery files, five years back, and the big-money store's deals;
#       in memory {"days": {date: {symbol: delivery %}}, "none": [weekdays with no file], "deals": {symbol:
#       [[date, side, rupees, client]...]}, "deals_from": date, "deals_to": date}; on disk the days as arrays.
#
# The numbers (CODES) of a row of session s:
#   fil_any1, fil_results1   filings, and results filings, since the last evening (the last session's 18:30 IST to
#                            s's 18:30)
#   fil_any5, fil_order5     filings, and order or contract filings, in the last five evenings
#   deliv, deliv_20          the previous session's delivery share, and that against its 20-session average (s's own
#                            file is often out after the evening job starts)
#   deal_net5                net bulk/block buying, ₹ crore, in the five sessions before s
# Blank where the source does not cover the evening, and for BSE-only shares (NSE's files have none of theirs).
import bisect
import datetime
import hashlib
import html
import re

import numpy as np
import pandas as pd

CUTOFF = "18:30"
KINDS = ("results", "order", "board", "outcome", "rating", "action", "other")
CODES = ("fil_any1", "fil_results1", "fil_any5", "fil_order5", "deliv", "deliv_20", "deal_net5")
FILING_CODES = CODES[:4]
MARKET_CODES = CODES[4:]
WIDE = 5  # evenings or sessions of the wider counts
DELIV_AVG = 20
DELIV_MIN = 15  # sessions of the 20 with a delivery figure, for the average to count
CRORE = 1e7
NSE_MARKETS = ("NSE", "NSE_SME")

# A subject's kind: the first that matches; a clarification, a court's or a regulator's order is none of them.
NOT_NEWS = re.compile(r"clarification|tribunal|nclt|court|penalt|sebi order|show cause", re.I)
KIND_WORDS = [
    ("results", re.compile(r"financial results?|integrated filing.{0,3}financial|\bresults?\b", re.I)),
    ("order", re.compile(r"bagging|receiving of orders?|\borders?\b|contracts?\b|letter of (intent|award)|\blo[ai]\b", re.I)),
    ("outcome", re.compile(r"outcome of (the )?board meeting", re.I)),
    ("board", re.compile(r"board meeting", re.I)),
    ("rating", re.compile(r"credit rating", re.I)),
    ("action", re.compile(r"dividend|bonus|split|sub-?division|buy ?back|record date|rights issue", re.I)),
]


def kind(subject):
    """A filing's kind from its subject."""
    if NOT_NEWS.search(subject or ""):
        return "other"
    for name, words in KIND_WORDS:
        if words.search(subject or ""):
            return name
    return "other"


# ---- The feed ----

ITEM = re.compile(r"<item>(.*?)</item>", re.S)
FIELD = {f: re.compile(rf"<{f}>(.*?)</{f}>", re.S) for f in ("title", "link", "description", "pubDate")}


def _minute(text):
    for fmt in ("%d-%b-%Y %H:%M:%S", "%d-%b-%Y %H:%M"):
        try:
            return datetime.datetime.strptime(text.strip(), fmt).strftime("%Y-%m-%d %H:%M")
        except ValueError:
            continue
    return None


def parse_feed(xml):
    """NSE's RSS feed as [{name, link, subject, time}], the subject after "|SUBJECT:" (else the description)."""
    out = []
    for body in ITEM.findall(xml or ""):
        got = {f: html.unescape((p.search(body).group(1) if p.search(body) else "").strip()) for f, p in FIELD.items()}
        when = _minute(got["pubDate"])
        if not got["title"] or not when:
            continue
        desc = got["description"]
        subject = desc.split("|SUBJECT:", 1)[1] if "|SUBJECT:" in desc else desc
        out.append({"name": got["title"], "link": got["link"], "subject": subject.strip(), "time": when})
    return out


def match(item, names, symbols):
    """The NSE symbol of a feed item: its file's name when that begins with a symbol ("SWASTIKAINFRA_0512..."), else
    its company's name ([item]["key"], as cr360's company_key writes it) in [names]; None when neither matches."""
    file = item.get("link", "").rsplit("/", 1)[-1]
    head = file.split("_", 1)[0].upper() if "_" in file else ""
    if head in symbols:
        return head
    return names.get(item.get("key"))


def empty_filings():
    return {"v": 1, "spans": [], "filings": {}}


def add_filings(store, items, names, symbols, now):
    """Adds a read of the feed made at [now]: its matched filings, once each, and the span it covers, joined to the
    last when the feed reaches back to it, else a new one (the filings between went unread)."""
    if not items:
        return {"added": 0, "unmatched": 0, "gap": False}
    oldest = min(i["time"] for i in items)
    spans = store["spans"]
    gap = bool(spans) and oldest > spans[-1][1]
    if spans and not gap:
        spans[-1][1] = max(spans[-1][1], now)
    else:
        spans.append([oldest, now])
    added = unmatched = 0
    for i in items:
        symbol = match(i, names, symbols)
        if symbol is None:
            unmatched += 1
            continue
        fid = hashlib.sha1(f"{i['time']}|{i['subject']}|{i['link']}".encode()).hexdigest()[:10]
        kept = store["filings"].setdefault(symbol, [])
        if any(f[2] == fid for f in kept):
            continue
        kept.append([i["time"], kind(i["subject"]), fid])
        added += 1
    return {"added": added, "unmatched": unmatched, "gap": gap}


# ---- The market store ----

def empty_market():
    return {"days": {}, "none": [], "deals": {}, "deals_from": None, "deals_to": None}


def add_delivery(store, day, pct):
    """A session's delivery % by symbol, a figure to one place."""
    store["days"][day] = {s: round(float(v), 1) for s, v in pct.items() if v is not None}


def add_deals(store, big):
    """The big-money store's deals ([date, side, rupees, shares, client, kind]) kept as [date, side, rupees, client],
    each once; how many were new."""
    added = 0
    first = None
    for symbol, deals in (big.get("deals") or {}).items():
        kept = store["deals"].setdefault(symbol, [])
        have = {tuple(k) for k in kept}
        for r in deals:
            row = [r[0], r[1], float(r[2]), r[4] if len(r) > 4 else None]
            first = r[0] if first is None or r[0] < first else first
            if tuple(row) not in have:
                kept.append(row)
                have.add(tuple(row))
                added += 1
        kept.sort(key=lambda x: x[0])
    if first:
        store["deals_from"] = min(first, store["deals_from"] or first)
    if big.get("dates"):
        store["deals_to"] = max(big["dates"][-1], store["deals_to"] or "")
    return added


def pack_market(store):
    """The store as written: the days' figures as one array a symbol, lined up with the dates."""
    dates = sorted(store["days"])
    symbols = sorted({s for v in store["days"].values() for s in v})
    return {"v": 1, "dates": dates, "deliv": {s: [store["days"][d].get(s) for d in dates] for s in symbols},
            "none": sorted(store["none"]), "deals": store["deals"], "deals_from": store["deals_from"],
            "deals_to": store["deals_to"]}


def unpack_market(obj):
    days = {d: {} for d in obj.get("dates", [])}
    for s, values in (obj.get("deliv") or {}).items():
        for d, v in zip(obj["dates"], values):
            if v is not None:
                days[d][s] = v
    return {"days": days, "none": list(obj.get("none") or []), "deals": obj.get("deals") or {},
            "deals_from": obj.get("deals_from"), "deals_to": obj.get("deals_to")}


# ---- The columns ----

def _iso(day):
    return (datetime.date(1970, 1, 1) + datetime.timedelta(days=int(day))).isoformat()


def _window(values, wide, lag=0):
    """Per row of [values] (symbols × sessions), the sum over the [wide] sessions ending [lag] before each."""
    c = np.concatenate([np.zeros((values.shape[0], 1)), np.cumsum(values, axis=1)], axis=1)
    out = np.full(values.shape, np.nan)
    n = values.shape[1]
    for i in range(wide - 1 + lag, n):
        out[:, i] = c[:, i + 1 - lag] - c[:, i + 1 - lag - wide]
    return out


def _covered(ok, wide, lag=0):
    """Whether every session of each window (as _window's) is covered."""
    return _window(ok[None, :].astype(float), wide, lag)[0] == wide


def columns(d, filings, market):
    """The event numbers of rows [d] (symbol, market, day) from the stores (either may be None): a frame on d's
    index with the codes of the stores given."""
    out = pd.DataFrame(index=d.index)
    if filings is None and market is None:
        return out
    sessions = np.sort(d.day.unique())
    dates = [_iso(x) for x in sessions]
    n = len(sessions)
    nse = d.market.isin(NSE_MARKETS).to_numpy()
    symbols = sorted(d.symbol[nse].unique())
    at = {s: k for k, s in enumerate(symbols)}
    row_sym = np.array([at.get(s, -1) if ok else -1 for s, ok in zip(d.symbol, nse)])
    row_day = np.searchsorted(sessions, d.day.to_numpy())

    def pick(matrix):
        v = np.full(len(d), np.nan, dtype=np.float32)
        ok = row_sym >= 0
        v[ok] = matrix[row_sym[ok], row_day[ok]]
        return v

    if filings is not None:
        cuts = [f"{x} {CUTOFF}" for x in dates]
        counts = {g: np.zeros((len(symbols), n)) for g in ("any", "results", "order")}
        for symbol, kept in filings.get("filings", {}).items():
            k = at.get(symbol)
            if k is None:
                continue
            for t, kd, _ in kept:
                i = bisect.bisect_right(cuts, t)
                if i < n:
                    counts["any"][k, i] += 1
                    if kd in counts:
                        counts[kd][k, i] += 1
        spans = filings.get("spans", [])
        ok = np.array([i > 0 and any(a <= cuts[i - 1] and b >= cuts[i] for a, b in spans) for i in range(n)])
        one, wide = _covered(ok, 1), _covered(ok, WIDE)
        for code, group, w, cov in (("fil_any1", "any", 1, one), ("fil_results1", "results", 1, one),
                                    ("fil_any5", "any", WIDE, wide), ("fil_order5", "order", WIDE, wide)):
            m = _window(counts[group], w)
            m[:, ~cov] = np.nan
            out[code] = pick(m)

    if market is not None:
        days = market.get("days", {})
        known = sorted(days)
        col = {x: j for j, x in enumerate(known)}
        dv = np.full((len(symbols), len(known)), np.nan)
        for j, x in enumerate(known):
            for s, v in days[x].items():
                k = at.get(s)
                if k is not None:
                    dv[k, j] = v
        has = np.isfinite(dv)
        total = _window(np.where(has, dv, 0.0), DELIV_AVG)
        count = _window(has.astype(float), DELIV_AVG)
        mean = np.where(count >= DELIV_MIN, total / np.maximum(count, 1), np.nan)
        prev = np.array([col.get(dates[i - 1], -1) if i > 0 else -1 for i in range(n)])
        deliv = np.full((len(symbols), n), np.nan)
        avg = np.full((len(symbols), n), np.nan)
        for i in np.nonzero(prev >= 0)[0]:
            deliv[:, i] = dv[:, prev[i]]
            avg[:, i] = mean[:, prev[i]]
        out["deliv"] = pick(deliv / 100)
        with np.errstate(invalid="ignore", divide="ignore"):
            out["deliv_20"] = pick(np.where(avg > 0, deliv / avg, np.nan))

        net = np.zeros((len(symbols), n))
        index = {x: i for i, x in enumerate(dates)}
        for symbol, deals in (market.get("deals") or {}).items():
            k = at.get(symbol)
            if k is None:
                continue
            for r in deals:
                i = index.get(r[0])
                if i is not None:
                    net[k, i] += (1 if r[1] == "buy" else -1) * float(r[2]) / CRORE
        first, last = market.get("deals_from"), market.get("deals_to")
        ok = np.array([bool(first and last and first <= x <= last) for x in dates])
        m = _window(net, WIDE, lag=1)
        m[:, ~_covered(ok, WIDE, lag=1)] = np.nan
        out["deal_net5"] = pick(m)
    return out
