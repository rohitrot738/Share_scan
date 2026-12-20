# 🔍 उछाल की जाँच and 🚀 उछाल शुरू Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every evening show the day's 8%+ risers and what the app knew of each the evening before, give the evening learning industry and last-hour numbers, and during the morning notify shares whose 2–8% rise looks like past rises that went on to 8%.

**Architecture:** The evening job's rows builder (Kotlin, compiled with app code) also writes 15-minute snapshot rows; `learner/early.py` keeps them in a store and learns a banded cell table checked on held-out sessions; `learner/sambhavna.py` adds industry and last-hour numbers, keeps tonight's "कल 8%" chances and writes the jump check. The app parses both into new 🎯 संभावना tabs and, after each scan between 09:45 and 12:45, looks rising shares up in the cell table with the same input code the builder used.

**Tech Stack:** Kotlin (Android app, pure classes unit tested with JUnit), Python 3.12 (pandas, numpy, scikit-learn), GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-20-uchhal-ki-jaanch-design.md`

## Global Constraints

- Evening job keeps its 150-minute limit; one extra Yahoo request per share (`range=60d&interval=15m`), with the rows builder's retries.
- Candidates: 2% ≤ rise < 8% over the previous close, high so far < 8%, high so far > low so far, previous evening's vol50 known.
- Checkpoints 30, 45, 60, 90, 120, 180 minutes after 09:15. Bands: rise 2–3, 3–4, 4–5, 5–6, 6–8%; pace < 0.25, 0.25–0.5, 0.5–1, 1+; off-high ≥ −1%, −1 to −3%, < −3%; jumper = an 8% high-over-previous-close in the 60 sessions to the previous close.
- Cell fallback (jumper dropped, then off-high, then checkpoint + rise only) under 40 candidates. Cell alerts at reached ≥ 50% and mean ≥ +1%. Check: cells from the first 2/3 of sessions, alerts counted on the last 1/3; notify only when ≥ 30 alerts, reached ≥ 50%, mean ≥ +1%.
- Store keeps 400 sessions. Jump log keeps 60 sessions; at most 60 risers listed; top 50 = rank ≤ 50.
- Phone: 09:45–12:45 on weekdays, one notice per share per day, setting "🚀 उछाल शुरू की सूचना" default on, none from a table whose last session is more than 4 days old.
- No buying words ("खरीदें") in notices or tabs. Hindi in values/ and values-hi/, English in values-en/.
- Changelog: 2026-12-11 entry gets `"version": "1.2.168"`; new top entry dated 2026-12-20. Guide: new part, screenshots (360px JPEG), शब्दकोश, आम सवाल, contents.
- Remove `tools/probe/`, `.github/workflows/probe-intraday.yml` and any screenshot workflow before merge.

## Review Focus

- A share whose daily bar is locked (high = low) at a 5% or 10% band, rise within 2–8%: never a candidate — pinned in Task 1 (`lockedAtLimitIsNotACandidate`).
- 15-minute bars missing the 09:15 bar, or with a hole before a checkpoint: session skipped / checkpoint left blank, never shifted — pinned in Task 2 (`sessionWithoutOpeningBarIsSkipped`, `holeBeforeCheckpointLeavesItBlank`).
- Chances file of an older session than the riser's evening before: blank chance and rank — pinned in Task 3 (`test_chance_blank_when_kept_for_another_evening`).
- Early file whose cells lack a level-0 key: the phone falls back the same way the learner does — pinned in Task 5 (`lookupFallsBackLikeTheLearner`) against fixture shared with Task 4's test values.
- Scan at 09:44, 12:46, Saturday, twice for one share, stale file: no notice — pinned in Task 6 (`EarlyTodayTest`).

---

### Task 1: Shared early-move inputs (app, pure)

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/EarlyMove.kt`
- Test: `app/src/test/java/com/rohit/share_scan/EarlyMoveTest.kt`

**Interfaces:**
- Produces:
  - `object EarlyMove { const val FROM = 0.02; const val JUMP = 0.08; val CHECKPOINTS: List<Int> = listOf(30,45,60,90,120,180) }`
  - `data class EarlyMove.Inputs(val rise: Double, val pace: Double, val offHigh: Double, val jumper: Boolean, val candidate: Boolean)`
  - `fun inputs(prevClose: Double, price: Double, high: Double, low: Double, volume: Double, vol50: Double, spikes60: Int): Inputs?` — null when prevClose, price ≤ 0 or non-finite; `candidate` per Global Constraints (vol50 must be > 0 and finite).
  - `fun vol50(volume: DoubleArray, t: Int): Double` — mean of `volume[max(0,t-49)..t]` (same as SambhavnaRows `volAvg(50)`).
  - `fun spikes60(close: DoubleArray, high: DoubleArray, t: Int): Int` — count over i in `max(1,t-59)..t` of `high[i]/close[i-1]-1 >= 0.08`.
  - `fun checkpoint(minutesSinceOpen: Double): Int?` — largest checkpoint ≤ minutes; null below 30.
  - `fun band(value: Double, edges: List<Double>): Int` — number of edges ≤ value.

- [ ] Step 1: Write tests: `candidateBetweenTwoAndEightPercent` (prev 100, price 103, high 104, low 99, vol 5e5, vol50 1e6 → rise 0.03, pace 0.5, offHigh ≈ −0.009615, candidate true); `eightPercentHighIsNotACandidate` (high 108 → false); `lockedAtLimitIsNotACandidate` (price = high = low = 105 → false); `unknownVol50IsNotACandidate` (vol50 NaN → false); `jumperFromSpikes` (spikes60 1 → true, 0 → false); `spikesAndVolumeLikeTheRowsBuilder` (hand arrays); `checkpointIsTheLatestNotAfter` (29.9 → null, 30 → 30, 52 → 45, 210 → 180); `bandCountsEdgesAtOrBelow` (0.03 in [0.03,0.04,0.05,0.06] → 1; 0.0299 → 0; 0.07 → 4).
- [ ] Step 2: Run locally with scratchpad `jvm/run.sh` (add EarlyMove + test to its list). Expected: compile failure (EarlyMove missing).
- [ ] Step 3: Implement `EarlyMove.kt`.
- [ ] Step 4: Run. Expected: all EarlyMoveTest pass.
- [ ] Step 5: Commit "EarlyMove: the inputs the morning table and the phone share".

### Task 2: Rows builder writes `sector` and `intraday.csv.gz`

**Files:**
- Modify: `learner/SambhavnaRows.kt`, `.github/workflows/sambhavna.yml` (compile list adds `EarlyMove`; Rows step passes `intraday.csv.gz`)
- Create: `learner/Intraday.kt` (package `com.rohit.share_scan.sambhavna`, pure: bars → CSV lines)
- Test: `learner/IntradayTest.kt` (JUnit, run in CI by compiling with kotlinc and junit jars — step added to sambhavna.yml)

**Interfaces:**
- Consumes: `EarlyMove.inputs`, `EarlyMove.vol50`, `EarlyMove.spikes60`, `EarlyMove.CHECKPOINTS`.
- Produces:
  - rows CSV gains column `sector` after `market` (string from `SectorBook.of(isin)`, empty when unknown; `data/sectors.json` read from the checkout).
  - `intraday.csv.gz` header: `symbol,market,day,prev_close,high,close,vol50,jumper,lh_chg,lh_vol,` then for each k in CHECKPOINTS `p{k},rise{k},pace{k},off{k},cand{k}`.
  - `object Intraday { class Bar(val start: Long /*epoch s*/, val open, high, low, close, volume: Double); fun lines(symbol: String, market: String, days: LongArray, close: DoubleArray, high: DoubleArray, volume: DoubleArray, bars: List<Bar>): List<String> }` — groups bars by IST day; skips a day whose first bar is not 09:15 or that is not in `days` or is index 0; at checkpoint k uses bars with start offset ≤ k−15 and requires the bar at offset k−15 (else the checkpoint's five cells are blank); prev_close/high/close from the daily arrays; vol50/jumper at the previous daily index; lh_chg = daily close ÷ close of the last bar starting before 14:30 − 1; lh_vol = volume of bars starting ≥ 14:30 ÷ all bars' volume (blank when no such bars).

- [ ] Step 1: Write `IntradayTest`: `sessionWithoutOpeningBarIsSkipped`; `holeBeforeCheckpointLeavesItBlank`; `checkpointSnapshotFromBarsSoFar` (bars 09:15 and 09:30 → p30 = 09:30 close, high-so-far max of both, pace = summed volume ÷ vol50 of the previous day); `lastHourFromTwoThirty`.
- [ ] Step 2: Compile and run with scratchpad kotlinc + junit. Expected: fails (Intraday missing).
- [ ] Step 3: Implement `Intraday.kt`; wire into `SambhavnaRows.kt` (third argument = intraday path; one extra `range=60d&interval=15m` request per charted liquid share; `sector` column).
- [ ] Step 4: Run tests. Expected: pass. Compile the whole builder with the workflow's file list. Expected: compiles.
- [ ] Step 5: Commit "Rows builder: industry column and the 15-minute snapshots".

### Task 3: Evening learner — industry numbers, kept chances, the jump check

**Files:**
- Modify: `learner/sambhavna.py`, `learner/signs.py` (`common(..., thresholds=THRESHOLDS)`), `learner/test_sambhavna.py`

**Interfaces:**
- Consumes: rows with `sector`; store CSV from Task 4 (`--intraday`), `early.json` from Task 4 (`--early`).
- Produces:
  - `load()` adds `sec_chg1`, `sec_up5`, `vs_sec` (industries with 3+ shares that session, else NaN); `sector` in NOT_FEATURES; with `intraday=` DataFrame adds `lh_chg`, `lh_vol` by (symbol, market, day).
  - `chances_of(today: DataFrame) -> dict` → `{"SYM|MKT": [p, rank]}` (rank 1 = highest p).
  - `jumps(d, kept: dict|None, record: list, session: str) -> (dict, dict)` → (`jumps` entry, new kept log). Entry: `{"session", "risers": [...], "count", "caught", "top50", "kept": bool, "log30": {"sessions","risers","caught","top50"}, "common": {"8": [...]}}`; riser: `{"symbol","market","sector","rise","gap","vol","at_high","locked","sec_chg1","chance","rank","signs","named":[tab ids],"deliv","deal_net5","fil_any1"}` (None where unknown).
  - `sambhavna-jumps.json.gz`: `{"session": iso, "chances": {...}, "log": [{"session","risers","caught","top50"}]}` (60 kept).
  - `sambhavna.json` gains `"jumps"` and `"early"` (the latter copied from `--early` when the file reads).
- [ ] Step 1: Tests: `test_industry_numbers_need_three_shares`; `test_sector_is_not_a_feature`; `test_chances_rank_highest_first`; `test_riser_shows_the_evening_before` (prev row signs count, named tabs from record); `test_chance_blank_when_kept_for_another_evening`; `test_locked_riser_marked`; `test_log_keeps_sixty_and_sums_thirty`; `test_last_hour_numbers_joined`.
- [ ] Step 2: Run `python -I learner/test_sambhavna.py`. Expected: new tests fail.
- [ ] Step 3: Implement; wire into `main()` (`--intraday`, `--early`, `--jumps-file`).
- [ ] Step 4: Run all three learner test files. Expected: pass. Run `sambhavna.py` on scratchpad `jc/rows.csv.gz` with a fake sector column (smoke). Expected: writes `jumps`.
- [ ] Step 5: Commit "Learner: industry numbers, kept chances and 🔍 the jump check".

### Task 4: Morning table (`learner/early.py`)

**Files:**
- Create: `learner/early.py`, `learner/test_early.py`
- Modify: `.github/workflows/sambhavna.yml` (fetch/publish `sambhavna-intraday.csv.gz` and `sambhavna-jumps.json.gz`; run `test_early.py`; step "Morning table" after Rows: `python -I learner/early.py intraday.csv.gz sambhavna-intraday.csv.gz early.json`, `continue-on-error: true`; Learn step gets `--intraday sambhavna-intraday.csv.gz --early early.json`)

**Interfaces:**
- Produces:
  - `merge(store: DataFrame|None, fresh: DataFrame, keep=400) -> DataFrame` (fresh wins on (symbol, market, day); checkpoint cells blank where no checkpoint has rise ≥ 0.02).
  - `candidates(store) -> DataFrame` long: day, symbol, market, k, rise, pace, off, jumper, reached, result, lost.
  - `BANDS = {"rise": [0.03,0.04,0.05,0.06], "pace": [0.25,0.5,1.0], "off": [-0.03,-0.01]}`; `LEVELS = [("k","r","p","o","j"), ("k","r","p","o"), ("k","r","p"), ("k","r")]`; `MIN_CELL = 40`.
  - `cells(c) -> dict[(level, key tuple)] -> {"n","hit","mean","lost","alert"}` (only n ≥ 40).
  - `lookup(cells, row) -> cell|None` finest level first.
  - `check(c) -> dict` `{"alerts","hit","mean","lost","sessions","passes"}` (first alerting checkpoint per share-session).
  - `table(store) -> dict` = `early` entry: `{"version":1,"from","to","sessions","checkpoints","bands","min_cell","base":{"n","hit"},"check":{...},"cells":[{"k","level","key":[...],"n","hit","mean","lost","alert"}]}`.
- [ ] Step 1: Tests: `test_locked_or_eight_percent_never_candidate`; `test_result_to_eight_or_close`; `test_bands_match_edges` (same values as EarlyMoveTest band case); `test_cell_falls_back_under_forty`; `test_check_counts_first_alert_per_share_day`; `test_bar_needs_thirty_alerts`; `test_merge_keeps_400_and_fresh_wins`.
- [ ] Step 2: Run. Expected: fail (module missing).
- [ ] Step 3: Implement.
- [ ] Step 4: Run. Expected: pass.
- [ ] Step 5: Commit "Learner: 🚀 the morning table, checked on its latest third".

### Task 5: App reads `jumps` and `early`

**Files:**
- Modify: `SambhavnaBook.kt`; Create: `EarlyBook.kt`; Test: `SambhavnaBookTest.kt` (jumps), `EarlyBookTest.kt`

**Interfaces:**
- Produces:
  - `SambhavnaBook.jumps: Jumps?` with `Jumps(session: LocalDate?, risers: List<Riser>, count, caught, top50: Int, kept: Boolean, log30: Log?, common: Map<Int, List<Common>>)`, `Riser(symbol, market, sector: String, rise, gap: Double?, vol: Double?, atHigh, locked: Boolean, secChg1: Double?, chance: Double?, rank: Int?, signs: Int?, named: List<Kind>, deliv: Double?, dealNet5: Double?, filings: Int?)`.
  - `SambhavnaBook.early: EarlyBook?`; `class EarlyBook(to: LocalDate?, sessions: Int, bands: Bands, base: Figures?, check: Check?, cells: Map<String, Cell>)` with `fun cell(k: Int, inputs: EarlyMove.Inputs): Cell?` (key string `"$level|$k|r|p|o|j"` built with `EarlyMove.band`), `val passes: Boolean`, `fun fresh(today: LocalDate): Boolean` (≤ 4 days).
- [ ] Step 1: Tests: `parsesJumps`, `missingJumpsIsNull`, `lookupFallsBackLikeTheLearner`, `staleAfterFourDays`, `checkFailingDoesNotPass`.
- [ ] Step 2: Run locally (jvm/run.sh). Expected: fail.
- [ ] Step 3: Implement.
- [ ] Step 4: Run. Expected: pass.
- [ ] Step 5: Commit "App: reads the jump check and the morning table".

### Task 6: Morning notice on the phone

**Files:**
- Modify: `BreakoutSignals.kt` (Signals gains `early: EarlyMove.Inputs?`, computed only when live, from `c[n-2]`, `h/l/v[n-1]`, `vol50(v, n-2)`, `spikes60(c, h, n-2)`), `NseScanner.kt` (ScanResult gains `early: EarlyMove.Inputs? = null`, not saved by ScanStore), `ScanEngine.kt` (after `watchAlerts` in `finish`), `Notifier.kt` (channel `early_move`, `fun earlyMoves(context, items)`), `NotificationLog.kt` (Kind EARLY if needed), `AppSettings.kt` (`earlyAlerts` default true), `res/layout/sheet_scan.xml` + its binder (switch).
- Create: `EarlyToday.kt` (pure), Test: `EarlyTodayTest.kt`

**Interfaces:**
- Produces: `class EarlyToday(date: LocalDate?, time: String?, items: List<Item>, told: Set<String>)`, `Item(symbol, k, rise, pace, offHigh, jumper, alert: Boolean, n: Int, hit: Double, mean: Double)`; `companion fun scan(previous: EarlyToday, results: List<ScanResult>, book: EarlyBook?, now: ZonedDateTime): Pair<EarlyToday, List<Item>>` (second = items to notify); `encode()/decode(text)`.
- [ ] Step 1: Tests: `noNoticeBefore0945OrAfter1245`, `noNoticeOnSaturday`, `oneNoticePerShareADay`, `newDayForgetsYesterday`, `staleTableNotifiesNothing`, `failedCheckListsButNotifiesNothing`, `encodeRoundTrips`.
- [ ] Step 2: Run. Expected: fail.
- [ ] Step 3: Implement EarlyToday; wire ScanEngine (any trigger, `AppSettings.earlyAlerts`), Notifier, setting switch.
- [ ] Step 4: Run local tests. Expected: pass. CI: `:app:lintDebug :app:testDebugUnitTest :app:assembleDebug` green.
- [ ] Step 5: Commit "App: 🚀 notice when a rising share looks like past 8% days".

### Task 7: The two tabs

**Files:**
- Modify: `SambhavnaSheet.kt`, `SambhavnaText.kt`, `SambhavnaSigns.kt` (KNOWN gains `sec_chg1`, `vs_sec` signed; `sec_up5` share; `lh_chg` signed; `lh_vol` share), `res/values*/strings_sambhavna.xml`

**Interfaces:**
- Consumes: `SambhavnaBook.jumps`, `SambhavnaBook.early`, `EarlyToday` file (`files/early-today.json`).
- Produces: chips "🔍 उछाल की जाँच" and "🚀 उछाल शुरू" after the target tabs (🚀 marked ⚠ when the check failed); 🔍 shows summary (count, caught, top 50, 30-session log), one card per riser, the common list; 🚀 shows the check, today's items (alerts first) with cell in words, the time of the scan, or "अभी कोई नहीं".
- [ ] Step 1: String resources in three locales; `SambhavnaSignsTest` case for new codes (`newCodesAreKnown`).
- [ ] Step 2: Run local test. Expected: fail then pass after adding codes.
- [ ] Step 3: Implement tabs.
- [ ] Step 4: CI green.
- [ ] Step 5: Commit "App: 🔍 उछाल की जाँच and 🚀 उछाल शुरू tabs".

### Task 8: Changelog, guide, screenshots, PR

**Files:**
- Modify: `app/src/main/assets/changelog.json`, `app/src/main/assets/guide/index.html`; Create: `app/src/main/assets/guide/img/jump-check.jpg`, `early-move.jpg`; temporary `.github/workflows/jump-shots.yml` (removed before merge); delete `tools/probe/`, `.github/workflows/probe-intraday.yml`.
- [ ] Step 1: Changelog entries.
- [ ] Step 2: Guide part with screenshots placeholders named; `GuideAssetTest` must pass in CI.
- [ ] Step 3: Emulator shots via temporary workflow (debug build, fake sambhavna.json + early-today.json pushed with run-as); shrink to 360px JPEG; commit images; show the user.
- [ ] Step 4: Remove temporary workflows/probe; push; draft PR; subscribe; CI green; self-review.
