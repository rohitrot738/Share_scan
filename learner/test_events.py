# Tests of learner/events.py and learner/events_fetch.py (no network):  python3 -I learner/test_events.py
import datetime
import os
import sys
import time
import unittest

import numpy as np
import pandas as pd

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import events as ev  # noqa: E402


def day(iso):
    return (datetime.date.fromisoformat(iso) - datetime.date(1970, 1, 1)).days


def rows(dates, symbols=("AAA",), market="NSE"):
    """The learner's rows: every symbol on every date."""
    return pd.DataFrame([{"symbol": s, "market": market, "day": day(x)} for x in dates for s in symbols])


FEED = """<?xml version="1.0"?><rss><channel><title>Announcements</title>
<item><title>Action Construction Equipment Limited</title><link>https://nsearchives.nseindia.in/corporate/xbrl/SAIIM_1.xml</link><description>ACTION CONSTRUCTION EQUIPMENT LIMITED has informed the Exchange about Schedule of Analysts Meet |SUBJECT: Analyst/Investor Meet</description><pubDate>10-Dec-2026 11:09:01</pubDate></item>
<item><title>Swastika Infra Limited</title><link>https://nsearchives.nseindia.in/corporate/SWASTIKAINFRA_05122026162432_RESULT.pdf</link><description>The response of the Company is enclosed. |SUBJECT: Reply to Clarification- Financial results</description><pubDate>10-Dec-2026 04:23:06</pubDate></item>
<item><title>Dr. Lal Path Labs Ltd.</title><link>https://nsearchives.nseindia.com/corporate/xbrl/IT_1.xml</link><description>TYPE OF SECURITY : Equity Shares</description><pubDate>02-May-2026 16:46</pubDate></item>
</channel></rss>"""


class Kinds(unittest.TestCase):
    def test_subjects_become_kinds(self):
        for subject, kind in [("Financial Result Updates", "results"),
                              ("Integrated Filing- Financial", "results"),
                              ("Bagging/Receiving of orders/contracts", "order"),
                              ("Outcome of Board Meeting", "outcome"),
                              ("Board Meeting Intimation", "board"),
                              ("Credit Rating", "rating"),
                              ("Record Date", "action"),
                              ("Dividend", "action"),
                              ("Reply to Clarification- Financial results", "other"),
                              ("Order passed by the National Company Law Tribunal", "other"),
                              ("Analyst/Investor Meet", "other")]:
            self.assertEqual(ev.kind(subject), kind, subject)


class Feed(unittest.TestCase):
    def test_items_carry_name_link_subject_and_minute(self):
        items = ev.parse_feed(FEED)
        self.assertEqual(len(items), 3)
        self.assertEqual(items[0]["name"], "Action Construction Equipment Limited")
        self.assertEqual(items[0]["subject"], "Analyst/Investor Meet")
        self.assertEqual(items[0]["time"], "2026-12-10 11:09")
        self.assertEqual(items[2]["time"], "2026-05-02 16:46")
        self.assertEqual(items[2]["subject"], "TYPE OF SECURITY : Equity Shares")

    def test_a_broken_feed_reads_as_nothing(self):
        self.assertEqual(ev.parse_feed("<html>busy</html>"), [])

    def test_the_link_s_symbol_first_then_the_name(self):
        symbols = {"SWASTIKAINFRA", "ACE", "LALPATHLAB"}
        names = {"actionconstructionequipment": "ACE", "drlalpathlabs": "LALPATHLAB"}
        items = ev.parse_feed(FEED)
        keys = ["actionconstructionequipment", "swastikainfra", "drlalpathlabs"]
        got = [ev.match({**i, "key": k}, names, symbols) for i, k in zip(items, keys)]
        self.assertEqual(got, ["ACE", "SWASTIKAINFRA", "LALPATHLAB"])
        self.assertIsNone(ev.match({"link": "https://x/y.pdf", "key": "unknowncompany"}, names, symbols))


def item(name, t, subject="Financial Result Updates", link="https://x/a.xml"):
    return {"name": name, "key": name.lower(), "link": link, "subject": subject, "time": t}


class FilingsStore(unittest.TestCase):
    names = {"alpha": "AAA", "beta": "BBB"}
    symbols = {"AAA", "BBB"}

    def test_the_first_read_opens_a_span_and_keeps_matched_filings(self):
        store = ev.empty_filings()
        got = ev.add_filings(store, [item("alpha", "2026-12-10 09:00"), item("gamma", "2026-12-10 10:00")],
                             self.names, self.symbols, "2026-12-10 11:17")
        self.assertEqual(got, {"added": 1, "unmatched": 1, "gap": False})
        self.assertEqual(store["spans"], [["2026-12-10 09:00", "2026-12-10 11:17"]])
        self.assertEqual(store["filings"]["AAA"][0][:2], ["2026-12-10 09:00", "results"])

    def test_an_overlapping_read_extends_the_span_without_repeats(self):
        store = ev.empty_filings()
        ev.add_filings(store, [item("alpha", "2026-12-10 09:00")], self.names, self.symbols, "2026-12-10 11:17")
        got = ev.add_filings(store, [item("alpha", "2026-12-10 09:00"), item("beta", "2026-12-10 12:00")],
                             self.names, self.symbols, "2026-12-10 12:17")
        self.assertEqual(got["added"], 1)
        self.assertFalse(got["gap"])
        self.assertEqual(store["spans"], [["2026-12-10 09:00", "2026-12-10 12:17"]])
        self.assertEqual(len(store["filings"]["AAA"]), 1)

    def test_a_feed_past_the_last_read_starts_a_new_span(self):
        store = ev.empty_filings()
        ev.add_filings(store, [item("alpha", "2026-12-10 09:00")], self.names, self.symbols, "2026-12-10 11:17")
        got = ev.add_filings(store, [item("beta", "2026-12-10 15:00")], self.names, self.symbols, "2026-12-10 18:17")
        self.assertTrue(got["gap"])
        self.assertEqual(store["spans"], [["2026-12-10 09:00", "2026-12-10 11:17"],
                                          ["2026-12-10 15:00", "2026-12-10 18:17"]])

    def test_an_empty_feed_changes_nothing(self):
        store = ev.empty_filings()
        self.assertEqual(ev.add_filings(store, [], self.names, self.symbols, "2026-12-10 11:17")["added"], 0)
        self.assertEqual(store["spans"], [])


DATES = ["2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-07", "2026-12-08", "2026-12-09",
         "2026-12-10"]


def filings(entries, spans=(("2026-11-30 00:00", "2026-12-10 18:40"),)):
    store = ev.empty_filings()
    store["spans"] = [list(s) for s in spans]
    for sym, t, kind in entries:
        store["filings"].setdefault(sym, []).append([t, kind, f"{t}{kind}"])
    return store


class FilingColumns(unittest.TestCase):
    def at(self, cols, d, iso, code):
        return cols.loc[(d.day == day(iso)) & (d.symbol == "AAA"), code].iloc[0]

    def test_a_filing_counts_for_the_evening_it_came_before(self):
        d = rows(DATES)
        cols = ev.columns(d, filings([("AAA", "2026-12-08 18:29", "results"), ("AAA", "2026-12-08 18:31", "order")]),
                          None)
        self.assertEqual(self.at(cols, d, "2026-12-08", "fil_results1"), 1)
        self.assertEqual(self.at(cols, d, "2026-12-08", "fil_any1"), 1)
        self.assertEqual(self.at(cols, d, "2026-12-09", "fil_any1"), 1)
        self.assertEqual(self.at(cols, d, "2026-12-09", "fil_results1"), 0)
        self.assertEqual(self.at(cols, d, "2026-12-09", "fil_order5"), 1)
        self.assertEqual(self.at(cols, d, "2026-12-09", "fil_any5"), 2)

    def test_a_weekend_filing_counts_on_monday(self):
        d = rows(DATES)
        cols = ev.columns(d, filings([("AAA", "2026-12-05 10:00", "order")]), None)
        self.assertEqual(self.at(cols, d, "2026-12-04", "fil_any1"), 0)
        self.assertEqual(self.at(cols, d, "2026-12-07", "fil_any1"), 1)

    def test_an_evening_the_store_does_not_cover_is_blank(self):
        d = rows(DATES)
        store = filings([("AAA", "2026-12-08 10:00", "order")],
                        spans=(("2026-12-01 00:00", "2026-12-04 12:00"), ("2026-12-08 09:00", "2026-12-10 18:40")))
        cols = ev.columns(d, store, None)
        self.assertEqual(self.at(cols, d, "2026-12-03", "fil_any1"), 0)
        self.assertTrue(np.isnan(self.at(cols, d, "2026-12-04", "fil_any1")))  # the span ended at noon
        self.assertTrue(np.isnan(self.at(cols, d, "2026-12-08", "fil_any1")))  # began after the last evening
        self.assertEqual(self.at(cols, d, "2026-12-09", "fil_any1"), 0)
        self.assertTrue(np.isnan(self.at(cols, d, "2026-12-09", "fil_any5")))
        self.assertTrue(np.isnan(self.at(cols, d, "2026-12-01", "fil_any1")))  # the first session has no evening before

    def test_bse_shares_have_no_nse_filings(self):
        d = rows(DATES, market="BSE")
        cols = ev.columns(d, filings([]), None)
        self.assertTrue(cols.fil_any1.isna().all())

    def test_no_stores_no_columns(self):
        d = rows(DATES)
        self.assertEqual(list(ev.columns(d, None, None).columns), [])


def market(deliv, deals=None, deals_from=None, deals_to=None):
    store = ev.empty_market()
    for iso, by_symbol in deliv.items():
        ev.add_delivery(store, iso, by_symbol)
    store["deals"] = deals or {}
    store["deals_from"], store["deals_to"] = deals_from, deals_to
    return store


class MarketColumns(unittest.TestCase):
    def at(self, cols, d, iso, code, symbol="AAA"):
        return cols.loc[(d.day == day(iso)) & (d.symbol == symbol), code].iloc[0]

    def test_delivery_is_the_previous_session_s_against_its_20_session_mean(self):
        dates = pd.bdate_range("2026-10-01", periods=30).strftime("%Y-%m-%d").tolist()
        deliv = {x: {"AAA": 40.0} for x in dates}
        deliv[dates[-2]] = {"AAA": 80.0}
        d = rows(dates)
        cols = ev.columns(d, None, market(deliv))
        self.assertAlmostEqual(self.at(cols, d, dates[-1], "deliv"), 0.80, places=5)
        self.assertAlmostEqual(self.at(cols, d, dates[-1], "deliv_20"), 80 / (40 * 19 / 20 + 80 / 20), places=4)
        self.assertAlmostEqual(self.at(cols, d, dates[-2], "deliv"), 0.40, places=5)
        self.assertTrue(np.isnan(self.at(cols, d, dates[10], "deliv_20")))  # fewer than 15 sessions before

    def test_a_session_missing_from_the_store_is_blank(self):
        d = rows(DATES)
        cols = ev.columns(d, None, market({x: {"AAA": 50.0} for x in DATES if x != "2026-12-08"}))
        self.assertTrue(np.isnan(self.at(cols, d, "2026-12-09", "deliv")))
        self.assertAlmostEqual(self.at(cols, d, "2026-12-10", "deliv"), 0.5, places=5)

    def test_net_deals_in_the_five_sessions_before(self):
        d = rows(DATES, symbols=("AAA", "BBB"))
        store = market({}, deals={"AAA": [["2026-12-03", "buy", 3e7, "X"], ["2026-12-04", "sell", 1e7, "Y"],
                                          ["2026-12-10", "buy", 9e7, "Z"]]},
                       deals_from="2026-12-01", deals_to="2026-12-10")
        cols = ev.columns(d, None, store)
        self.assertAlmostEqual(self.at(cols, d, "2026-12-08", "deal_net5"), 2.0)  # 1..7 Dec, the 10th not yet
        self.assertAlmostEqual(self.at(cols, d, "2026-12-10", "deal_net5"), 2.0)  # 3..9 Dec
        self.assertEqual(self.at(cols, d, "2026-12-10", "deal_net5", "BBB"), 0)
        self.assertTrue(np.isnan(self.at(cols, d, "2026-12-07", "deal_net5")))  # needs 5 sessions from the 1st

    def test_pack_and_unpack_keep_the_store(self):
        store = market({"2026-12-01": {"AAA": 41.26}, "2026-12-02": {"BBB": 12.0}},
                       deals={"AAA": [["2026-12-01", "buy", 5.0, "X"]]}, deals_from="2026-12-01", deals_to="2026-12-02")
        store["none"] = ["2026-11-30"]
        back = ev.unpack_market(ev.pack_market(store))
        self.assertEqual(back["days"], {"2026-12-01": {"AAA": 41.3}, "2026-12-02": {"BBB": 12.0}})
        self.assertEqual(back["deals"], store["deals"])
        self.assertEqual(back["none"], ["2026-11-30"])
        self.assertEqual((back["deals_from"], back["deals_to"]), ("2026-12-01", "2026-12-02"))


class Deals(unittest.TestCase):
    def test_the_big_money_store_s_deals_are_kept_once(self):
        store = ev.empty_market()
        big = {"dates": ["2026-10-19", "2026-10-20"],
               "deals": {"AAA": [["2026-10-19", "buy", 1e7, 100, "X", "bulk"], ["2026-10-20", "sell", 2e7, 50, "Y", "block"]]}}
        self.assertEqual(ev.add_deals(store, big), 2)
        self.assertEqual(ev.add_deals(store, big), 0)
        self.assertEqual(store["deals"]["AAA"], [["2026-10-19", "buy", 1e7, "X"], ["2026-10-20", "sell", 2e7, "Y"]])
        self.assertEqual((store["deals_from"], store["deals_to"]), ("2026-10-19", "2026-10-20"))


class DeliveryTopUp(unittest.TestCase):
    def test_newest_first_holidays_marked_and_the_budget_kept(self):
        import events_fetch as ef
        asked = []
        text = "SYMBOL, SERIES, DATE1, CLOSE_PRICE, PREV_CLOSE, TTL_TRD_QNTY, DELIV_PER\nAAA, EQ, {d}, 10, 9, 100, 55.5\n"

        def get(url, *a, **k):
            stamp = url.rsplit("_", 1)[1][:8]
            asked.append(stamp)
            if stamp == "07122026":  # a holiday: no file
                return 404, "", {}
            iso = datetime.datetime.strptime(stamp, "%d%m%Y").strftime("%d-%b-%Y")
            return 200, text.format(d=iso), {}

        store = ev.empty_market()
        got = ef.top_up_delivery(store, datetime.date(2026, 12, 10), time.time() + 60, get=get, pause=0, years=0.02)
        self.assertEqual(asked[:3], ["10122026", "09122026", "08122026"])
        self.assertEqual(store["days"]["2026-12-10"], {"AAA": 55.5})
        self.assertIn("2026-12-07", store["none"])
        self.assertNotIn("2026-12-07", store["days"])
        self.assertEqual(got, len(store["days"]))
        asked.clear()
        ef.top_up_delivery(store, datetime.date(2026, 12, 10), time.time() + 60, get=get, pause=0, years=0.02)
        self.assertEqual(asked, [])  # all read or known holidays
        store2 = ev.empty_market()
        self.assertEqual(ef.top_up_delivery(store2, datetime.date(2026, 12, 10), time.time() - 1, get=get, pause=0), 0)

    def test_a_recent_missing_file_is_asked_again(self):
        import events_fetch as ef
        store = ev.empty_market()
        ef.top_up_delivery(store, datetime.date(2026, 12, 10), time.time() + 60, get=lambda *a, **k: (404, "", {}),
                           pause=0, years=0.02)
        self.assertNotIn("2026-12-10", store["none"])
        self.assertNotIn("2026-12-08", store["none"])
        self.assertIn("2026-12-03", store["none"])

    def test_a_failed_request_marks_no_day_and_a_silent_host_ends_the_run(self):
        import events_fetch as ef
        for status in (-1, 403, 429, 500):
            asked = []

            def get(url, *a, **k):
                asked.append(url)
                return status, "", {}

            store = ev.empty_market()
            self.assertEqual(ef.top_up_delivery(store, datetime.date(2026, 12, 10), time.time() + 60, get=get,
                                                pause=0, years=1), 0)
            self.assertEqual(store["none"], [], status)  # asked again on the next run
            self.assertEqual(len(asked), ef.SILENT, status)  # not a year of failed requests


if __name__ == "__main__":
    unittest.main()
