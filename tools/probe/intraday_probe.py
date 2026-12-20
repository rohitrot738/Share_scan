# Temporary probe (removed before merge): do Yahoo's intraday charts reach back far enough to learn from?
import datetime, json, sys, time, urllib.request
IST = datetime.timezone(datetime.timedelta(hours=5, minutes=30))
def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "ShareScan/1.0 (Android)", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)
for ticker in ["BSE.NS", "RELIANCE.NS", "KRSNAA.NS", "JARO.NS", "SPMLINFRA.NS", "543217.BO"]:
    for interval, rng in [("60m", "730d"), ("30m", "60d"), ("15m", "60d"), ("5m", "60d"), ("1m", "8d")]:
        url = f"https://query1.finance.yahoo.com/v8/finance/chart/{ticker}?range={rng}&interval={interval}"
        try:
            res = get(url)["chart"]["result"][0]
        except Exception as e:
            print(ticker, interval, rng, "ERROR", repr(e)[:120]); continue
        ts = res.get("timestamp") or []
        q = res["indicators"]["quote"][0]
        if not ts:
            print(ticker, interval, rng, "no bars"); continue
        days = {}
        for t in ts:
            d = datetime.datetime.fromtimestamp(t, IST)
            days.setdefault(d.date(), []).append(d.strftime("%H:%M"))
        vol_ok = sum(1 for v in q["volume"] if v) / len(ts)
        first = datetime.datetime.fromtimestamp(ts[0], IST); last = datetime.datetime.fromtimestamp(ts[-1], IST)
        some = sorted(days)[-2]
        print(ticker, interval, rng, "bars", len(ts), "days", len(days), "from", first.strftime("%Y-%m-%d"), "to", last.strftime("%Y-%m-%d %H:%M"),
              "vol>0", round(vol_ok, 3), "a day's stamps", some, days[some][:8], "...", len(days[some]))
        if ticker == "BSE.NS" and interval in ("60m", "15m"):
            for d in sorted(days)[-3:]:
                idx = [i for i, t in enumerate(ts) if datetime.datetime.fromtimestamp(t, IST).date() == d]
                print("   ", d, [(datetime.datetime.fromtimestamp(ts[i], IST).strftime("%H:%M"), q["open"][i], q["high"][i], q["close"][i], q["volume"][i]) for i in idx][:8])
        time.sleep(0.5)
