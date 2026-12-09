# Live Bid/Ask for the opened share Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Show the opened share's live best bid/ask, total buy/sell quantity and 5-level depth from the user's own Angel One feed, in the detail sheet and the Order Block chart sheet, for NSE and BSE shares.

**Architecture:** `AngelPacket` parses the full SNAP_QUOTE book into `MarketDepth`; `AngelTokenBook` learns BSE tokens and returns an `AngelInstrument` (exchange + token); `AngelFeed` subscribes that instrument; `AngelWatch` runs the feed for one sheet's share while the screen is started and the market open; `BidAskView` draws the strip and depth from pure `BidAskFormat` helpers.

**Tech Stack:** Kotlin, Android Views, OkHttp WebSocket, JUnit (JVM harness), Python 3 (token builder, unittest).

**Spec:** `docs/superpowers/specs/2026-12-09-angel-bid-ask-design.md`

## Global Constraints

- No Angel One key, client ID, PIN or TOTP secret in the repository, CI or chat; no logins from CI.
- Exchange types: NSE_CM = 1, BSE_CM = 3; mode SNAP_QUOTE = 3.
- SNAP_QUOTE offsets: total buy qty double @75, total sell qty double @83, levels from 147, 10 × 20 bytes (flag short @0, qty long @+2, price long @+10 paise, orders short @+18).
- One WebSocket in the app; the feed closes on sheet close, activity stop, and at 15:30 (`MarketClock.CLOSE`).
- No-keys line: "Menu → Angel One में keys जोड़ें तो live Bid/Ask" (Hindi default; values-en English).
- Every user-visible change: changelog entry (version "", 2026-12-09, previous top entry → latest release) and guide update with a 360px JPEG.

## Review Focus

- A book with one side empty (pre-open, circuit) shows "—" for the missing side and a bar from the side present, no crash.
- Total buy and sell both 0 → no bar fill, no divide by zero.
- A BSE share whose scrip code is not in the list falls back to its symbol; a share in neither shows the "not in list" line.
- The Order Flow footprint is not redrawn (no view rebuild) while another tab shows.
- Re-opening a sheet after another sheet's feed took over ("ELSEWHERE") restarts cleanly.

---

### Task 1: Full depth in AngelPacket

**Files:** Modify `app/src/main/java/com/rohit/share_scan/AngelPacket.kt`; Test `app/src/test/java/com/rohit/share_scan/AngelPacketTest.kt`

**Interfaces — Produces:**
- `internal data class DepthLevel(val price: BigDecimal, val quantity: Long, val orders: Int)`
- `internal data class MarketDepth(val bids: List<DepthLevel>, val asks: List<DepthLevel>, val totalBuy: Long, val totalSell: Long)` — bids by price high→low, asks low→high, empty levels dropped.
- `AngelTick` gains `exchange: Int` and `depth: MarketDepth?` (SNAP_QUOTE only); `bestBid`/`bestAsk` stay, taken from the depth.
- `AngelPacket.BSE_CM = 3`; `subscribe(token: String, exchange: Int, correlationId: String): String`.

- [ ] Tests: `snapQuoteCarriesFiveLevelsEachSide` (prices, quantities, orders in order), `snapQuoteCarriesTheDayTotals` (1000.0/900.0 → 1000/900), `oneSidedBookKeepsTheOtherSideEmpty`, `theExchangeComesFromTheSecondByte`, `subscribeNamesTheExchange` (exchangeType 3 for BSE).
- [ ] Watch them fail, implement, watch them and the rest of AngelPacketTest pass. Commit.

### Task 2: BSE tokens

**Files:** Modify `build_angel_tokens.py`, `.github/workflows/angel-tokens.yml`, `AngelTokenBook.kt`; Create `tests/test_build_angel_tokens.py`; Test `AngelTokenBookTest.kt`

**Interfaces — Produces:** `internal data class AngelInstrument(val exchange: Int, val token: String)`; `AngelTokenBook(updated, tokens, bse: Map<String,String> = emptyMap())`; `fun instrument(bse: Boolean, symbol: String, code: String = ""): AngelInstrument?` — NSE → `tokens[symbol]` on NSE_CM; BSE → `code` when the BSE map holds it as a token, else `bse[symbol]`, on BSE_CM.

- [ ] Kotlin tests: `bseShareIsFoundByItsScripCode`, `bseShareFallsBackToItsSymbol`, `nseShareUsesTheCashMarket`, `aBookWithoutBseStillParses`.
- [ ] Python tests: `bse_tokens` keeps `exch_seg == "BSE"` rows with a six-digit token starting with 5, one per symbol; ignores debt (9xxxxx) and other segments; `main` keeps the previous file's `"bse"` map when fewer than 1,000 are found.
- [ ] The workflow runs the Python tests before building. Commit (the push regenerates the asset on the branch; check the workflow log for the BSE count).

### Task 3: Feed by instrument, shared watcher

**Files:** Modify `AngelFeed.kt`; Create `AngelWatch.kt`

**Interfaces — Produces:** `AngelFeed.run(context, instrument: AngelInstrument, onState, onTick)` (ticks filtered by exchange and token); `AngelWatch.start(activity: AppCompatActivity, stock: ScanResult, listener: AngelWatch.Listener): Job?` (null without keys) with `Listener { onNoToken(); onClosed(); onState(state: AngelFeed.State); onTick(tick: AngelTick) }`. Runs under `repeatOnLifecycle(STARTED)`, only in market hours, until 15:30.

- [ ] Android-only glue (no JVM test); verified by compiling and by Task 5's emulator run.

### Task 4: Strip text and the view

**Files:** Create `BidAskFormat.kt` (pure), `BidAskView.kt`; Test `BidAskFormatTest.kt`; strings in `values/`, `values-hi/`, `values-en/strings_angel.xml`.

**Interfaces — Produces:** `BidAskFormat.grouped(value: Long): String` (Indian: 185000 → "1,85,000"); `BidAskFormat.price(p: BigDecimal?): String` ("812.30", "—"); `BidAskFormat.buyShare(totalBuy, totalSell): Float?` (null when both 0); `BidAskFormat.levelShare(qty, max): Float`. `BidAskView.setPalette(text, muted, bull, bear)`, `showMessage(text)`, `showDepth(depth: MarketDepth?, live: Boolean)`, tap toggles `expanded`.

- [ ] Tests: `groupsTheIndianWay` (0, 999, 1000 → "1,000", 185000, 12345678 → "1,23,45,678"), `missingPriceIsADash`, `noTotalsGiveNoShare`, `buyShareIsBuyOverBoth`.
- [ ] Implement, pass, commit.

### Task 5: Wire both sheets

**Files:** Modify `StockDetailSheet.kt`, `sheet_stock_detail.xml`, `OrderBlockChartSheet.kt`, `sheet_order_block_chart.xml`.

- [ ] Detail: strip under the header; the feed starts when the sheet opens (any tab, NSE/SME/BSE) via `AngelWatch`; ticks feed the strip and, for NSE, the footprint; the Order Flow chart redraws only while its tab shows; the no-keys line otherwise.
- [ ] Chart sheet: strip above the chart; feed while the sheet is open.
- [ ] `assembleDebug` compiles; full JVM suite green. Commit.

### Task 6: Guide, changelog, screenshots

- [ ] Guide: Angel One part rewritten for Bid/Ask (where, strip, tap for depth, example numbers, cautions), शब्दकोश (Bid, Ask, Market depth, कुल ख़रीद/बिक्री), आम सवाल; new 360px JPEG `assets/guide/img/bid-ask.jpg`.
- [ ] Changelog entry; previous top entry → "1.2.159".
- [ ] Emulator shots (temporary workflow): the detail sheet with the no-keys line, and the strip with a sample book drawn by a temporary instrumentation test that renders `BidAskView` to a PNG (nothing demo-only ships in the app). `GuideAssetTest` passes.
