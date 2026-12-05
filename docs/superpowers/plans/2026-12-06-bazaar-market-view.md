# बाज़ार Market View Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A landscape "बाज़ार" screen laid out like the user's reference: swarm strip, counts, sector cards, every F&O
share's day as a line, now-line bars, and buyers/sellers flow — reachable from a main-screen chip, a switch on the
Order Block screen, and a compact strip above the boards.

**Architecture:** Pure, JVM-tested logic (`MarketSeries`, `MarketFlow`, `FnoSectors`, `MarketSwarm`,
`MarketSnapshot`, the spark parsers) fed by the existing app-wide `OrderBlockFeed`, which gains a 5-minute spark read
for the lines and records volume deltas in its minute round. Three canvas views (`MarketStripView`,
`MarketLinesView`, `SectorCardView`) draw it, with one `TimeAnimator` each, run only while started and the market is
open. A new `MarketActivity` (sensorLandscape) hosts them; `OrderBlockActivity` gets the switch and the strip.

**Tech Stack:** Kotlin, Android Views/Canvas, coroutines, org.json; Python 3 (stdlib) for the sector build; JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-06-bazaar-market-view-design.md`

## Global Constraints

- Real prices only; decoration never moves a price. F&O shares of the kept scan (`OrderBlockFeed`'s `stocks`).
- Requests only through `IntradayRepository` (paced, 429-aware); nothing while no screen is started.
- Colours `terminal_*`; fonts JetBrains Mono (numbers, labels), Space Grotesk (titles), Mukta (Hindi text).
- Strings in `values` (Hindi), `values-hi` (Hindi), `values-en` (English); no text or name of the reference site.
- बाज़ार is `android:screenOrientation="sensorLandscape"`.
- Animations off (`ValueAnimator.areAnimatorsEnabled()` false) → end states, no loops.
- Flow window 15 min; 3 sectors each side; 5 shares each side; brackets 10 rows each end; rings 3 each end.
- Swarm R = 95th percentile of |%| rounded up, clamped 2..10. Lines' y range = 2nd..98th percentile of points plus 0
  and Nifty, padded 10%.
- Series re-read when none today or newest point older than 10 min (market open).
- Every commit ends with the two attribution lines; no model identifiers.

## Review Focus

1. Market closed (weekend): lines from the last session, no minute rounds — flow never ready, header "बाज़ार बंद",
   no loops. Test: `MarketFlowTest.oneRoundIsNotReady`, `MarketSnapshotTest.flowNotReadyHasNoBuyersOrSellers`.
2. Shares Yahoo did not answer for: absent, never a crash; an empty market draws an empty screen. Test:
   `MarketSnapshotTest.emptyMarket`.
3. Volume that falls or is missing (new day, a bad answer): no flow event, the share restarts. Test:
   `MarketFlowTest.fallingVolumeRestartsTheShare`, `missingVolumeCountsNothing`.
4. One-sided days (every share up) and a single sector: no lagging sector shown twice; breadth 1.0. Test:
   `MarketSnapshotTest.everyShareUpAndOneSector`.
5. An outlier (+18%): axis clamped at 10, its dot at the axis end, lines' range not flattened. Test:
   `MarketSwarmTest.outlierSitsAtTheEnd`, `MarketSnapshotTest.outlierDoesNotFlattenTheLines`.

---

### Task 1: Volume in quotes, the 5-minute spark lines

**Files:**
- Modify: `app/src/main/java/com/rohit/share_scan/LiveQuotes.kt`
- Modify: `app/src/main/java/com/rohit/share_scan/IntradayRepository.kt`
- Create: `app/src/main/java/com/rohit/share_scan/MarketSeries.kt` (types only here; logic in Task 2)
- Test: `app/src/test/java/com/rohit/share_scan/LiveQuotesTest.kt`

**Interfaces:**
- Produces: `LiveQuote(..., val volume: Long? = null)` (from `regularMarketVolume`, positive only);
  `LiveQuotes.sparkLinesAddress(tickers: List<String>): String` (`range=1d&interval=5m`);
  `LiveQuotes.parseSparkLines(json: String): Map<String, MarketSeries.Line>`;
  `MarketSeries.Point(at: Long /* epoch s */, price: Double)`, `MarketSeries.Line(previousClose: Double, points: List<Point>)`;
  `IntradayRepository.lines(tickers: List<String>, progress: (Int) -> Unit = {}): Map<String, MarketSeries.Line>`
  (chunks of `SPARK_SYMBOLS`, one paced request each, progress = tickers done);
  `IntradayRepository.indexQuote(ticker: String, maxAgeMs: Long): LiveQuote?` (one spark request, kept like quotes).

- [ ] **Step 1: Write the failing tests** in `LiveQuotesTest`:
  - `sparkCarriesTheDayVolume`: the existing spark fixture's SBIN quote has `volume == 11242399L`; a meta without
    `regularMarketVolume` gives `volume == null`.
  - `sparkLinesReadEveryShareFiveMinuteCloses`: a two-symbol 5-minute spark JSON (timestamps 1796355900, +300, +600;
    closes [1116.5, null, 1119.0] for SBIN.NS, chartPreviousClose 1116.0) → `Line(1116.0, [Point(1796355900,1116.5),
    Point(1796356500,1119.0)])` (null closes dropped); a symbol with no timestamps is left out.
  - `sparkLinesAddressAsksFiveMinutes`: address ends with `&range=1d&interval=5m` and escapes `M&M.NS` and `^NSEI`.
- [ ] **Step 2: Run** `$H/run.sh '*LiveQuotesTest*'` — Expected: compile failure (no `volume`, no `parseSparkLines`).
- [ ] **Step 3: Implement** the fields and parsers; `lines()`/`indexQuote()` in `IntradayRepository` reuse `fetch`
  and `keptQuotes`.
- [ ] **Step 4: Run** `$H/run.sh '*LiveQuotesTest*'` — Expected: all pass. Then `$H/run.sh` — all pass.
- [ ] **Step 5: Commit** "Quotes carry the day's volume; the 5-minute spark gives every share's line".

### Task 2: MarketSeries — lines that grow each minute

**Files:** Modify `MarketSeries.kt`; Test `app/src/test/java/com/rohit/share_scan/MarketSeriesTest.kt`

**Interfaces:**
- Produces: `MarketSeries.append(line: Line, at: Long, price: Double): Line` (adds when `at` is after the last point;
  a point within 60 s of the last replaces it; otherwise unchanged);
  `MarketSeries.stale(lines: Map<String, Line>, nowS: Long, open: Boolean): Boolean` (true when empty, or open and the
  newest point is older than 600 s or from another IST day);
  `MarketSeries.change(line: Line): Double?` (% of last price over previous close).

- [ ] **Step 1: Tests:** `appendAddsALaterPrice`, `aPriceWithinAMinuteReplacesTheLast`, `anOlderPriceIsIgnored`,
  `staleWhenEmptyOldOrAnotherDay` (empty → true; newest 601 s old & open → true; 599 s → false; closed & old → false;
  newest yesterday & open → true), `changeIsPercentOfPreviousClose` (1116 → 1127.16 = +1.0%).
- [ ] **Step 2: Run** `$H/run.sh '*MarketSeriesTest*'` — Expected: FAIL (unresolved).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — Expected: PASS; full suite PASS.
- [ ] **Step 5: Commit** "Market lines grow with each minute's price".

### Task 3: MarketFlow — buyers and sellers from minute volumes

**Files:** Create `app/src/main/java/com/rohit/share_scan/MarketFlow.kt`; Test `MarketFlowTest.kt`

**Interfaces:**
- Produces: `class MarketFlow(windowMs: Long = 15 * 60_000L)` with
  `fun take(symbol: String, atMs: Long, price: Double, volume: Long?)`,
  `fun net(symbol: String, nowMs: Long): Double` (₹, + buyers / − sellers, events newer than now − window),
  `fun ready(): Boolean` (some share has two observations), `fun clear()`.
- Rule: Δv = volume − last volume; Δv > 0 and a direction (sign of price − last price; 0 keeps the last direction)
  → event Δv × price × direction at `atMs`. A quote with `atMs` not after the last is ignored. Δv < 0 → the share
  restarts from this quote. `volume == null` → nothing recorded, observation not advanced.

- [ ] **Step 1: Tests:** `oneRoundIsNotReady`; `aRiseCountsToBuyers` (100@10:00 v1000 → 101@10:01 v1500: net = +500×101);
  `aFallCountsToSellers`; `anUnchangedPriceKeepsTheLastDirection`; `noDirectionYetCountsNothing` (first move flat);
  `eventsOlderThanTheWindowDrop` (event at 10:01, now 10:17 → 0.0); `fallingVolumeRestartsTheShare`;
  `missingVolumeCountsNothing`; `theSameQuoteTwiceCountsOnce`.
- [ ] **Step 2: Run** `$H/run.sh '*MarketFlowTest*'` — Expected: FAIL (unresolved).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — Expected: PASS; full suite PASS.
- [ ] **Step 5: Commit** "Buyers and sellers: each minute's turnover by the price's direction".

### Task 4: Sector names like the reference

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/FnoSectors.kt`; Test `FnoSectorsTest.kt`
- Create: `build_fno_sectors.py`, `.github/workflows/fno-sectors.yml`, `app/src/main/assets/fno-sectors.json`

**Interfaces:**
- Produces: `FnoSectors.parse(json: String): Map<String, String>` (`{"v":1,"updated":"…","sectors":{"SBIN":"PSU BANK"}}`;
  bad JSON → empty); `FnoSectors.label(symbol: String, industry: String, fine: Map<String, String>): String`
  (fine first, else `SHORT[industry]`, else the industry upper-cased, else "OTHER");
  `FnoSectors.load(context): Map<String, String>` (asset `fno-sectors.json`, read once).
- SHORT: Automobile and Auto Components→AUTO, Capital Goods→CAP GOODS, Chemicals→CHEMICALS, Construction→INFRA,
  Construction Materials→CEMENT, Consumer Durables→CONSUMER, Consumer Services→RETAIL, Diversified→DIVERSIFIED,
  Fast Moving Consumer Goods→FMCG, Financial Services→FINANCE, Forest Materials→PAPER, Healthcare→HEALTHCARE,
  Information Technology→IT, Media Entertainment & Publication→MEDIA, Metals & Mining→METAL,
  Oil Gas & Consumable Fuels→OIL & GAS, Power→POWER, Realty→REALTY, Services→SERVICES, Telecommunication→TELECOM,
  Textiles→TEXTILES, Utilities→UTILITIES.
- Script: for the F&O symbols in `app/src/main/assets/fno.json`, membership in NSE's sectoral lists (from
  `archives.nseindia.com/content/indices/` else `niftyindices.com/IndexConstituent/`, plain requests as
  `build_sectors.py`), first match wins: PSU BANK (`ind_niftypsubanklist.csv`), BANK (`ind_niftybanklist.csv`,
  `ind_niftyprivatebanklist.csv`), CAP MARKETS (`ind_niftycapitalmarkets_list.csv`), NBFC
  (`ind_niftyfinancialservicesexbank_list.csv`), PHARMA (`ind_niftypharmalist.csv`), DEFENCE
  (`ind_niftyindiadefence_list.csv`), IT, AUTO, METAL, REALTY, FMCG, MEDIA, OIL & GAS, CONSUMER (their `ind_nifty…`
  lists). A list that does not download is skipped and named in the log; the file keeps only matched symbols.
  Workflow: `workflow_dispatch`, weekly (Sundays 07:15 IST), and `push` on `build_fno_sectors.py`; commits the asset.

- [ ] **Step 1: Tests:** `fineNameFirst` (SBIN with fine PSU BANK → "PSU BANK"), `industryShortName` (Capital Goods →
  "CAP GOODS"), `unknownIndustryUpperCased`, `noIndustryIsOther`, `badJsonIsEmpty`.
- [ ] **Step 2: Run** `$H/run.sh '*FnoSectorsTest*'` — Expected: FAIL.
- [ ] **Step 3: Implement** `FnoSectors`; write the script, workflow and a seed asset `{"v":1,"updated":"","sectors":{}}`.
- [ ] **Step 4: Run** — Expected: PASS; `python3 -I build_fno_sectors.py --help` style dry check: script compiles
  (`python3 -m py_compile build_fno_sectors.py`).
- [ ] **Step 5: Commit, push**; the workflow run fills the asset (check its log for lists found and the count).

### Task 5: The snapshot and the swarm

**Files:** Create `MarketSwarm.kt`, `MarketSnapshot.kt`; Tests `MarketSwarmTest.kt`, `MarketSnapshotTest.kt`

**Interfaces:**
- Produces: `MarketSwarm.Slot(x: Float /* 0..1 */, level: Int /* +1.. up, −1.. down, 0 flat */)`;
  `MarketSwarm.range(changes: List<Double>): Double`; `MarketSwarm.layout(changes: List<Double>, range: Double,
  bins: Int, maxLevel: Int): List<Slot>` (same order as `changes`; nearest the axis = smallest |change| in the bin).
- `MarketSnapshot.Share(symbol, sector, change: Double, line: MarketSeries.Line?, flow: Double)`;
  `MarketSnapshot.Sector(name, change: Double, up: Int, down: Int, flow: Double, symbols: List<String>)`;
  `MarketSnapshot(shares /* by change desc */, sectors /* by change desc */, bullish: Int, bearish: Int,
  breadth: Float, leading: Sector?, lagging: Sector? /* null when < 2 sectors */, range: Double,
  ringed: Set<String>, buyers: List<Sector>, sellers: List<Sector>, buyShares: List<String>, sellShares: List<String>,
  flowReady: Boolean, nifty: Double?, lineLow: Double, lineHigh: Double, firstAt: Long, lastAt: Long)`;
  `MarketSnapshot.of(shares: List<Share>, nifty: Double?, flowReady: Boolean): MarketSnapshot`; `MarketSnapshot.EMPTY`.
- Sector change = mean of members' change; buyers = flow > 0 top 3 desc; sellers = flow < 0 top 3 asc; buy/sell
  shares top 5 each side by flow, flow ≠ 0; ringed = 3 highest + 3 lowest changes; lines' range per Global
  Constraints, over % points `(price/previousClose − 1) × 100`; firstAt/lastAt = earliest/latest point (epoch s).

- [ ] **Step 1: Tests:** swarm — `rangeIsThe95thPercentileRoundedUpBetween2And10`, `gainersStackUpLosersDown`,
  `nearestTheAxisIsTheSmallestMove`, `outlierSitsAtTheEnd`, `stackStopsAtMaxLevel`; snapshot — `countsAndBreadth`,
  `sectorsRankedByMeanChange`, `leadingAndLagging`, `everyShareUpAndOneSector`, `buyersAndSellersTopThree`,
  `flowNotReadyHasNoBuyersOrSellers`, `ringsOnTheThreeEachEnd`, `outlierDoesNotFlattenTheLines`, `emptyMarket`.
- [ ] **Step 2: Run** `$H/run.sh '*Market*Test*'` — Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — Expected: PASS; full suite PASS.
- [ ] **Step 5: Commit** "The market's snapshot: counts, sectors, swarm, buyers and sellers".

### Task 6: The feed reads lines and records the flow

**Files:** Modify `OrderBlockFeed.kt`, `OrderBlockActivity.kt` (use `OrderBlockFeed.shared`)

**Interfaces:**
- Produces on `OrderBlockFeed`: `suspend fun prepare(): Boolean` (stocks from the kept scan; false = no scan);
  `suspend fun loadSeries(progress: suspend (done: Int, total: Int) -> Unit)` (when `MarketSeries.stale`);
  `refresh()` now asks every F&O share, appends each quote to its line, feeds `MarketFlow`, reads Nifty;
  `fun market(): MarketSnapshot` (changes from quote, else line, else opening); `companion fun shared(context)`.
- Consumes: Tasks 1–5.

- [ ] **Step 1:** Existing `OrderBlockMergeTest`/`OrderBlockBoardTest` stay green (no Android test possible; the
  pure parts are tested). Implement; `$H/run.sh` — Expected: all pass.
- [ ] **Step 2: Commit** "The feed reads the lines and counts buyers and sellers each minute".

### Task 7: The views

**Files:** Create `MarketStripView.kt`, `MarketLinesView.kt`, `SectorCardAdapter.kt` (with `SectorCardView`,
`BreadthBarView`), `res/layout/item_sector_card.xml`

**Interfaces:**
- `MarketStripView.setSnapshot(s: MarketSnapshot)`, `setRunning(Boolean)`, `setHighlight(sector: String?)`;
  attr-free; `compact` property (portrait strip: smaller dots, labels on one line).
- `MarketLinesView.setSnapshot(s)`, `setRunning(Boolean)`, `setHighlight(sector: String?)`, `replayIntro()`.
- `SectorCardAdapter(onTap: (String) -> Unit)`: `submit(sectors: List<MarketSnapshot.Sector>, maxFlow: Double,
  flowReady: Boolean)`, `running`, `highlight`.
- Moves as the spec's "Moves"; one `TimeAnimator` per view; geometry built in setters/size changes only.

- [ ] **Step 1:** Implement; CI `android` job compiles (pushed with Task 8).
- [ ] **Step 2: Commit** "The बाज़ार views: strip, lines, sector cards".

### Task 8: The screen and the ways in

**Files:** Create `MarketActivity.kt`, `res/layout/activity_market.xml`, `res/layout/view_ob_switch.xml`,
`res/drawable/bg_switch_on.xml`, `res/values*/strings_market.xml`; Modify `AndroidManifest.xml`,
`activity_order_block.xml`, `OrderBlockActivity.kt`, `activity_main.xml`, `MainActivity.kt`.

- [ ] **Step 1:** Implement: `MarketActivity` (sensorLandscape; follow loop: prepare → loadSeries → minute refresh
  while open; header switch, LIVE bar, status/flow line; `EXTRA_FROM_BOARDS` decides whether "Bullish/Bearish"
  finishes or opens the boards); Order Block switch + strip (tap → बाज़ार); fourth chip `modeMarket`.
- [ ] **Step 2:** Push; CI `android` and `check` green.
- [ ] **Step 3: Commit** "बाज़ार: the landscape screen, the switch, the strip and the chip".

### Task 9: Guide, changelog, emulator

**Files:** `app/src/main/assets/guide/index.html`, `guide/img/market-view.jpg`, `guide/img/order-block-board.jpg`,
`app/src/main/assets/changelog.json`, temporary `.github/ob-anim.sh`/`ob-check.yml` changes.

- [ ] **Step 1:** Emulator run (temporary workflow): बाज़ार via the chip (landscape screenshot + recording), the boards
  with the strip, data used by the screen.
- [ ] **Step 2:** Guide part "बाज़ार" (where, every element, steps, example with real numbers, cautions incl. flow is
  an estimate), screenshots 360px JPEG, glossary and FAQ, contents list; changelog lines in the unreleased top entry.
- [ ] **Step 3:** `$H/run.sh '*GuideAssetTest*'` PASS; full suite PASS; commit.

### Task 10: Final review (self-review) and fix pass.
