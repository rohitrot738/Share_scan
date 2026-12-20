"""The 🚀 tab's list as the phone would have made it at a checkpoint of one session, from the evening run's store
and table (learner/early.py's own candidates and lookup). Usage: prep_early.py STORE EARLY_JSON YYYY-MM-DD K HH:MM OUT"""
import datetime, json, sys
sys.path.insert(0, "learner")
import early as e

store_path, table_path, day, k, time, out = sys.argv[1:7]
k = int(k)
store = e.read(store_path)
table = json.load(open(table_path, encoding="utf-8"))
cells = {(c["level"], (c["k"], *c["key"])): c for c in table["cells"]}
d = (datetime.date.fromisoformat(day) - datetime.date(1970, 1, 1)).days
c = e.candidates(store)
c = c[(c.day == d) & (c.k == k)]
items = []
for _, row in c.iterrows():
    hit = e.lookup(cells, row)
    f = cells[hit] if hit else None
    items.append({"s": row.symbol, "k": k, "r": round(float(row.rise), 5), "p": round(float(row.pace), 4),
                  "o": round(float(row.off), 5), "j": bool(row.jumper), "a": bool(f and f["alert"]),
                  "n": int(f["n"]) if f else 0, "h": float(f["hit"]) if f else 0.0, "m": float(f["mean"]) if f else 0.0,
                  "reached": bool(row.reached), "result": round(float(row.result), 4)})
items.sort(key=lambda i: (not i["a"], -i["h"], -i["r"]))
json.dump({"date": day, "time": time, "told": [i["s"] for i in items if i["a"]],
           "items": [{x: i[x] for x in "skrpojanhm"} for i in items]}, open(out, "w"), ensure_ascii=False)
for i in items[:40]:
    print(i["s"], f'{i["r"]:+.3f}', f'pace {i["p"]:.2f}', f'off {i["o"]:+.3f}', "J" if i["j"] else "-", "ALERT" if i["a"] else "", i["n"], i["h"], i["m"], "->", "8%" if i["reached"] else "no", i["result"])
print(len(items), "items,", sum(i["a"] for i in items), "alerting")
