"""Builds app/src/main/assets/fno-sectors.json: the बाज़ार screen's sector names for the F&O shares.

A trader names a share's sector as NSE's sectoral indices do: BANK, PSU BANK, PHARMA, IT, AUTO... For every share in
the app's F&O list (app/src/main/assets/fno.json) this takes the first of NSE's sectoral index lists that holds it, in
the order of LISTS (PSU BANK before BANK, NBFC after BANK and CAP MARKETS). A share in none of them is left out: the
app names it from its NSE industry instead (FnoSectors.SHORT). The lists are NSE's public index files, asked for
plainly as build_sectors.py does; a list that does not come is skipped and named in the log, and when most of them do
not come the previous file is kept.

Usage: python build_fno_sectors.py [out.json]
"""
import csv
import datetime
import io
import json
import os
import sys
import time
import urllib.error
import urllib.request

OUT = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/fno-sectors.json"
FNO = "app/src/main/assets/fno.json"
UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Mobile Safari/537.36"
# (sector name, index list files to try): the first list holding a share names its sector.
LISTS = [
    ("PSU BANK", ["ind_niftypsubanklist.csv"]),
    ("BANK", ["ind_niftybanklist.csv", "ind_nifty_privatebanklist.csv", "ind_niftyprivatebanklist.csv"]),
    ("CAP MARKETS", ["ind_niftycapitalmarkets_list.csv"]),
    ("NBFC", ["ind_niftyfinancialservicesexbank_list.csv"]),
    ("PHARMA", ["ind_niftypharmalist.csv"]),
    ("DEFENCE", ["ind_niftyindiadefence_list.csv"]),
    ("IT", ["ind_niftyitlist.csv"]),
    ("AUTO", ["ind_niftyautolist.csv"]),
    ("METAL", ["ind_niftymetallist.csv"]),
    ("REALTY", ["ind_niftyrealtylist.csv"]),
    ("FMCG", ["ind_niftyfmcglist.csv"]),
    ("MEDIA", ["ind_niftymedialist.csv"]),
    ("OIL & GAS", ["ind_niftyoilgaslist.csv"]),
    ("CONSUMER", ["ind_niftyconsumerdurableslist.csv"]),
]


def get(url, tries=3):
    for attempt in range(tries):
        req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "text/csv, text/plain, */*"})
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                return r.read().decode("utf-8-sig", "replace")
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            time.sleep(2 * (attempt + 1) ** 2)
        except Exception:
            time.sleep(2 * (attempt + 1) ** 2)
    return None


def symbols_of(text):
    """The symbols of an NSE index list file (its "Symbol" column); empty when it is not one."""
    out = set()
    for r in csv.DictReader(io.StringIO(text or "")):
        # A row longer than the header (or an error page read as CSV) puts a list under the key None: skip it.
        row = {k.strip().upper(): v.strip() for k, v in r.items() if isinstance(k, str) and isinstance(v, str)}
        if row.get("SYMBOL"):
            out.add(row["SYMBOL"])
    return out


def main():
    with open(FNO, encoding="utf-8") as f:
        fno = set(json.load(f))
    found = []
    missing = []
    sectors = {}
    for name, files in LISTS:
        members = set()
        for file in files:
            text = get("https://archives.nseindia.com/content/indices/" + file) or \
                get("https://www.niftyindices.com/IndexConstituent/" + file)
            members |= symbols_of(text)
        if not members:
            missing.append(name)
            print(name, "not found:", ", ".join(files))
            continue
        found.append(name)
        added = 0
        for symbol in sorted(members & fno):
            if symbol not in sectors:
                sectors[symbol] = name
                added += 1
        print(name, "members", len(members), "F&O", len(members & fno), "named", added)
    print("F&O shares", len(fno), "named", len(sectors), "lists found", len(found), "missing", missing)
    if len(found) < len(LISTS) // 2:
        print("Too few lists came; keeping", OUT)
        return
    out = {"v": 1, "updated": datetime.date.today().isoformat(), "lists": found, "sectors": dict(sorted(sectors.items()))}
    os.makedirs(os.path.dirname(OUT) or ".", exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
        f.write("\n")


if __name__ == "__main__":
    main()
