# 🎯 संभावना (the evening's likely risers) — design

UI approved in conversation on 10 Dec 2026 ("Nhi Thik hai, bilkul aise hi banao"); the old learner stays, unseen
("wo screen par bas nhi dikhna chahiye baki wo apna kaam karta rahe ... aaj wala jo banega wo naye chip me bajar ke
bagal me dikhega").

## Why

The user wants the app to learn, from every share it scans, what came before the rises, and to name each evening
the shares likely to rise next: for a day trade, for a few weeks, for months, and the big one-day jumps. Only names
it is sure of: "confirm" ones, where 60-70% reach the target and, of the rest, 40-50% still end up.

## The bar, as measured

A target is shown only if its check passes: of the shares it would have named, **60%+ reach the target and at most
20% end at a loss** (the user's "of the rest 40-50% up", which for a target the share reaches 60-90% of the time
comes to about one in five or fewer ending down), on at least 30 named shares. Told to the user on 9 Dec; open to
correction.

Measured in three rounds (draft PR, never merged), learning only from what came before each test window, four
separate three-month windows (252 evenings). Rounds one and two:

| Target | Names | Reached | Ended at a loss | Any share (random) | Shown? |
|---|---|---|---|---|---|
| आज 1%+ (same session, from the open) | top 3 | 90% | 9.5% | 60% | yes |
| 4 हफ़्ते 5%+ (20 sessions) | top 3 | 82.5% | 16% | 64% | yes |
| 5 दिन 8%+ | only when the learning is 80%+ sure | 67% | 18% | 20% | yes, often none |
| एक दिन 8%+ | top 1 | 43% | 35% | 4% | no |
| 6 महीने 20%+ | top 1 | 57% (two windows below random) | 41% | 50% | no |

Round two's best names were often locked all the next session at the upper limit (nobody could sell, so nobody
could buy), and it counted them as bought. Round three (9 Dec, 4,152,863 closes of 4,364 shares, 2022-06 to
2026-12) buys at the next open only when the share was not locked, learns a second model for the lock, and ranks by
p = chance of the target × (1 − chance of the lock). Shares trading a median ₹0.5 crore or more a session (2,836):

| Target | Rule | Named | Reached | Ended at a loss | Average trade | Any share | Shown? |
|---|---|---|---|---|---|---|---|
| आज 1% (same session) | top 3 | 752 | 83.0% | 16.6% | +0.1% | 59.6% | yes |
| 4 हफ़्ते 5% (20 sessions) | top 3 | 752 | 77.3% | 21.3% | +0.7% | 64.2% | no |
| 4 हफ़्ते 5% | p ≥ 0.8 | 60,859 (171 evenings) | 79.6% | 18.8% | +1.9% | — | yes, as top 3 of p ≥ 0.8 |
| 5 दिन में 8% | p ≥ 0.7 | 712 (13 evenings) | 77.5% | 14.2% | +5.7% | 20.4% | yes, as top 5 of p ≥ 0.7; most evenings none |
| कल 8% उछाल (same session) | top 1 | 252 | 27.0% | 55.2% | +1.2% | 3.6% | no |
| 6 महीने 20% | — | not measured in round three | | | | | only if the weekly check passes |

The 1% target passes the bar, but its average trade is about nothing: the misses lose about 4% on average. The tab
stays (it meets the bar the user set) and says so twice: the rule line warns that misses lose more than 1%, and the
check line gives the average trade for every tab. Told to the user on 10 Dec.

The app's own check on its first evening (9 Dec 2026's close, run on the branch; 1,612,327 closes of 2,835 shares)
judged the rules as shipped. It agrees on three targets and not on 5 दिन में 8%, whose top 5 of p ≥ 0.7 are far
fewer than all of p ≥ 0.7 and lost more often:

| Target (rule) | Named | Reached | Ended at a loss | Average trade | Shown? |
|---|---|---|---|---|---|
| आज 1% (top 3) | 752 | 82.3% | 17.6% | 0.0% | yes |
| 4 हफ़्ते 5% (top 3 of p ≥ 0.8) | 504 | 79.4% | 19.6% | +1.1% | yes, just; none named that evening |
| 5 दिन में 8% (top 5 of p ≥ 0.7) | 45 | 64.4% | 31.1% | +2.8% | no |
| कल 8% उछाल (top 1) | 252 | 23.8% | 55.6% | +0.8% | no |
| 6 महीने 20% (top 1) | 251 | 58.2% | 40.2% | +3.4% | no |

A second run an hour later, on the same close with three more shares from Yahoo (1,612,830 closes of 2,838), and
with a card's chance counted over named closes only (a fix: it had counted every close of a like chance, so the
1% tab's cards said 58-66% beside 82% in the check line): आज 1% 752 named, 82.6% / 17.4% / +0.0%, shown; 4 हफ़्ते
5% 487, 78.0% / 21.1% / +0.6%, not shown; 5 दिन में 8% 38, 57.9% / 39.5%; कल 8% उछाल 252, 26.6% / 51.6%;
6 महीने 20% 251, 48.2% / 48.6%. 4 हफ़्ते 5% sits on the bar and will come and go from week to week; its rule is not
tuned further, since tuning it on the check's own windows would make the check judge its own choice.

## Goals

- **Evening job** (GitHub Actions, every market evening): daily candles of every share the app scans, the app's own
  numbers at each close (as `learner/Measure.kt`), a gradient-boosted model per target trained on everything whose
  outcome is known, and a second model for "locked at the upper limit tomorrow" (can't be bought). It ranks today's
  closes by the chance a share can be bought and reaches the target, and writes `sambhavna.json` to the
  `cr360-data` pre-release, next to `setups.json`.
- **The check, every Saturday morning** (and on any evening whose kept check is over six days old, or whose
  targets changed): the same learning on the four latest windows it never saw, judging exactly the rule the evening
  names by; a target whose check fails is not shown. The live track record (below) also counts: once it has 30 named shares and falls below the
  bar, the target is hidden until it is back.
- **Track record**: `sambhavna-record.json` in the same release keeps every name ever published (session, target,
  the next open, what happened). The evening job fills in the outcomes as sessions pass.
- **Phone**:
  - a chip **🎯 संभावना** next to बाज़ार on the main screen opens the संभावना sheet;
  - one tab per target that passes, in the order कल 8% उछाल, 5 दिन में 8%, आज 1%, 4 हफ़्ते 5%, 6 महीने 20%;
  - a card per share: name, the chance (e.g. 86%), the target ("कल खुलने के भाव से +1%", ≈ ₹ from today's
    close), how the rest did ("न पहुँचे तो भी 48% ऊपर बंद"), why (up to three plain reasons), and the past count
    ("ऐसे 422 नाम, 380 लक्ष्य तक");
  - "आज कोई पक्का share नहीं" on a tab with none;
  - the track record at the bottom: the last 30 sessions per target;
  - a 🎯 line on the list card and in the detail of a share named today ("🎯 संभावना: आज 1%+ · 86%");
  - a notification at about 8 pm, also kept in सूचनाएँ ("🎯 संभावना: आज 3 share — A, B, C"), tap opens the sheet;
  - a switch for that notification in Menu → settings, on by default, like बड़े पैसे की चाल.
- Guide part (where, each number, steps, an example with real numbers, cautions), Menu list, शब्दकोश (संभावना,
  लक्ष्य, circuit/lock), आम सवाल, screenshot, changelog.

## Non-goals

- No orders, ever; no stop-loss advice beyond what the check measured (it measured no stop).
- No learning on the phone; no intraday re-ranking during the session.
- Thinly traded shares (median turnover under ₹0.5 crore a session, the app's own floor): never named.
- कल 8% उछाल fails the bar and is not shown; 6 महीने 20% is shown only if its weekly check passes. The job keeps
  checking both every Saturday, so a tab appears on its own if one ever passes.
- The old learner (setups-learn, `setups.json`) is untouched: it keeps setting stops, targets and watchlist alerts.

## Anti-goals

- Never show a target whose check failed, and never round a failing number up. The cards say "संभावना", never
  "पक्का" for a single share, and every screen says it is learned from the past, not a guarantee.
- A share locked at its upper limit is not named as if it could be bought.
- No secret, key or account data anywhere in this: the job reads public daily candles only.

## Approaches

1. **Evening job learns, the phone downloads a small file (chosen).** Gradient boosting in Python on GitHub's
   machine; the phone only reads a few KB each evening. It is what the three measurement rounds tested, so the
   numbers above are the numbers of what ships.
2. **Learning on the phone.** Millions of rows across 4,400 shares and five years: too slow and too heavy for a
   phone in the background, and every phone would learn the same thing.
3. **Grow the old learner (condition mining in Kotlin, `SetupMiner`).** Its rules are fixed condition sets with a
   success rate, and the ones it shows reach Target 1 in roughly a third to two fifths of plans (CPPLUS: 39%
   against 25% for all). It cannot give a per-share chance, and the measurement showed the boosted model clears
   the bar where those rules do not.

## Calls made (the builder's, open to change)

- The job runs at 18:41 IST (after setups-learn at 18:11) with 150 minutes; the phone fetches the file from 19:30,
  retrying every 30 minutes, and from the live-scan worker notifies once per session, about 8 pm, until the next
  session opens. No notification on a day with no names; the sheet says so.
- Names per tab (round three): top 3 for आज 1%; top 3 of p ≥ 0.8 for 4 हफ़्ते 5%; top 5 of p ≥ 0.7 for 5 दिन में
  8%; top 1 for कल 8% उछाल and 6 महीने 20%. The check judges exactly these rules.
- The card's "चांस" is the reach rate, in the check, of names whose p fell in the same tenth (0.7–0.8, say), not
  the raw p: it is a count of what happened. Its count is on the card ("पहले ऐसे 1,204 में से 975 पहुँचे").
- "Why" is rule-based: up to three of a fixed list of facts (recent 8% jumps, days since the last, the daily range
  against its usual, volume rising, above the 20/50-day average, five-day and twenty-day change) where the share is
  in the top fifth of all shares today. The phone turns each code into Hindi.
- The 🎯 emoji is shared with the app's own "🎯 High-probability breakout" line; the new line always says
  "संभावना", so the two read apart.
