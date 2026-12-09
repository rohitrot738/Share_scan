"""build_angel_tokens.py: which scrip master rows become the app's NSE and BSE token lists."""
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import build_angel_tokens as build  # noqa: E402


def row(symbol, token, segment):
    return {"symbol": symbol, "token": token, "exch_seg": segment, "instrumenttype": ""}


class BseTokens(unittest.TestCase):
    def test_keeps_bse_equity_rows(self):
        rows = [row("RELIANCE", "500325", "BSE"), row("SHREEJI", "543210", "BSE")]
        self.assertEqual({"RELIANCE": "500325", "SHREEJI": "543210"}, build.bse_tokens(rows))

    def test_ignores_debt_other_segments_and_odd_tokens(self):
        rows = [
            row("GSEC2030", "959123", "BSE"),
            row("SBIN-EQ", "3045", "NSE"),
            row("NIFTY", "500001", "BFO"),
            row("ODD", "5001", "BSE"),
            row("", "500100", "BSE"),
        ]
        self.assertEqual({}, build.bse_tokens(rows))

    def test_one_token_per_symbol_the_lowest(self):
        rows = [row("ABC", "543999", "BSE"), row("abc", "512345", "BSE")]
        self.assertEqual({"ABC": "512345"}, build.bse_tokens(rows))


class Build(unittest.TestCase):
    def nse_rows(self, count):
        return [row(f"S{i}-EQ", str(i + 1), "NSE") for i in range(count)]

    def bse_rows(self, count):
        return [row(f"B{i}", str(500000 + i), "BSE") for i in range(count)]

    def test_writes_both_lists(self):
        doc = build.build(self.nse_rows(1000) + self.bse_rows(1000), None, "2026-12-13")
        self.assertEqual(1000, len(doc["tokens"]))
        self.assertEqual(1000, len(doc["bse"]))
        self.assertEqual("2026-12-13", doc["updated"])

    def test_too_few_nse_shares_keeps_the_old_file(self):
        self.assertIsNone(build.build(self.nse_rows(10) + self.bse_rows(1000), None, "2026-12-13"))

    def test_too_few_bse_shares_keeps_the_old_bse_list(self):
        previous = json.dumps({"updated": "2026-12-06", "tokens": {"A": "1"}, "bse": {"OLD": "500001"}})
        doc = build.build(self.nse_rows(1000) + self.bse_rows(5), previous, "2026-12-13")
        self.assertEqual({"OLD": "500001"}, doc["bse"])

    def test_too_few_bse_shares_and_no_old_list_leaves_bse_empty(self):
        doc = build.build(self.nse_rows(1000), "not json", "2026-12-13")
        self.assertEqual({}, doc["bse"])


if __name__ == "__main__":
    unittest.main()
