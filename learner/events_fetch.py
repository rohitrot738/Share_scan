# Keeps the stores of learner/events.py, from NSE's archive host only (its API refuses GitHub's runners):
#
#   python3 -I learner/events_fetch.py filings sambhavna-filings.json.gz
#       one read of NSE's RSS feed of announcements (about its latest 7 hours), run every hour by
#       .github/workflows/filings.yml and once more by the evening job just before it learns
#   python3 -I learner/events_fetch.py market sambhavna-market.json.gz --big-money big-money-store.json.gz --minutes 15
#       NSE's delivery files read back five years, newest missing first, within the minutes given, and the big-money
#       store's bulk/block deals
import argparse
import collections
import datetime
import gzip
import json
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import events as ev  # noqa: E402
from bigmoney.nse_files import fetch_delivery, parse_delivery  # noqa: E402
from cr360.build_app_cache import (BROWSER_UA, IST, SME_URLS, UNIVERSE_URL, company_key, http_get,  # noqa: E402
                                   nse_listings)

FEED = "https://nsearchives.nseindia.com/content/RSS/Online_announcements.xml"
YEARS = 5
PAUSE = 0.3  # seconds between two of NSE's files
LATE_DAYS = 3  # a weekday this old with no file was no session; a newer one may only be late
SILENT = 5  # files in a row NSE did not answer for (network trouble, 403, 5xx), after which a run stops


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


def read_gz(path, default):
    try:
        with gzip.open(path, "rt", encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def write_gz(path, value):
    with gzip.open(path + ".tmp", "wt", encoding="utf-8") as f:
        json.dump(value, f, separators=(",", ":"))
    os.replace(path + ".tmp", path)


def listing_names(get=http_get):
    """NSE's main board and SME lists as (company_key → symbol, symbols)."""
    listed = {}
    for url, market in [(UNIVERSE_URL, "nse")] + [(u, "sme") for u in SME_URLS]:
        status, text, _ = get(url, "text/csv", BROWSER_UA, 60, "https://www.nseindia.com/")
        if status == 200:
            for symbol, u in nse_listings(text, market).items():
                listed.setdefault(symbol, u)
            if market == "sme":
                break
    return {company_key(u["name"]): s for s, u in listed.items()}, set(listed)


def read_filings(path, get=http_get):
    """One read of the feed into the store at [path]. A read that brings nothing leaves the store as it was and is
    not an error: the next hour's read covers it, and a longer gap is kept as one."""
    store = read_gz(path, None) or ev.empty_filings()
    status, text, _ = get(FEED, "application/rss+xml", BROWSER_UA, 60, "https://www.nseindia.com/")
    items = ev.parse_feed(text) if status == 200 else []
    if not items:
        log(f"feed: {status}, nothing read")
        return 0
    names, symbols = listing_names(get)
    if not symbols:
        log("NSE's lists did not come, so the filings cannot be matched")
        return 0
    for i in items:
        i["key"] = company_key(i["name"])
    now = datetime.datetime.now(IST).strftime("%Y-%m-%d %H:%M")
    got = ev.add_filings(store, items, names, symbols, now)
    write_gz(path, store)
    kept = sum(len(v) for v in store["filings"].values())
    kinds = collections.Counter(ev.kind(i["subject"]) for i in items)
    missed = [i["name"] for i in items if ev.match(i, names, symbols) is None and "NAV" not in i["subject"]]
    log(f"unmatched, not a fund's NAV: {len(missed)} {missed[:15]}")
    log(f"kinds: {dict(kinds)}; subjects: {collections.Counter(i['subject'] for i in items).most_common(25)}")
    log(f"feed: {len(items)} items {min(i['time'] for i in items)}..{max(i['time'] for i in items)}; "
        f"{got['added']} new, {got['unmatched']} unmatched, gap {got['gap']}; {kept} kept, spans {store['spans'][-3:]}")
    return 0


def top_up_delivery(store, today, until, get=http_get, pause=PAUSE, years=YEARS):
    """Reads the delivery files of the weekdays back [years] that the store has neither read nor marked as no
    session, newest first, until [until]; how many sessions it added. A weekday is marked as no session only when
    NSE answered that it has no file; one it did not answer for is asked again on the next run, and [SILENT] of
    those in a row end this one."""
    have = set(store["days"]) | set(store["none"])
    first = today - datetime.timedelta(days=round(365 * years))
    added = silent = 0
    x = today
    while x >= first:
        iso = x.isoformat()
        if x.weekday() < 5 and iso not in have:
            if time.time() > until:
                break
            answers = []
            text = fetch_delivery(x, lambda *a, **k: answers.append(get(*a, **k)) or answers[-1])
            day, rows = parse_delivery(text) if text else (None, {})
            if day == iso and rows:
                ev.add_delivery(store, iso, {s: r.deliv_pct for s, r in rows.items()})
                added += 1
                silent = 0
            elif answers and answers[-1][0] in (200, 404):  # NSE answered: it has no file for the day
                silent = 0
                if (today - x).days >= LATE_DAYS:
                    store["none"].append(iso)
            else:
                silent += 1
                if silent >= SILENT:
                    last = answers[-1][0] if answers else None
                    log(f"delivery: NSE did not answer for {silent} files in a row (last {last}); "
                        "the rest wait for the next run")
                    break
            if pause:
                time.sleep(pause)
        x -= datetime.timedelta(days=1)
    return added


def keep_market(path, big_money, minutes):
    store = ev.unpack_market(read_gz(path, {}) or {})
    big = read_gz(big_money, None) if big_money else None
    deals = ev.add_deals(store, big) if big else 0
    today = datetime.datetime.now(IST).date()
    added = top_up_delivery(store, today, time.time() + minutes * 60)
    write_gz(path, ev.pack_market(store))
    days = sorted(store["days"])
    log(f"delivery: {added} sessions added, {len(days)} held ({days[0] if days else None}..{days[-1] if days else None}), "
        f"{len(store['none'])} weekdays without a file; deals: {deals} new, {store['deals_from']}..{store['deals_to']}")
    return 0


def main():
    a = argparse.ArgumentParser()
    a.add_argument("what", choices=["filings", "market"])
    a.add_argument("store")
    a.add_argument("--big-money")
    a.add_argument("--minutes", type=float, default=15)
    args = a.parse_args()
    if args.what == "filings":
        return read_filings(args.store)
    return keep_market(args.store, args.big_money, args.minutes)


if __name__ == "__main__":
    sys.exit(main())
