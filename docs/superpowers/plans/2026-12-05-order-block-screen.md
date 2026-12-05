# Order Block Screen Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A third chip "Order Block" opens a dark terminal screen. It shows Bullish and Bearish boards of about 200 F&O shares, re-ranked every minute. Tapping a share opens its animated 5-minute order block chart.

**Architecture:**
- Pure, unit-tested Kotlin objects hold the logic: `FnoList`, `OrderBlockBoard` and `OrderBlockSetup`.
- `OrderBlockFeed` reads the data through `IntradayRepository`'s paced Yahoo requests.
- One new `OrderBlockActivity` with two `RecyclerView` boards, plus an `OrderBlockChartSheet` (a bottom sheet) that hosts the custom `OrderBlockChartView`.
- Every request and every animation runs only between `onStart` and `onStop`, and only in market hours.

**Tech Stack:** Kotlin, Android Views, Material components, coroutines (`repeatOnLifecycle`), `ValueAnimator`, `org.json`, JUnit4.

**Spec:** `docs/superpowers/specs/2026-12-05-order-block-screen-design.md`

## Global Constraints

- **No fake prices:** an animation never moves a price. A flash happens only when a real fetched price differs from the last one.
- **No copying their identity:** none of order-block.com's name or logo, sentences, images, videos or code. The chip and the title use the generic term "Order Block".
- **Requests only when seen:** only while the screen or sheet is started, and only while `MarketClock.isOpen(MarketClock.now())`. When the market is closed, the board is built once from the last session.
- **Yahoo 429:** a 429 pauses every request, through `IntradayRepository`'s existing `fetch` pacing.
- **F&O list:**
  - fetched once a day with a plain (non-browser) request, like `NseScanner`'s `EQUITY_L.csv`;
  - on any failure, `assets/fno.json` is used instead;
  - no NSE bot-check circumvention;
  - indices are left out.
- **Look:** always the dark terminal look, whatever the app theme. Numbers use `@font/jetbrains_mono`, headings `@font/space_grotesk` and Hindi text `@font/mukta`.
- **Board sizes:** `TOP = 20` per board, `HIGHLIGHT = 3` per board, `ONE_SIDED = 2.0`. Average move = `ScanResult.structure.atr14`.
- **Timings:**

  | What | Timing |
  |---|---|
  | Price and cell flash | 0.9 s |
  | Ring ping | 2.2 s loop |
  | Zone draw-in | 1.2 s, label fades in at 0.9 s |
  | Shimmer | about 4.2 s loop |
  | Dash march | one dash per 1.6 s |
  | Liquidity spark | about 3.5 s loop |
  | Board LIVE bar | 60 s |
  | Chart LIVE bar | 15 s |

- **Animator duration scale 0:** every animation is drawn in its end state.
- **CLAUDE.md:**
  - stamp the previous top changelog entry `1.2.155`, then add a new top entry with `"version": ""`, the IST date and Hindi lines;
  - add a guide part with 360px JPEG screenshots, शब्दकोश and आम सवाल entries, and a contents line;
  - `GuideAssetTest` must pass.
- **Commits:**
  - end each message with the attribution lines;
  - no model identifiers;
  - no force-push;
  - merge only on the user's "merge karo".

## Review Focus

1. **No saved scan, or an F&O share without `atr14`:** the screen says "पहले एक scan करें", or leaves that share out and counts it as missing. It never crashes or shows a strength of ∞. Test in Task 3.
2. **A minute where Yahoo answers only some shares (429, or a spark without a share):** those shares keep their last day values, and the board does not blank or drop them. Test in Task 4.
3. **9:15–9:25, with fewer than five 5-minute candles:** no swing points and no setup, so the chart shows the "no open block" note and nothing throws. Test in Task 5.
4. **Symbols with `&` or `-` (M&M, BAJAJ-AUTO) and CSV cells with spaces:** parsed and kept exactly. Test in Task 1. `LiveQuotes.sparkAddress` already escapes them.
5. **The screen left open across midnight, or opened the next day:** opening candles are keyed by the session date and never reused from another day. Test in Task 4.

---

### Task 0: Probe Yahoo and NSE from CI (temporary)

Confirms the two unknowns before code depends on them:
- Does spark's meta carry `regularMarketDayHigh` and `regularMarketDayLow`?
- What do the F&O CSV's address and columns look like?

**Files:**
- Create: `.github/workflows/ob-probe.yml` (on push of itself; `permissions: contents: write`)
- Create: `.github/ob-probe.sh`

- [ ] **Step 1:** The script writes `ob-probe/`:
  - `spark.json`: `v7/finance/spark?symbols=SBIN.NS,M%26M.NS,BAJAJ-AUTO.NS&range=1d&interval=1d`.
  - `chart-1d.json`: `v8/finance/chart/SBIN.NS?range=1d&interval=1d`.
  - `fo-*.txt`: HTTP status and first 15 lines for each of
    - `https://archives.nseindia.com/content/fo/fo_mktlots.csv`
    - `https://nsearchives.nseindia.com/content/fo/fo_mktlots.csv`

  Use plain `curl -sS -A "ShareScan/1.0 (Android)"`, with no browser headers.
- [ ] **Step 2:** Commit the findings from the workflow, the same way as the earlier check workflows: bot commit, then `git pull --rebase -X theirs`, then push.
- [ ] **Step 3:** Read the findings.
  - If spark has the two day fields, use them in Task 2. If not, Task 2 still adds the fields, and Task 4 falls back to the max/min of the prices seen.
  - If either NSE address answers 200 with symbols, use it in Task 1, and build `assets/fno.json` from its rows. If neither answers, write `fno.json` from the CSV fetched in a later CI run that does reach it.
- [ ] **Step 4:** Commit the workflow, the script and the findings, then push.

### Task 1: F&O list

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/FnoList.kt`
- Create: `app/src/main/assets/fno.json`, a JSON array of symbols such as `["AARTIIND", …]`
- Test: `app/src/test/java/com/rohit/share_scan/FnoListTest.kt`

**Interfaces:**
- Produces:
  - `object FnoList { fun parse(csv: String): List<String>; fun bundled(json: String): List<String>; fun symbols(context: Context, now: Long = System.currentTimeMillis()): Set<String> }`
  - `const val INDICES = setOf("NIFTY", "BANKNIFTY", "FINNIFTY", "MIDCPNIFTY", "NIFTYNXT50")`
  - `symbols` keeps the day's list in `filesDir/fno.txt`, together with its IST date. It is IO, called off the main thread.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun parsesTheUnderlyingColumnAndDropsIndicesAndHeaders() {
    val csv = "UNDERLYING                                        ,SYMBOL    ,DEC-26,JAN-27\n" +
        "Derivatives on Individual Securities,,,\n" +
        "NIFTY 50                                          ,NIFTY     ,75,75\n" +
        "MAHINDRA & MAHINDRA LTD                           ,M&M       ,350,350\n" +
        "BAJAJ AUTO LTD                                    ,BAJAJ-AUTO,75,75\n" +
        "STATE BANK OF INDIA                               ,SBIN      ,750,750\n"
    assertEquals(listOf("M&M", "BAJAJ-AUTO", "SBIN"), FnoList.parse(csv))
}
@Test fun bundledJsonReadsSymbols() = assertEquals(listOf("SBIN", "M&M"), FnoList.bundled("[\"SBIN\",\"M&M\"]"))
@Test fun emptyOrBrokenCsvGivesNothing() { assertEquals(emptyList<String>(), FnoList.parse("")); assertEquals(emptyList<String>(), FnoList.parse("<html>blocked</html>")) }
```

  Adjust the CSV fixture to Task 0's real header if it differs. Keep the `&` and `-` rows.

- [ ] **Step 2:** Run `cd $H && gradle -q test --tests '*FnoListTest*'`. Expected: it fails to compile.
- [ ] **Step 3:** Implement `parse` and `bundled`. `parse` finds the `SYMBOL` column by its header and trims each cell. It keeps only cells matching `^[A-Z0-9&-]+$` that are not in `INDICES`, and returns them distinct and in file order.
- [ ] **Step 4:** Implement `symbols(context, now)`:
  - Return the cached `fno.txt` when its date is today (IST).
  - Otherwise GET the Task 0 address with `User-Agent: ShareScan/1.0 (Android)` (15 s connect, 25 s read) and parse it.
  - With 100 or more symbols, cache the list and return it.
  - Otherwise return the cache, or `bundled(assets/fno.json)`.
- [ ] **Step 5:** Run the tests again. Expected: they pass.
- [ ] **Step 6:** Add `FnoList.kt` and `FnoListTest.kt` to the `$H` symlinks (`srcs/`, `tests/`). `symbols` uses `Context`, so put `parse` and `bundled` in a separate pure file, `FnoParse.kt`, if the harness cannot compile Android types. Commit.

### Task 2: Day high and low in live quotes

**Files:**
- Modify: `app/src/main/java/com/rohit/share_scan/LiveQuotes.kt`. Add two fields to `LiveQuote`, and read them in `quoteOf`.
- Test: `app/src/test/java/com/rohit/share_scan/LiveQuotesTest.kt`

**Interfaces:**
- Produces: `data class LiveQuote(val price: Double, val previousClose: Double, val at: Long, val dayHigh: Double? = null, val dayLow: Double? = null)`. Existing callers are unchanged.

- [ ] **Step 1: Failing test** `sparkCarriesTheDayRange`. A spark fixture whose meta has `"regularMarketDayHigh": 851.2, "regularMarketDayLow": 829.7` gives a `LiveQuote` with `dayHigh == 851.2` and `dayLow == 829.7`. A meta without them gives `null` for both.
- [ ] **Step 2:** Run it. Expected: FAIL.
- [ ] **Step 3:** In `quoteOf`, set `dayHigh = positive("regularMarketDayHigh")` and `dayLow = positive("regularMarketDayLow")`.
- [ ] **Step 4:** Run all of `LiveQuotesTest`. Expected: PASS. Commit.

### Task 3: Board ranking

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/OrderBlockBoard.kt` (Android-free)
- Test: `app/src/test/java/com/rohit/share_scan/OrderBlockBoardTest.kt`

**Interfaces:**
- Produces:

```kotlin
object OrderBlockBoard {
    const val TOP = 20; const val HIGHLIGHT = 3; const val ONE_SIDED = 2.0
    enum class Side { BULLISH, BEARISH, CHOPPY }
    data class Row(val symbol: String, val open: Double, val high: Double, val low: Double, val price: Double,
                   val previousClose: Double, val atr: Double?)
    data class Entry(val symbol: String, val side: Side, val strength: Double, val change: Double, val price: Double)
    data class Board(val bullish: List<Entry>, val bearish: List<Entry>, val choppy: Int, val missing: Int)
    fun side(open: Double, high: Double, low: Double, price: Double): Side
    fun strength(row: Row): Double   // 0.0 for CHOPPY or a missing/non-positive ATR
    fun rank(rows: List<Row>): Board
}
```

- `change` = `(price / previousClose − 1) × 100`.
- `missing` counts the rows whose `atr` is null or ≤ 0. Those rows appear on no board.

- [ ] **Step 1: Failing tests**

```kotlin
@Test fun oneSidedUpMoveIsBullishWithStrengthInAtrs() {
    // open 820, low 818 (2 below), high 845 (25 above), price 842.35, ATR 15 -> (842.35-820)/15
    val row = OrderBlockBoard.Row("SBIN", 820.0, 845.0, 818.0, 842.35, 819.06, 15.0)
    assertEquals(OrderBlockBoard.Side.BULLISH, OrderBlockBoard.side(820.0, 845.0, 818.0, 842.35))
    assertEquals(1.49, OrderBlockBoard.strength(row), 0.005)
}
@Test fun exactlyTwiceIsStillChoppy() = assertEquals(OrderBlockBoard.Side.CHOPPY, OrderBlockBoard.side(100.0, 104.0, 98.0, 103.0))
@Test fun upSideBigButPriceBelowOpenIsChoppy() = assertEquals(OrderBlockBoard.Side.CHOPPY, OrderBlockBoard.side(100.0, 110.0, 99.0, 99.5))
@Test fun downMoveIsBearish() = assertEquals(OrderBlockBoard.Side.BEARISH, OrderBlockBoard.side(100.0, 101.0, 90.0, 92.0))
@Test fun missingAtrIsCountedNotRanked() { val b = OrderBlockBoard.rank(listOf(OrderBlockBoard.Row("X", 100.0, 110.0, 99.0, 109.0, 100.0, null))); assertEquals(1, b.missing); assertTrue(b.bullish.isEmpty()) }
@Test fun boardsKeepTheTwentyStrongestInOrder() { /* 30 bullish rows with rising strength -> 20 entries, strongest first; choppy count right */ }
@Test fun priceAtOpenIsChoppy() = assertEquals(OrderBlockBoard.Side.CHOPPY, OrderBlockBoard.side(100.0, 100.0, 100.0, 100.0))
```

- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement `side`, `strength` and `rank`:
  - `up = high − open` and `down = open − low`.
  - `BULLISH` when `up > ONE_SIDED × down && price > open`; `BEARISH` is the mirror. Strength = `|price − open| / atr`.
  - `rank` sorts each side by strength, descending, then by symbol, and takes `TOP`.
- [ ] **Step 4:** Run. Expected: PASS. Commit.

### Task 4: Feed (opening candles and minute prices)

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/OrderBlockFeed.kt`
- Modify: `app/src/main/java/com/rohit/share_scan/IntradayRepository.kt`. Add `fun day(stock: ScanResult, isStopped: () -> Boolean = { false }): IntradayPlan.Candle?`: it fetches `chart/$ticker?range=1d&interval=1d` through `fetch`, takes the last candle of `candles(json)`, and keeps it 60 s.
- Test: `app/src/test/java/com/rohit/share_scan/OrderBlockFeedTest.kt`. Tests the pure merge only.

**Interfaces:**
- Consumes:
  - `OrderBlockBoard.Row`
  - `LiveQuote.dayHigh` and `LiveQuote.dayLow` (Task 2)
  - `FnoList.symbols` (Task 1)
  - `IntradayRepository.quotes(stocks, maxAgeMs)`
  - `ScanEngine.loaded(context)`
- Produces:
  - `class OrderBlockFeed(private val context: Context)` with:
    - `suspend fun load(progress: (done: Int, total: Int) -> Unit): State` (IO; opening candles once per session date)
    - `suspend fun refresh(): State` (one spark round)
  - `sealed interface State { object NoScan : State; data class Ready(val board: OrderBlockBoard.Board, val asOf: Long, val total: Int, val stocks: Map<String, ScanResult>) : State }`
  - `object OrderBlockMerge { fun row(stock: ScanResult, opening: IntradayPlan.Candle, quote: LiveQuote?, seen: DayRange?): OrderBlockBoard.Row`, `data class DayRange(val high: Double, val low: Double, val date: java.time.LocalDate) }`

- [ ] **Step 1: Failing tests** in `OrderBlockFeedTest`:
  - `quoteDayRangeWidensTheOpeningCandle`: a quote with `dayHigh` above the candle's high gives `row.high` = `dayHigh`.
  - `noQuoteKeepsTheOpeningCandle` (Review Focus 2): a `null` quote gives the candle's close as price and its high/low.
  - `pricesSeenWidenTheRangeWhenSparkHasNone`: `seen.high` above both is used.
  - `aRangeFromAnotherDayIsIgnored` (Review Focus 5): `seen.date` ≠ the candle's IST date is ignored.
  - `previousCloseComesFromTheQuoteElseTheScan`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement `OrderBlockMerge.row`:
  - high = max(candle.high, quote?.dayHigh, quote?.price, seen?.high on the same date)
  - low = the mirror, with min
  - price = quote?.price ?: candle.close
  - previousClose = quote?.previousClose ?: the stock's previous close from the scan
  - atr = `stock.structure?.atr14`
- [ ] **Step 4:** Implement `OrderBlockFeed`:
  - `stocks()` = the saved scan's NSE results whose symbol is in `FnoList.symbols`. With no saved scan, return `NoScan`.
  - Opening candles go in an in-memory map keyed by symbol, plus the session `LocalDate`. The map clears when the date changes.
  - `load` reads the missing candles one by one through `IntradayRepository.day`, reporting progress.
  - `refresh` calls `IntradayRepository.quotes(stocks, maxAgeMs = 50_000L)`, updates each symbol's `DayRange` from the price, then merges and ranks.
- [ ] **Step 5:** Run the tests. Expected: PASS. Commit.

### Task 5: Setup on 5-minute candles

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/OrderBlockSetup.kt` (Android-free)
- Test: `app/src/test/java/com/rohit/share_scan/OrderBlockSetupTest.kt`

**Interfaces:**
- Consumes: `SmartMoney.orderBlocks(candles, lookback, push)`, `SmartMoney.Zone`, `IntradayPlan.Candle`.
- Produces:

```kotlin
object OrderBlockSetup {
    const val SWING = 2; const val STOP_BUFFER = 0.1   // stop beyond the zone by 10% of its height
    data class Setup(val zone: SmartMoney.Zone, val resistance: Double?, val support: Double?, val liquidity: Double?,
                     val entry: Double, val stop: Double, val target: Double?, val rewardRisk: Double?,
                     val earlier: List<SmartMoney.Zone>)
    fun fiveMinute(minutes: List<IntradayPlan.Candle>): List<IntradayPlan.Candle>   // buckets of 300 s from 9:15 IST
    fun swingHighs(c: List<IntradayPlan.Candle>): List<Double>; fun swingLows(c: List<IntradayPlan.Candle>): List<Double>
    fun setup(candles: List<IntradayPlan.Candle>, price: Double, bullish: Boolean): Setup?
}
```

- [ ] **Step 1: Failing tests:**
  - `fiveMinuteJoinsMinutesFromTheOpen`: ten 1-minute candles from 9:15 IST give two candles. Each has the first open, max high, min low, last close and summed volume, and is stamped 9:15 and 9:20.
  - `swingsNeedTwoCandlesEachSide`: swings are found exactly as in a hand-built series.
  - `bullishSetupPicksTheFreshestOpenBlockBelowPrice`, on a hand-built 12-candle series:
    - zone 836.20–838.40, entry 838.40, stop 836.20 − 0.22 = 835.98;
    - resistance = the swing high 848.60, support = the swing low 832.90, liquidity = the next swing low 829.70;
    - rewardRisk = (848.60 − 838.40) / (838.40 − 835.98), within 0.01.
  - `bearishSetupMirrors`.
  - `tooFewCandlesGiveNoSetup` (Review Focus 3): four 5-minute candles give `null` and no exception.
  - `noOpenBlockGivesNull`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. Rules:
  - Use `SmartMoney.orderBlocks(candles, lookback = candles.size)`.
  - For bullish, pick the last open `BULLISH_OB` whose `high ≤ price`. `earlier` holds the other blocks of the day.
  - Resistance = the lowest swing high above `price`, else the day's high when it is above price.
  - Support = the highest swing low below `zone.low`.
  - Liquidity = the highest swing low below support, else the day's low when it is below support.
  - Bearish mirrors all of this.
  - `target = resistance`, and `rewardRisk` is null without a target.
- [ ] **Step 4:** Run. Expected: PASS. Commit.

### Task 6: Animated chart view

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/OrderBlockChartView.kt`
- Create: `app/src/main/res/values/colors_terminal.xml`: `terminal_bg #0A0F14`, `terminal_card #111821`, `terminal_line #1E2A36`, `terminal_bull #2BD67B`, `terminal_bear #FF4D5E`, `terminal_teal #2EC4B6`, `terminal_amber #FFB020`, `terminal_text #E6EDF3`, `terminal_muted #7D8B99`. These are app-chosen values.
- Test: none (drawing). Checked on the emulator in Task 10.

**Interfaces:**
- Consumes: `OrderBlockSetup.Setup`, `IntradayPlan.Candle`.
- Produces: `class OrderBlockChartView(context, attrs) : View` with:
  - `fun setData(candles: List<IntradayPlan.Candle>, setup: OrderBlockSetup.Setup?, bullish: Boolean, price: Double)`
  - `fun setPrice(price: Double)`: moves the dot, the now-line and the forming candle only.
  - `fun setRunning(running: Boolean)`: starts or stops the looping animators.
  - `fun replayIntro()`: zone draw-in and label fade.

- [ ] **Step 1: Implement drawing:**
  - grid;
  - candles in bull/bear colours;
  - price labels on the left and time labels at the bottom (mono);
  - resistance and support as thin dashed lines with labels;
  - the zone as a filled band from the block's candle to the right edge, with a label;
  - earlier blocks as faint boxes without labels;
  - liquidity as an amber dashed line with a label;
  - the dot at the last price, with a dotted line to the right edge.
- [ ] **Step 2: Implement animations** with the Global Constraints timings:
  - **Ring ping:** scale 1→1.5, alpha 1→0.
  - **Zone draw-in:** clip width 0→1. The label alpha starts at 0.9 s.
  - **Shimmer:** a `LinearGradient` band translating across the zone.
  - **Dash march:** `DashPathEffect` phase.
  - **Spark:** a dot moving along the liquidity line.
  - All are driven by one `ValueAnimator` time source, calling `postInvalidateOnAnimation()`.
  - Paths and labels are rebuilt only in `setData`, `setPrice` and `onSizeChanged`.
  - `ValueAnimator.areAnimatorsEnabled() == false` gives the end state with no loops.
- [ ] **Step 3:** Build: `./gradlew :app:compileDebugKotlin` runs in CI (Task 10). Locally, run `gradle -q test` in `$H` to keep the pure tests green. Commit.

### Task 7: The screen, the boards and the chip

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/OrderBlockActivity.kt`
- Create: `app/src/main/java/com/rohit/share_scan/OrderBlockBoardAdapter.kt`
- Create: `app/src/main/java/com/rohit/share_scan/LiveBarView.kt`: the thin bar that fills over `periodMs`, with `restart(periodMs: Long)` and `stop()`, and the pinging dot.
- Create: `app/src/main/res/layout/activity_order_block.xml`
- Create: `app/src/main/res/layout/item_order_block_row.xml`
- Modify: `AndroidManifest.xml` (the activity, with theme `Theme.ShareScan.Terminal`)
- Modify: `res/values/themes.xml`, adding `Theme.ShareScan.Terminal`: dark, with status and navigation bars in `terminal_bg`.
- Modify: `activity_main.xml`, adding chip `modeOrderBlock` after `modeSupport`, with `android:checkable="false"` and icon `ic_order_block`.
- Create: `res/drawable/ic_order_block.xml`, an app-drawn icon: a band with two candles.
- Modify: `MainActivity.kt:1074-1075`, adding `ui.modeOrderBlock.setOnClickListener { startActivity(Intent(this, OrderBlockActivity::class.java)) }`.
- Create: strings in `res/values/strings_orderblock.xml`, `values-hi` and `values-en`.

**Interfaces:**
- Consumes: `OrderBlockFeed`, `OrderBlockBoard`, `LiveBarView`, `OrderBlockChartSheet.show(activity, stock, entry)` (Task 8); the activity keeps `stocks: Map<String, ScanResult>` from the feed to find `stock`.
- Produces: `OrderBlockBoardAdapter(onTap: (OrderBlockBoard.Entry) -> Unit) : ListAdapter<OrderBlockBoard.Entry, …>`. Items are diffed by symbol; a price change is sent as the payload `PRICE_UP` or `PRICE_DOWN`.

- [ ] **Step 1: Layout:**
  - header: back arrow, "Order Block · F&O";
  - LIVE row: `LiveBarView`, the time, and the status text (progress, "बाज़ार बंद · आख़िरी session 4 Dec", or "पहले एक scan करें");
  - two side-by-side `RecyclerView`s, each under a "↗ Bullish" or "↘ Bearish" heading;
  - footer: "Choppy: N · F&O: total में से shown, ATR नहीं: missing".
- [ ] **Step 2: Row:** a rank (01…20), the symbol, the change % (mono, bull or bear), and a strength bar whose width is `strength / board max`.
  - The top `HIGHLIGHT` rows get a glowing border, and row 1's glow pulses.
  - On a payload, the cell flashes in bull or bear colour for 0.9 s and the bar animates to its new width.
  - On first bind, rows rise in with an 40 ms × position stagger, and the bars grow from 0.
  - A glint runs along each bar every 3.6 s, staggered by position.
- [ ] **Step 3: Activity loop** in `repeatOnLifecycle(STARTED)`:
  - `feed.load(progress)` once.
  - Then, while `MarketClock.isOpen`: `feed.refresh()`, submit both lists, `liveBar.restart(60_000)`, wait 60 s.
  - When the market is closed: one `refresh` and a static state, with the bar hidden.
  - Animations run only while started.
- [ ] **Step 4: Chip:** a tap opens the screen. The Breakout/Support selection is unchanged.
- [ ] **Step 5:** Run the pure tests (`gradle -q test` in `$H`). Commit, push, and confirm the `android` CI job compiles.

### Task 8: Chart sheet

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/OrderBlockChartSheet.kt`
- Create: `app/src/main/res/layout/sheet_order_block_chart.xml`

**Interfaces:**
- Consumes:
  - `IntradayRepository.session(stock, 15_000L)`
  - `OrderBlockSetup.fiveMinute` and `OrderBlockSetup.setup`
  - `OrderBlockChartView`
  - `LiveBarView`
- Produces: `object OrderBlockChartSheet { fun show(activity: AppCompatActivity, stock: ScanResult, entry: OrderBlockBoard.Entry) }`

- [ ] **Step 1: Sheet layout** (dark, almost full height):
  - "SBIN 842.35 +2.84%" in mono, with a chip "#1 Bullish";
  - the LIVE row with `LiveBarView` (15 s);
  - the chart, about 300dp high;
  - an Entry / Stop / Target / R:R row in mono;
  - the note "यह सलाह नहीं, सिर्फ़ chart का हिसाब है";
  - the "no open block" text when `setup == null`.
- [ ] **Step 2: Loop**, while the sheet is shown and the activity started:
  - read the session every 15 s in market hours, or once when the market is closed;
  - compute `fiveMinute` and `setup`, then call `setData` once and `setPrice` on later reads;
  - when the price changes, flash the header price for 0.9 s in bull (up) or bear (down);
  - `liveBar.restart(15_000)`;
  - on dismiss, cancel the job and call `chart.setRunning(false)`.
- [ ] **Step 3:** Commit and push. CI `android` is green.

### Task 9: Changelog and guide

**Files:**
- Modify: `app/src/main/assets/changelog.json`. Stamp the top `""` entry as `1.2.155`, then add a new top entry for today's IST date with Hindi lines: the Order Block screen, the boards, the chart and its four animations.
- Modify: `app/src/main/assets/guide/index.html`. Add a new part "Order Block screen", with:
  - where it is: the third chip;
  - each number on the board;
  - the strength with a worked example: open 820, high 845, low 818, price 842.35, ATR 15, so strength 1.49 and Bullish;
  - what Choppy means;
  - each chart line and the four animations;
  - Entry/Stop/Target/R:R with the example's numbers;
  - the caution: an estimate, not advice; F&O risk; Yahoo prices can lag; data use measured in Task 10.

  Also add the शब्दकोश words Order block, Liquidity, Choppy, ताक़त (strength), R:R and F&O; add FAQs (why a share is missing; why there is a 20–40 s wait the first time; why nothing moves on a holiday); and add the contents link.
- Create: `app/src/main/assets/guide/img/order-block-board.jpg` and `order-block-chart.jpg` (360px wide JPEG), from Task 10's screenshots.
- Test: `GuideAssetTest` (existing).

- [ ] **Step 1:** Write the changelog entry and the guide part. Use placeholders only for the two image files until Task 10 produces them.
- [ ] **Step 2:** Add the images. Run `GuideAssetTest` in CI (`check`). Expected: PASS.
- [ ] **Step 3:** Commit.

### Task 10: Emulator check (temporary, removed before merge)

**Files:**
- Create: `.github/workflows/ob-check.yml`
- Create: `.github/ob-check.sh`, using the pattern of the earlier reorder check:
  - API 34 emulator;
  - `settings put global auto_time 0`, then the clock set to Fri 4 Dec 2026 11:00 IST (market open);
  - `HangWatch` and frames helpers.

- [ ] **Step 1: Script:**
  1. Install the debug APK and run one scan (needed for ATR).
  2. Tap the "Order Block" chip.
  3. Wait for the board, logging the progress text.
  4. Take a screenshot of the board.
  5. Wait 65 s, then take a second screenshot.
  6. Tap the first Bullish row and take a screenshot of the chart.
  7. `adb shell screenrecord --time-limit 10` of the chart.
  8. Record the hang note, the most frames skipped, and any "isn't responding".
  9. Record the data used: `dumpsys netstats` for the app uid, before and after 5 minutes on the board.

  Findings go to `ob-check/`, committed by the bot.
- [ ] **Step 2:** Push, wait for the run, and read the findings.
  - On a Saturday, Yahoo's prices do not change, so there is no flash. Say so to the user.
  - Repeat the recording on the next market day (Mon 7 Dec, 10:00–15:00 IST) to show a real flash.
- [ ] **Step 3:** Crop the board and chart screenshots to 360px JPEG for Task 9, and send the user the screenshots and the recording.
- [ ] **Step 4:** Before merge, on "merge karo": remove `ob-probe*`, `ob-check*` and the findings folders, push, wait for green, mark ready, squash merge, report the release, unsubscribe and cancel the check-ins.
