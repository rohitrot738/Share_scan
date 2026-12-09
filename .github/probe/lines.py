# Temporary probe: does Yahoo's 5-minute spark give every F&O share a line, as the बाज़ार screen asks for it?
import json, time, urllib.parse, urllib.request
fno = json.load(open("app/src/main/assets/fno.json"))
sectors = json.load(open("app/src/main/assets/fno-sectors.json"))["sectors"]
got, failed_chunks = {}, []
for i in range(0, len(fno), 10):
    chunk = fno[i:i + 10]
    url = ("https://query1.finance.yahoo.com/v7/finance/spark?symbols="
           + ",".join(urllib.parse.quote(s + ".NS", safe="") for s in chunk) + "&range=1d&interval=5m")
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        body = json.load(urllib.request.urlopen(req, timeout=20))
    except Exception as e:
        failed_chunks.append((chunk, str(e)))
        continue
    for item in (body.get("spark") or {}).get("result") or []:
        resp = (item.get("response") or [{}])[0]
        meta = resp.get("meta") or {}
        prev = meta.get("chartPreviousClose") or meta.get("previousClose")
        ts = resp.get("timestamp") or []
        closes = ((resp.get("indicators") or {}).get("quote") or [{}])[0].get("close") or []
        pts = [(t, c) for t, c in zip(ts, closes) if t and c]
        if prev and pts:
            got[item["symbol"][:-3]] = (len(pts), (pts[-1][1] / prev - 1) * 100)
    time.sleep(0.3)
missing = [s for s in fno if s not in got]
print("shares", len(fno), "with line", len(got), "missing", len(missing))
print("missing:", missing)
print("failed chunks:", failed_chunks)
for name in ("BANK", "PSU BANK"):
    print("==", name)
    for s in sorted(k for k, v in sectors.items() if v == name):
        print(" ", s, "in fno" if s in fno else "NOT IN FNO", got.get(s, "NO LINE"))
