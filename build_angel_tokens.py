"""Builds app/src/main/assets/angel-tokens.json: Angel One's token for each NSE cash share.

Angel One's live feed (SmartAPI WebSocket 2.0) subscribes a share by its token, not its symbol. Angel One publishes
every instrument's token in one large public file, the scrip master. This keeps only NSE cash shares (symbols ending
-EQ, -BE, -BZ, -SM or -ST, -EQ preferred when a share has more than one) as {"SBIN": "3045", ...}, so the app ships
a small list. When the scrip master does not come, or holds fewer than 1,000 shares, the previous file is kept.

Usage: python build_angel_tokens.py [out.json]
"""
import datetime
import json
import sys
import urllib.request

OUT = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/angel-tokens.json"
SOURCE = "https://margincalculator.angelbroking.com/OpenAPI_File/files/OpenAPIScripMaster.json"
SERIES = ["EQ", "BE", "BZ", "SM", "ST"]
MIN_SYMBOLS = 1000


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


def main():
    request = urllib.request.Request(SOURCE, headers={"User-Agent": "ShareScan-build/1.0"})
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            rows = json.load(response)
    except Exception as error:  # noqa: BLE001 - any failure keeps the previous file
        print(f"scrip master did not come: {error}; keeping {OUT}")
        return 1
    found = tokens(rows)
    if len(found) < MIN_SYMBOLS:
        print(f"only {len(found)} NSE shares; keeping {OUT}")
        return 1
    today = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=5, minutes=30))).date().isoformat()
    with open(OUT, "w", encoding="utf-8") as out:
        json.dump({"updated": today, "tokens": found}, out, ensure_ascii=False, separators=(",", ":"))
        out.write("\n")
    print(f"{len(found)} NSE shares written to {OUT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
