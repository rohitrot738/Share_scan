#!/usr/bin/env bash
# Temporary: what Yahoo's spark and daily chart carry, and whether NSE's F&O list answers a plain request. Removed
# before merging.
set -uo pipefail
OUT=ob-probe
rm -rf "$OUT"; mkdir -p "$OUT"
UA="ShareScan/1.0 (Android)"
curl -sS -A "$UA" "https://query1.finance.yahoo.com/v7/finance/spark?symbols=SBIN.NS,M%26M.NS,BAJAJ-AUTO.NS&range=1d&interval=1d" \
  | python3 -m json.tool > "$OUT/spark.json" 2>&1
curl -sS -A "$UA" "https://query1.finance.yahoo.com/v8/finance/chart/SBIN.NS?range=1d&interval=1d" \
  | python3 -m json.tool > "$OUT/chart-1d.json" 2>&1
for u in https://archives.nseindia.com/content/fo/fo_mktlots.csv https://nsearchives.nseindia.com/content/fo/fo_mktlots.csv; do
  n=$(echo "$u" | cut -d/ -f3 | cut -d. -f1)
  code=$(curl -sS -A "$UA" -o "$OUT/fo-$n.csv" -w '%{http_code} %{size_download}' "$u")
  { echo "$u -> $code"; head -15 "$OUT/fo-$n.csv"; echo "rows: $(wc -l < "$OUT/fo-$n.csv")"; } > "$OUT/fo-$n.txt"
done
ls -la "$OUT"
