# 🎯 संभावना: "🔍 उछाल की जाँच" and "🚀 उछाल शुरू" — design

Asked for on 20 Dec 2026. After seeing that BSE Ltd rose 9.2% on 18 Dec with nothing unusual the evening before, the
user asked for a check of every jump ("Haa uchhal ki jaanch bana do"), for the learner to know of the jumps and to
foresee them ("ye v learner ko pta rahe aur pahle se wo iska anuman laga sake"), and, offered the evening before or
the same morning, declined to choose: "Bara aur chhota kaam nhi dekhna hai mujhe tum sab banao aur wo sara kaam karo
jisse pahle hi pta chal sake". So both are built, and every choice below that the user did not make is marked as the
builder's call.

## Why

On 18 Dec 38 shares closed 8%+ above the previous close; none had been named the evening before in any tab. Many
moved on that day's news (KRSNAA traded 272 times its usual volume, JARO 262 times) and many closed locked at the upper
limit. The evening learner already learns from every past jump (every close is a row with the next day's outcome),
yet "कल 8%" reaches its target for 27 names in 100 against 3 for a random share and loses on half. Yahoo's 15-minute
bars show what the evening could not: BSE opened 5.8% up at 09:15 on 18 Dec and was 7.6% up by 10:30. So:

1. Show every evening which shares jumped and what the app knew of each the evening before, and keep count of how
   many it had foreseen — the honest measure of whether foreseeing is improving.
2. Give the evening learning what it lacked: how the share's industry moved, and (part 2) how the share traded in its
   last hour.
3. Catch a jump while it starts: during the morning, from how far a share has risen, how fast its volume is coming
   and whether it holds near its high, say how often shares like it went on to 8% that day — and notify only where
   that held on sessions it was not learned from.

## Goals

- **Evening, 🔍 उछाल की जाँच**: a tab in 🎯 संभावना listing the latest session's 8%+ risers (close over the previous
  close), each with its rise, opening gap, volume against its average, whether it closed at its high or was locked
  all day, and the evening before: its "कल 8%" chance and rank among all shares, how many of the four jump signs it
  carried, whether any tab named it, delivery, net bulk/block deals, filings, and how its industry did. On top: how
  many were foreseen (named in any tab, or in the top 50 by "कल 8%" chance), the same over the last 30 sessions, and
  what the risers of the last 60 sessions had in common the evening before.
- **Evening learning**: three industry numbers in every row (`sec_chg1`, `sec_up5`, `vs_sec`) and, from part 2's
  intraday store, two last-hour numbers (`lh_chg`, `lh_vol`); every target learns from them as from any other number.
  Tonight's "कल 8%" chance of every share is kept so tomorrow's check can say where each riser stood.
- **Morning, 🚀 उछाल शुरू**: the learner keeps every share's 15-minute bars as checkpoint snapshots (30, 45, 60, 90,
  120 and 180 minutes after 09:15), learns from them a table of how shares already 2–8% up went on, checks the table
  on the latest third of its sessions, and publishes it. The phone, on each scan between 09:45 and 12:45, looks each
  rising share up in the table; a share in a cell that passed raises one notice that day, and every such share is
  listed in a 🚀 tab with its cell's figures.

## Non-goals

- No promise to foresee news. The tab says plainly how many risers were foreseen.
- No buying advice: notices and tabs give the past figures, never "खरीदें".
- No new data source and nothing from NSE/BSE hosts that the evening job does not already read; intraday bars come
  from the Yahoo chart API the rows builder already uses.
- Not a second scan: the morning alert rides on the app's own live scan.

## Anti-goals

- An alert that fires on shares that mostly fall. The morning notice fires only for cells whose figures held on held-out
  sessions (bar below); otherwise the 🚀 tab is marked ⚠ and nothing is notified.
- A check that counts what could not be bought: a share locked at its upper limit is never a candidate and is marked
  in the evening check.
- Hindsight in the evening check: the "कल 8%" chance shown is the one computed that evening, kept overnight, never
  recomputed by a model that has since seen the jump.

## Constraints

- The learner and the phone must mean the same thing by every number: snapshot and feature code lives in the app
  (free of Android types, unit tested) and is compiled into the rows builder, as the setup code already is.
- The evening job keeps its 150-minute limit; one request per share for 15-minute bars (range 60d) with the rows
  builder's retries and threads.
- Files live in the cr360-data pre-release like the others; a run off main keeps them as an artifact.
- Every user-visible change: changelog entry (the 11 Dec entry gets "1.2.168") and the beginner's guide (new part,
  screenshots, glossary, questions, contents).

## Approaches

The user chose "all of it" over choosing between the evening and the morning, so both are built.

- **Evening foreseeing** — (a) new numbers the learning lacked (industry, last hour) fed to the existing learning,
  and a nightly check that counts what it foresaw; (b) a sign search for "कल 8%" like "कल 5% उछाल"'s; (c) a separate
  model for 8% risers only. (a) is built: the existing learning already weighs every number, so new numbers help every
  target, and the check measures the result. (b) and (c) duplicate what "कल 8%" already learns. *Builder's call.*
- **Morning model** — (a) a table of cells over a few banded numbers, chosen and checked on separate sessions; (b) a
  decision tree exported to the phone; (c) the gradient-boosted model run on the server only. (c) cannot see the
  morning (the server has no live prices). (a) is built over (b): its cells can be shown in words on a card and
  counted honestly with 60 sessions of data, and coarser cells stand in where data is thin. *Builder's call.*
- **History** — 15-minute bars (60 days, volume reliable) kept and grown every evening, against 60-minute bars (three
  years, but the 09:15 bar's volume is mostly zero). 15-minute bars are used; the tab says how many sessions it
  learned from. *Builder's call.*

## The design

### Evening (learner/sambhavna.py, learner/SambhavnaRows.kt)

- Rows gain `sector` (the industry from data/sectors.json by ISIN, empty when unknown; not a feature) and `vol50` (the
  mean volume of the 50 sessions to the close).
- `load()` adds per session and industry (industries with 3+ shares that session): `sec_chg1` the industry's median
  day change, `sec_up5` its share of shares up 5%+, `vs_sec` the share's change less `sec_chg1`.
- Tonight's "कल 8%" chance of every share of the latest session, with its rank, is written to
  `sambhavna-jumps.json.gz` with the 60-session log of the check.
- The check (`jumps()`): risers are the latest session's rows with `chg1` ≥ 8%; for each, the evening before from the
  previous session's row and the kept chances; caught = named in any tab that evening (the record), top 50 = rank ≤ 50.
  At most 60 risers are listed, highest first. `common` is learner/signs.py's common list for next-close-over-close
  ≥ 8% over the last 60 sessions. The result is `jumps` in sambhavna.json.
- A missing or older chances file leaves chance and rank blank ("कल शाम का चांस नहीं रखा गया").

### Morning (learner/early.py, app IntradaySnapshots.kt, EarlyBook.kt)

- The rows builder, given an extra argument, also reads each share's 15-minute bars (range 60d) and writes
  `intraday.csv.gz`: per share and session with a 09:15 first bar, the previous official close, open, high, low,
  close, the bars' volume, at each checkpoint the price, high so far and volume so far, and the last hour's change
  and share of volume (from 14:30). Muhurat and other odd sessions (no 09:15 bar) are skipped.
- learner/early.py merges it into `sambhavna-intraday.json.gz` (400 sessions kept; last-hour numbers for every
  share-session, snapshots only where some checkpoint is 2%+ up), feeds `lh_chg` and `lh_vol` to the rows, and builds
  the table:
  - a candidate is a share-session at a checkpoint with 2% ≤ rise < 8% over the previous close, high so far < 8%,
    not locked (high so far above low so far) and the previous evening's `vol50` known;
  - bands: rise 2–3, 3–4, 4–5, 5–6, 6–8%; pace (volume so far ÷ `vol50`) < 0.25, 0.25–0.5, 0.5–1, 1+; off the high
    (price ÷ high so far − 1) ≥ −1%, −1 to −3%, below −3%; a recent jumper (an 8% jump in 60 sessions) or not;
  - reached = the session's high ≥ 1.08 × previous close; the result of buying at the checkpoint price = to 8% when
    reached, else the close; lost = not reached and closed below the checkpoint price;
  - a cell is (checkpoint, rise, pace, off-high, jumper), falling back to coarser keys (no jumper; no off-high;
    checkpoint and rise only) where it has under 40 candidates;
  - it alerts when its candidates reached 8% half the time or more with a mean result of +1% or more;
  - the check: cells chosen on the first two thirds of the sessions, alerts counted on the last third; the table
    notifies only when those alerts number 30+, reached 50%+ and averaged +1%+ (*builder's call*, a bar for a
    same-day move from the alert price, laxer than the evening's 60% because the move is shorter and the result is
    counted from the price at the alert).
  - The result is `early` in sambhavna.json.
- The phone (ScanEngine after each scan, 09:45–12:45 on a weekday): for each share with today's forming bar, the
  checkpoint is the largest not after the minutes since 09:15; rise, pace, off-high and jumper from its daily bars;
  the cell's figures decide. One notice per share per day, through a new setting "🚀 उछाल शुरू की सूचना" (on by
  default, *builder's call*: notices fire only where the check passed). A file older than four days raises none.
- The 🚀 tab lists the latest scan's candidates, alerting cells first, each with its cell in words and figures, and
  the check; ⚠ when the check failed.

## Review focus (what the tests must pin)

- A share locked at the upper limit, or opening 8%+ up, is never a candidate.
- A session without a 09:15 bar (Muhurat, half data) is skipped, not shifted.
- A riser whose evening-before chance was not kept shows a blank, not a recomputed chance.
- The phone's numbers for a share equal the learner's for the same bars (shared code, same test bars).
- No notice before 09:45, after 12:45, twice for one share in a day, or from a file older than four days.

## Left to the builder

Screen wording and layout within the existing sheet style; file field names; test data.
