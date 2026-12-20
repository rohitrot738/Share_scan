"""Temporary: what the branch's evening run learned, for the guide and to judge the morning check. Usage:
diag.py STORE EARLY_JSON SAMBHAVNA_JSON. Removed before merging."""
import datetime, json, sys
sys.path.insert(0, "learner")
import numpy as np
import early as e

store = e.read(sys.argv[1])
table = json.load(open(sys.argv[2], encoding="utf-8"))
book = json.load(open(sys.argv[3], encoding="utf-8"))
c = e.candidates(store)
day = lambda d: (datetime.date(1970, 1, 1) + datetime.timedelta(days=int(d))).isoformat()
print("sessions", store.day.nunique(), day(store.day.min()), "..", day(store.day.max()), "share-sessions", len(store))
print("candidates", len(c), "share-days", c[["symbol", "market", "day"]].drop_duplicates().shape[0])
print("base", e.figures(c))
for k, g in c.groupby("k"):
    print(" k", k, e.figures(g))
for col in ("r", "p", "o", "j"):
    for v, g in c.groupby(col):
        print(" ", col, v, e.figures(g))
days = np.sort(c.day.unique())
cut = days[int(len(days) * 2 / 3)]
learn, test = c[c.day < cut], c[c.day >= cut]
lc = e.cells(learn)
print("learn sessions", len(np.unique(learn.day)), "test sessions", len(np.unique(test.day)), "learn cells", len(lc),
      "alerting", sum(f["alert"] for f in lc.values()))
print("learn cells by hit (n>=40):")
for key, f in sorted(lc.items(), key=lambda x: -x[1]["hit"])[:20]:
    print("  ", key, f)
whole = {(x["level"], (x["k"], *x["key"])): x for x in table["cells"]}
print("published cells", len(whole), "alerting", sum(x["alert"] for x in whole.values()))
for key, f in sorted(whole.items(), key=lambda x: -x[1]["hit"])[:15]:
    print("  ", key, {k: f[k] for k in ("n", "hit", "mean", "lost", "alert")})
# What laxer cells would have given on the test sessions, a share once a session at its first alert.
for hit in (0.3, 0.35, 0.4, 0.45):
    cells = {k: dict(f, alert=f["hit"] >= hit and f["mean"] >= 0.0) for k, f in lc.items()}
    t = test.sort_values("k")
    got = t[e.alerting(cells, t)].drop_duplicates(e.KEY, keep="first")
    print(f"  test with cells hit>={hit}, mean>=0: ", e.figures(got))
print("early.check", table.get("check"), "base", table.get("base"))
d18 = (datetime.date(2026, 12, 18) - datetime.date(1970, 1, 1)).days
s18 = store[store.day == d18]
print("18 Dec share-sessions", len(s18))
cols = ["symbol", "market", "prev_close", "high", "close", "vol50", "jumper", "lh_chg", "lh_vol"]
for k in e.CHECKPOINTS:
    cols += [f"p{k}", f"rise{k}", f"pace{k}", f"off{k}", f"cand{k}"]
big = s18[s18.high >= s18.prev_close * 1.08]
print("18 Dec shares whose high reached 8%:", len(big))
for _, r in big.iterrows():
    print("  ", r.symbol, r.market, "close", round(r.close / r.prev_close - 1, 4), " ".join(
        f"{k}:{r.get(f'rise{k}'):.3f}/{r.get(f'pace{k}'):.2f}/{r.get(f'off{k}'):.3f}/{int(r.get(f'cand{k}') or 0)}"
        if r.get(f"rise{k}") == r.get(f"rise{k}") else f"{k}:-" for k in e.CHECKPOINTS))
bse = s18[s18.symbol == "BSE"]
print("BSE 18 Dec:", bse[cols].to_dict("records"))
j = book.get("jumps") or {}
print("jumps:", {k: j.get(k) for k in ("session", "count", "caught", "top50", "kept", "log30")})
for r in j.get("risers", []):
    print("  ", r)
print("common:", json.dumps(j.get("common"), ensure_ascii=False)[:3000])
for t in book.get("targets", []):
    print("target", t.get("id"), "hidden", t.get("hidden"), "check", t.get("check"), "picks", [p.get("symbol") for p in t.get("picks", [])])
