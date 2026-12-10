# Temporary: what BSE's announcements and NSE's archive files give from GitHub Actions (part 2 of the jump signs).
import collections
import json
import time
import urllib.error
import urllib.parse
import urllib.request

UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0 Mobile Safari/537.36"
BSE = "https://api.bseindia.com/BseIndiaAPI/api/AnnSubCategoryGetData/w"
HDR = {"User-Agent": UA, "Referer": "https://www.bseindia.com/", "Origin": "https://www.bseindia.com",
       "Accept": "application/json"}
ARCH = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124 Safari/537.36"}


def get(url, headers=HDR, raw=False):
    t = time.time()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=40) as r:
            body = r.read()
            return r.status, (body if raw else body.decode("utf-8", "replace")), time.time() - t
    except urllib.error.HTTPError as e:
        return e.code, b"" if raw else "", time.time() - t
    except Exception as e:
        return repr(e), b"" if raw else "", time.time() - t


def ann(cat, frm, to, page=1, sub="-1", scrip=""):
    q = urllib.parse.urlencode({"pageno": page, "strCat": cat, "strPrevDate": frm, "strScrip": scrip, "strSearch": "P",
                                "strToDate": to, "strType": "C", "subcategory": sub})
    st, body, dt = get(f"{BSE}?{q}")
    try:
        j = json.loads(body)
    except ValueError:
        j = {}
    rows = j.get("Table") or [] if isinstance(j, dict) else []
    count = ((j.get("Table1") or [{}])[0].get("ROWCNT")) if isinstance(j, dict) else None
    return st, rows, count, dt


for label, cat, frm, to in [("one day all", "-1", "20261208", "20261208"),
                            ("2022 day all", "-1", "20220615", "20220615"),
                            ("2021 day all", "-1", "20210615", "20210615"),
                            ("Result Nov 2026", "Result", "20261101", "20261130"),
                            ("Result 2025", "Result", "20250101", "20251231"),
                            ("Board Meeting 2025", "Board Meeting", "20250101", "20251231"),
                            ("Company Update 2025", "Company Update", "20250101", "20251231"),
                            ("Corp. Action 2025", "Corp. Action", "20250101", "20251231"),
                            ("all 2025", "-1", "20250101", "20251231")]:
    st, rows, count, dt = ann(cat, frm, to)
    print(f"{label}: status {st}, ROWCNT {count}, rows {len(rows)}, {dt:.1f}s", flush=True)
    if rows and label == "one day all":
        print("  keys:", sorted(rows[0].keys()))
        print("  sample:", json.dumps(rows[0], ensure_ascii=False)[:1500])
    time.sleep(1)

# The categories and subcategories of a day, from its first 8 pages
cats = collections.Counter()
for p in range(1, 9):
    st, rows, count, dt = ann("-1", "20261208", "20261208", page=p)
    for r in rows:
        cats[(r.get("CATEGORYNAME"), r.get("SUBCATNAME"))] += 1
    print(f"  page {p}: status {st}, rows {len(rows)}, {dt:.1f}s", flush=True)
    time.sleep(1)
for k, v in cats.most_common(80):
    print("  cat", v, k)
for cat, sub in [("Company Update", "Award of Order / Receipt of Order"), ("Company Update", "Acquisition"),
                 ("Company Update", "Credit Rating")]:
    st, rows, count, dt = ann(cat, "20250101", "20251231", sub=sub)
    print(f"{cat} / {sub} 2025: status {st}, ROWCNT {count}, rows {len(rows)}, {dt:.1f}s", flush=True)
    time.sleep(1)
st, rows, count, dt = ann("Result", "20250101", "20251231", page=300)
print(f"Result 2025 page 300: status {st}, rows {len(rows)}, {dt:.1f}s")
time.sleep(1)
st, rows, count, dt = ann("-1", "20210101", "20261209", scrip="500325")
print(f"one company (500325) since 2021: status {st}, ROWCNT {count}, rows {len(rows)}, {dt:.1f}s")
time.sleep(1)

st, body, dt = get("https://api.bseindia.com/BseIndiaAPI/api/ListofScripData/w?Group=&Scripcode=&industry=&segment=Equity&status=Active")
try:
    j = json.loads(body)
    print("scrips:", st, len(j), sorted(j[0].keys()), json.dumps(j[0], ensure_ascii=False)[:400])
except Exception as e:
    print("scrips:", st, repr(e), body[:200])

for d in ("15062021", "03012022", "08122026"):
    st, body, dt = get(f"https://nsearchives.nseindia.com/products/content/sec_bhavdata_full_{d}.csv", ARCH, raw=True)
    print(f"sec_bhavdata_full {d}: {st}, {len(body)} bytes, {dt:.1f}s; {body[:160]!r}", flush=True)
    time.sleep(0.5)
