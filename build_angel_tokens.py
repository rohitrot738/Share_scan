"""Builds app/src/main/assets/angel-tokens.json: Angel One's token for each NSE and BSE cash share.

Angel One's live feed (SmartAPI WebSocket 2.0) subscribes a share by its token, not its symbol. Angel One publishes
every instrument's token in one large public file, the scrip master. This keeps:

- NSE cash shares (symbols ending -EQ, -BE, -BZ, -SM or -ST, -EQ preferred when a share has more than one) as
  "tokens": {"SBIN": "3045", ...};
- BSE cash shares (segment BSE, a six-digit token starting with 5, which is the share's BSE scrip code; debt and
  other instruments have other tokens) as "bse": {"RELIANCE": "500325", ...},

so the app ships a small list. When the scrip master does not come, or holds fewer than 1,000 NSE shares, the previous
file is kept; when it holds fewer than 1,000 BSE shares, the previous file's BSE list is kept.

Usage: python build_angel_tokens.py [out.json]
"""
import datetime
import json
import re
import sys
import urllib.request

OUT = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/angel-tokens.json"
SOURCE = "https://margincalculator.angelbroking.com/OpenAPI_File/files/OpenAPIScripMaster.json"
SERIES = ["EQ", "BE", "BZ", "SM", "ST"]
MIN_SYMBOLS = 1000
BSE_EQUITY = re.compile(r"5\d{5}")


def tokens(rows):
    """{symbol: token} for NSE cash shares in the scrip master's rows, the best series of each symbol."""
    best = {}
    for row in rows:
        if row.get("exch_seg") != "NSE":
            continue
        symbol, _, series = str(row.get("symbol", "")).rpartition("-")
        token = str(row.get("token", "")).strip()
        if not symbol or series not in SERIES or not token:
            continue
        rank = SERIES.index(series)
        if symbol not in best or rank < best[symbol][0]:
            best[symbol] = (rank, token)
    return {symbol: token for symbol, (_, token) in sorted(best.items())}


def bse_tokens(rows):
    """{symbol: token} for BSE cash shares in the scrip master's rows; a symbol listed twice keeps its lowest token."""
    best = {}
    for row in rows:
        if row.get("exch_seg") != "BSE":
            continue
        symbol = str(row.get("symbol", "")).strip().upper()
        token = str(row.get("token", "")).strip()
        if not symbol or not BSE_EQUITY.fullmatch(token):
            continue
        if symbol not in best or int(token) < int(best[symbol]):
            best[symbol] = token
    return dict(sorted(best.items()))


def build(rows, previous_text, today):
    """The file's content from [rows], or None when they hold too few NSE shares; [previous_text] is the old file."""
    found = tokens(rows)
    if len(found) < MIN_SYMBOLS:
        print(f"only {len(found)} NSE shares")
        return None
    bse = bse_tokens(rows)
    if len(bse) < MIN_SYMBOLS:
        sample = [(r.get("symbol"), r.get("token"), r.get("instrumenttype")) for r in rows if r.get("exch_seg") == "BSE"][:5]
        print(f"only {len(bse)} BSE shares (BSE rows look like {sample}); keeping the previous BSE list")
        try:
            bse = json.loads(previous_text or "").get("bse") or {}
        except (ValueError, AttributeError):
            bse = {}
    return {"updated": today, "tokens": found, "bse": bse}


def main():
    request = urllib.request.Request(SOURCE, headers={"User-Agent": "ShareScan-build/1.0"})
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            rows = json.load(response)
    except Exception as error:  # noqa: BLE001 - any failure keeps the previous file
        print(f"scrip master did not come: {error}; keeping {OUT}")
        return 1
    try:
        with open(OUT, encoding="utf-8") as old:
            previous = old.read()
    except OSError:
        previous = None
    today = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=5, minutes=30))).date().isoformat()
    doc = build(rows, previous, today)
    if doc is None:
        print(f"keeping {OUT}")
        return 1
    with open(OUT, "w", encoding="utf-8") as out:
        json.dump(doc, out, ensure_ascii=False, separators=(",", ":"))
        out.write("\n")
    print(f"{len(doc['tokens'])} NSE and {len(doc['bse'])} BSE shares written to {OUT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
