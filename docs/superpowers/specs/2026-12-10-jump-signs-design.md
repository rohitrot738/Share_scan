# 🎯 संभावना: "⚠ कल 5% उछाल", the signs the learning finds itself, and the news it reads — design

Approved in conversation on 10 Dec 2026: "Haan, merge karo aur bhaag 1 aur 2 dono shuru karo", after the user asked
for the shares carrying the jump signs to be suggested ("un 61 share ka sujhaw doge ki in sab sharo ke chance hai
upar jane ke"), for the learning to keep narrowing them ("learning pe lage rahoge ki uski sankhya kam kaise hogi"),
and for it to study every share that rises 2-3%+, in its data and its news, and to check itself whatever it finds in
common ("jo share 2 ya 3% se upar spike deta hai to unme logic data news sabhi chij dhyan dena hai aur jo common mile
to use aage se khud jachega v"). They were also assured that no share is ever dropped for good: every share is
judged afresh every evening.

## Why

The user wants the one or two shares that jump the next day. Measured on 10 Dec (1,168 sessions from June 2022, the
~1,500 shares a session that trade ₹0.5 crore+), a session has a median of 94 shares whose high is 5%+ above the open
(38 close there), not one or two. Four signs, the evening before, mark a pool of a median 61 shares a session where
the jump is 2.5 times as likely (19.9% against 7.8% for any share), but where as many end at or below the open
without touching 5% (58%), and which holds only 12% of the day's jumpers:

| The evening before | Shares a session | 5%+ above the open next session | 8%+ | Missed 5%, closed ≤ open |
|---|---|---|---|---|
| any share | 1,512 | 7.8% | 2.5% | 58.2% |
| 3+ jumps of 8% (high over the close) in 60 sessions | 416 | 12.3% | 4.4% | 59.3% |
| … and the last within 10 sessions | 212 | 14.7% | 5.5% | 59.2% |
| … and the day's volume above its 50-session average | 79 | 18.1% | 7.3% | 58.9% |
| … and the day's high-low range 5%+ | 61 | 19.9% | 8.1% | 58.1% |

The user wants all of that pool suggested, honestly labelled, and the learning set to narrow it: to find, every
week, what the risers have in common, to test each finding itself, and to use what holds.

## Goals

1. **Part 1.** A sixth 🎯 संभावना target, "कल 5% उछाल": bought at the next open, it reaches 5% above the open in
   that session, else is sold at the close. Its names each evening are **every share carrying the four signs**, and
   any signs the learning has added, ordered by the learning's chance, sure-est first.
2. **Part 1.** The learning studies, every week, every share that rose 2%+, 3%+ and 5%+ above the next open, against
   the rest, and lists what they had in common the evening before.
3. **Part 1.** It tests each candidate sign itself, on months it did not choose the sign from, and adds to the
   names' rule only what makes the names fewer, more likely to reach 5% and no more likely to lose; a sign that stops
   holding is dropped the next week. The app shows which signs are in, since when, and what each did.
4. **Part 2.** The learning reads news too: companies' official filings (results, board meetings, orders, …), bulk
   and block deals, delivery, and promoters' own buying and selling. These become numbers in every row, so the model
   learns from them and the weekly sign search tests them like any other sign.
5. Every share is judged afresh every evening. No share is remembered as dropped.

## Non-goals and anti-goals

- No promise of the one or two. The tab stays ⚠ (19.9% is far from the 60% bar); its names stay off the list's 🎯
  mark, the detail's line and the evening's notice, as every held target's do.
- No sign enters the rule because it looks good on the months it was found in. A sign is in only when it held on
  months the search did not see.
- Never fewer than 5 names a session from the added signs (median over the judged sessions); the learning narrows,
  it does not empty the tab.
- No headline scraping. Google News has no reliable dated history; only official filings, deals, delivery and
  insider filings, which carry dates.
- No NSE bot-check or headless-browser circumvention: filings are read through the R/S job's existing adapter, in the
  way that job already reads them every night; a refusal leaves those numbers blank, it is not worked around.
- No Angel One credential anywhere.

## Approaches

1. **One model only.** Train the existing kind of model for the new target and show its ranking. Cheapest; but what
   it learned stays invisible, and the user asked to see what is common and for the learning to check it itself.
2. **A fixed rule only.** Show the four-sign pool, nothing learned. Honest, but never narrows.
3. **Chosen: the pool, the model's order within it, and a weekly walk-forward sign search.** The pool is the user's
   four signs; the model (learned on pool rows only) orders it; a weekly search finds and tests extra signs, judged
   only on months it did not choose them from, and adds those that hold. The check of the target itself is
   walk-forward too, so the tab's numbers are honest. Costs more code, but every number shown is from unseen months.

## Part 1, as decided

### The target

`jump5`: best = the next session's high over its open (`n_o2h1`), end = its close over its open (`n_o2c1`), target
0.05, 1 session. Locked all the next session at the upper limit: not bought, counted apart (as the others).

### The names

- **Base signs** (fixed, the user's): `spikes60 ≥ 3`, `since_spike ≤ 10`, `vol1_50 ≥ 1`, `range ≥ 0.05`.
- **Added signs**: from the weekly search (below), at most 3.
- **Names** = every share passing the base and added signs that evening, in the order of the learning's chance p
  (chance of 5% × chance of not being locked, as the other targets), however many there are.
- **The model** for `jump5` learns only from rows passing the base signs ("which of these"), as `fit` does now.

### The weekly sign search (`learner/signs.py`)

- **Candidates** are a fixed list of explainable codes, each with a Hindi label in the app: `chg1 chg5 chg20 chg60
  gap body upper_wick day_pos range vol1_50 vol5_50 spikes60 since_spike max_up20 up_streak vs_low10 high_close_20
  vs_sma20 vs_sma50 rsi atr_pct turnover_cr score mkt_chg1 mkt_up`, and part 2's event codes. A sign is a code, a
  direction (`>=`/`<=`) and a value.
- **What is common** (shown, not used): over the learning span, for 2%+, 3%+ and 5%+ above the next open (not
  locked), each code's median among the risers against the rest, and the gap in units of the code's spread; the 5
  largest gaps a threshold.
- **The search** (`search(rows, before)`), on base-pool rows with a known outcome, not locked, before a cut:
  - the last 126 sessions before the cut are the **test**; the rest the **learn** span;
  - greedily, up to 3 steps: for each candidate code, its direction from the learn span (risers' median above the
    rest's → `>=`), values at the learn span's 30th, 50th and 70th percentiles of the current names; pick the one with
    the best learn-span hit rate whose names a session (median) stay ≥ 5;
  - **accept** it only if, on the test span, the hit rate rises by at least 2 points, the lost share rises by at most
    1 point and the names a session (median) stay ≥ 5; else stop.
- **Walk-forward**: for each of the check's four windows, the search runs on what came before the window and its
  signs name that window's shares; the live signs are the search over everything known. A sign kept from last week
  keeps its "since" date.

### The check of `jump5`

As the other targets (four three-month windows, each learned only from before it), with that window's own signs.
Also: the **pool** (base signs only) and the **top 10** (the learning's first 10 names each evening) on the same
windows. Saved in `sambhavna-check.json` with the signs, the common lists and the best rejected sign.

### The file

The `jump5` entry of `sambhavna.json` gains `"pool"`, `"top10"` (figures as `"check"`) and `"signs"`:
`{"base": [[code, op, value]…], "added": [[code, op, value, since]…], "tried": [code, op, value] | null,
"common": {"2": [[code, risers, rest]…], "3": […], "5": […]}}`. An app that does not know `jump5` skips it (it
already skips unknown ids); a code the app has no label for is left out.

### The app

- A tab **"⚠ कल 5% उछाल"** between "कल 8% उछाल" and "5 दिन में 8%"; ⚠, warning and record as every held tab.
- Under the warning: the base signs; the added signs with their date ("learning की जोड़ी बातें") or, when none, the
  best one tried and why it was not added; one line for the pool and one for the learning's top 10; the common lists
  for 2%, 3% and 5% (three each).
- Cards numbered in the learning's order (1, 2, 3 …) on this tab.
- Guide: part 19 gains a section for this tab (where, what each line and number means, steps, a real example from an
  evening's run, the caution), a screenshot `img/sambhavna-jump.jpg`, glossary entries for लक्षण and "learning की
  जोड़ी बात", a question in आम सवाल. Changelog entry.

## Part 2, as decided

The first plan (below, struck) read filings through NSE's API. On 10 Dec it turned out that NSE's API answers the
GitHub runners 403 every night (the R/S job's insider trades, pledges and auditor checks have all failed since about
May 2026), and BSE's API answers them 403 as well. Asked, the user chose to have the evening job read official
filings and NSE's older archive files from GitHub ("1 wala hi karo"). Neither refusal is worked around; what NSE's
archive host serves is used:

- **Filings, from today on**: NSE's own RSS feed of corporate announcements
  (`nsearchives.nseindia.com/content/RSS/Online_announcements.xml`, about the latest 7 hours, ~440 filings) read
  every hour by a small job (`.github/workflows/filings.yml`) into `sambhavna-filings.json.gz` in the cr360-data
  release: each filing as symbol (the company's name matched to NSE's lists), time and kind from its subject
  (results, order, board meeting, outcome, rating, corporate action, other). The store keeps the spans it holds
  without a gap; a run that finds the feed has moved past its last filing starts a new span. There is no history
  before 10 Dec 2026, so these numbers enter the model as they accumulate, and a sign from them can enter the names'
  rule only once they cover two of the check's windows (about two years).
- **Delivery, five years**: NSE's daily `sec_bhavdata_full` files (the big-money job's), read back five years by the
  evening job within 15 minutes a run, continuing where it stopped, into `sambhavna-market.json.gz`.
- **Bulk and block deals**: from the big-money store (since 19 Oct 2026), kept for good in the same store.
- **Promoter and insider trades**: not used. NSE has served none to GitHub since April 2026; stale numbers would
  read as "no promoter buying".
- **The rows gain event numbers**, each only what was public by the evening:
  - `fil_any1`, `fil_results1`: filings, and results filings, since the last evening (18:30 IST to 18:30 IST);
  - `fil_any5`, `fil_order5`: filings, and order or contract filings, in the last five evenings;
  - `deliv`, `deliv_20`: the previous session's delivery share, and that against its 20-session average (the
    evening's own file is often out after the job starts, so the previous session's is used, always);
  - `deal_net5`: net bulk/block buying, ₹ crore, in the five sessions before.
  Blank where the source does not cover the evening (before its first day, in a gap, for BSE-only shares).
- **Searched like any sign**, but a code is searched only on rows whose sessions it covers (95%+), and the evening's
  search may use an event code only when it was searchable in at least two of the check's windows.
- **What is common** includes them; for the filing counts, the share of risers with at least one against the rest's.
- **The app** labels the new codes in Hindi; the guide says what news the learning reads and what it cannot.

~~First plan: filings through `cr360/nse_public_adapter.py`; deals and insider trades from the stores.~~

## Left to the builder

The exact event kinds' matching words; the time budget of the filings top-up; the archive back-fill's reach; the
event codes' names; the cards' and lines' exact Hindi; the screenshot's evening. Each is ledgered as a ruling.
