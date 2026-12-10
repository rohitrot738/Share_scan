# Temporary: which of NSE's RSS feeds of filings its archive host serves to GitHub Actions, and what they hold.
import re
import time
import urllib.error
import urllib.request

ARCH = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124 Safari/537.36"}
FEEDS = ["Online_announcements", "Board_Meetings", "Financial_Results", "Corporate_action", "Insider_Trading",
         "Corporate_Ann_SME", "Sast"]


def get(url):
    t = time.time()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=ARCH), timeout=40) as r:
            return r.status, r.read().decode("utf-8", "replace"), time.time() - t
    except urllib.error.HTTPError as e:
        return e.code, "", time.time() - t
    except Exception as e:
        return repr(e), "", time.time() - t


for feed in FEEDS:
    st, body, dt = get(f"https://nsearchives.nseindia.com/content/RSS/{feed}.xml")
    items = re.findall(r"<item>(.*?)</item>", body, re.S)
    dates = re.findall(r"<pubDate>(.*?)</pubDate>", body)
    print(f"{feed}: {st}, {len(body)} bytes, {len(items)} items, {dt:.1f}s", flush=True)
    if dates:
        print(f"  first {dates[0]!r}, last {dates[-1]!r}")
    for it in items[:3]:
        print("  item:", re.sub(r"\s+", " ", it)[:600])
    time.sleep(1)
