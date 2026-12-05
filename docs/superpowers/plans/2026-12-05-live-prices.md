# Live भाव और आज का chart — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** बाज़ार के समय app screen पर हो तो दिख रहे cards, watchlist और खुले शेयर का भाव Yahoo से अपने-आप ताज़ा हो, और detail में "आज" का chart चले।

**Architecture:** एक Android-free `LiveQuotes` (Yahoo के जवाब से भाव पढ़ना, list पर live भाव चढ़ाना, ताज़गी), `IntradayRepository` में दो नए fetch, `ScanUiState.quotes` नाम का अलग map जिसे filter/sort/memo नहीं देखते, MainActivity और StockDetailSheet में `repeatOnLifecycle(STARTED)` के अंदर loops।

**Tech Stack:** Kotlin, Android views + ViewBinding, coroutines, org.json, JUnit4.

**Spec:** `docs/superpowers/specs/2026-12-05-live-prices-design.md`

## Global Constraints

- सिर्फ़ `MarketClock.isOpen(MarketClock.now())` होने पर और Activity `STARTED` होने पर कोई live request; background में शून्य।
- List: हर `LIST_MS = 30_000L`, ज़्यादा से ज़्यादा `MAX_SYMBOLS = 30` (दिख रहे cards पहले, फिर watchlist); scan चल रहा हो (`state.phase` LOADING/SCANNING) तो list की बारी छोड़ें।
- Detail: हर `DETAIL_MS = 15_000L`; Order Flow tab खुला हो तो उसका estimate हर `FLOW_MS = 60_000L`।
- भाव `FRESH_MS = 120_000L` से पुराना हो तो LIVE न दिखे और list पर न चढ़े।
- Live भाव से list का क्रम, filter, score, tier कभी न बदले; सिर्फ़ `price`, `change1d`, `live`।
- Yahoo requests `IntradayRepository` के मौजूदा `RateGate` और 429-pause से; main thread पर कोई network या JSON।
- हर नई string तीनों में: `values` (Hinglish), `values-hi`, `values-en`।
- CLAUDE.md: changelog entry (पिछली top entry पर जारी version), guide का नया हिस्सा + 360px JPEG screenshot, शब्दकोश, आम सवाल, contents।

## Review Focus

1. Yahoo का जवाब जिसमें `regularMarketPrice` या पिछला बंद न हो (नया listing, suspended शेयर) → उस शेयर का live भाव न चढ़े, पुराना भाव रहे। (Task 1 test)
2. Internet कटने पर पुराना live भाव "LIVE" के साथ अटका न रहे → 2 मिनट बाद scan वाला भाव और LIVE हटे। (Task 1 test)
3. Live भाव आने पर list scroll के बीच ऊपर न कूदे और sort by "आज का बदलाव" में cards की जगह न बदले। (Task 3 test)
4. Detail sheet बंद करने के बाद भी loop चलता रहे (requests और leak) → dismiss पर job रद्द। (Task 4 step)
5. Watchlist के 30 से ज़्यादा शेयर → सिर्फ़ 30, दिख रहे cards पहले। (Task 1 test)

---

### Task 1: `LiveQuotes` — Yahoo जवाब से भाव, list पर चढ़ाना, ताज़गी

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/LiveQuotes.kt`
- Test: `app/src/test/java/com/rohit/share_scan/LiveQuotesTest.kt`

**Interfaces:**
- Produces:
  - `data class LiveQuote(val price: Double, val previousClose: Double, val at: Long)` — `at` epoch millis (Yahoo `regularMarketTime` × 1000); `val change: Double` = `(price / previousClose - 1) * 100`.
  - `object LiveQuotes`: `const val FRESH_MS = 120_000L`, `const val MAX_SYMBOLS = 30`;
    `fun parse(json: String): LiveQuote?` (chart → result[0] → meta: `regularMarketPrice`, `chartPreviousClose` नहीं तो `previousClose`, `regularMarketTime`; कोई भी न हो या ≤ 0 तो null);
    `fun isFresh(quote: LiveQuote, now: Long): Boolean` (`now - quote.at < FRESH_MS`);
    `fun applyTo(stock: ScanResult, quote: LiveQuote?, now: Long): ScanResult` (ताज़ा हो तो `copy(price, change1d = quote.change, live = true)`, वरना वही object);
    `fun overlay(rows: List<RankedStock>, quotes: Map<String, LiveQuote>, now: Long): List<RankedStock>` (क्रम वही; जिन rows का भाव बदला सिर्फ़ उनकी नई copy, बाकी वही objects; कोई नहीं बदला तो वही list);
    `fun pick(visible: List<String>, watchlist: Collection<String>): List<String>` (क्रम: visible फिर watchlist, दोहराव नहीं, `MAX_SYMBOLS` तक)।

- [ ] **Step 1: Failing tests** — `LiveQuotesTest`:
  - `readsPriceCloseAndTimeFromYahoosMeta`: meta `{"regularMarketPrice":2510.5,"chartPreviousClose":2480.0,"regularMarketTime":1796443200}` → `LiveQuote(2510.5, 2480.0, 1_796_443_200_000)`, `change` ≈ 1.2298 (delta 1e-3)।
  - `aMissingPriceOrCloseGivesNothing`: बिना `regularMarketPrice`, बिना दोनों close, और `{"chart":{"result":null}}` → null।
  - `anOldQuoteIsNotLive`: `isFresh` at now−119_999 → true, now−120_000 → false; `applyTo` पुराने quote पर वही object (`assertSame`)।
  - `theOverlayKeepsTheOrderAndOnlyCopiesChangedRows`: तीन rows A,B,C; quote सिर्फ़ B का → symbols क्रम A,B,C; `result[0] === rows[0]`, `result[2] === rows[2]`; `result[1].stock.price == quote.price`, `live == true`; कोई quote नहीं → `assertSame(rows, result)`।
  - `pickTakesTheVisibleCardsFirstAndAtMostThirty`: visible 25 + watchlist 20 (5 दोहराए) → size 30, पहले 25 = visible।
- [ ] **Step 2: Run, expect FAIL** — `gradle :app:testDebugUnitTest --tests 'com.rohit.share_scan.LiveQuotesTest'` (या scratch JVM harness) → unresolved `LiveQuotes`।
- [ ] **Step 3: Implement `LiveQuotes.kt`** as in Interfaces (org.json; `optDouble` NaN को missing मानें)।
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** — `Live quotes: read Yahoo's price, overlay it on the list`.

### Task 2: `IntradayRepository` — भाव और आज की session एक request में

**Files:**
- Modify: `app/src/main/java/com/rohit/share_scan/IntradayRepository.kt` (`minutes` के पास)
- Test: `app/src/test/java/com/rohit/share_scan/LiveQuotesTest.kt` (parse का session वाला test)

**Interfaces:**
- Consumes: `LiveQuotes.parse`, `IntradayRepository.candles(json)`।
- Produces:
  - `class Session(val quote: LiveQuote?, val candles: List<IntradayPlan.Candle>)`
  - `fun session(stock: ScanResult, maxAgeMs: Long = MINUTES_FRESH_MS, now: Long = System.currentTimeMillis()): Session?` — `range=1d&interval=1m`, `keptMinutes` की जगह `keptSessions` cache; `minutes(stock)` अब `session(stock)?.candles` लौटाए।
  - `fun quote(stock: ScanResult, maxAgeMs: Long = 10_000L, now: Long = System.currentTimeMillis()): LiveQuote?` — `range=1d&interval=1d` (छोटा जवाब), अलग cache।
  - दोनों में मौजूदा `yahoo.acquire`, 429 → `yahoo.pause(RATE_LIMIT_PAUSE_MS)`, एक दोबारा कोशिश।

- [ ] **Step 1: Failing test** `aMinuteChartGivesItsQuoteAndCandles`: Yahoo जैसा JSON (meta + दो candles) → `LiveQuotes.parse` quote देता है और `IntradayRepository.candles` 2 candles (पहले से internal; test पक्का करता है कि एक ही body दोनों दे)।
- [ ] **Step 2: Run, expect FAIL**, फिर `session`/`quote` लिखें, **Step 3: PASS**।
- [ ] **Step 4:** `grep -n "IntradayRepository.minutes" -r app/src/main` — Order Flow (`StockDetailSheet.loadFlow`) का call वैसा ही चले।
- [ ] **Step 5: Commit** — `Intraday repository: a session's quote and minutes in one request`.

### Task 3: List और watchlist पर live भाव

**Files:**
- Modify: `ScanUiState.kt` (field `val quotes: Map<String, LiveQuote> = emptyMap()`, `ListRows` की inputs में **नहीं**)
- Modify: `ScanViewModel.kt` (`fun putQuotes(fresh: Map<String, LiveQuote>)`: मौजूदा map में merge, `state.update`)
- Modify: `MainActivity.kt` (`repeatOnLifecycle(STARTED)` block में दूसरा `launch` loop; `renderResults`; `renderMarket`)
- Test: `app/src/test/java/com/rohit/share_scan/WatchlistSearchTest.kt`

**Interfaces:**
- Consumes: `LiveQuotes.pick/overlay/isFresh`, `IntradayRepository.quote`।
- Produces: `ScanUiState.quotes`; `ScanViewModel.putQuotes`।

- [ ] **Step 1: Failing test** `liveQuotesDoNotReorderOrRebuildTheList`: results sorted by change; `state.copy(quotes = mapOf(sym to quote))` → `sortedResults` वही object (`assertSame`) और symbols का क्रम वही, भले quote उस शेयर का change सबसे ऊपर कर देता।
- [ ] **Step 2: Run FAIL → add field → PASS.**
- [ ] **Step 3: Loop** (MainActivity, existing `repeatOnLifecycle` में): हर `LIST_MS`: market open, scan नहीं चल रहा, results हैं → visible symbols = `layoutManager.findFirstVisibleItemPosition()..findLastVisibleItemPosition()` के `adapter.currentList`, watchlist = `state.watchlist`; `LiveQuotes.pick`; `withContext(IO)` में हर symbol का `IntradayRepository.quote(row)` (row `state.results + state.watchExtras` से); non-null को `scan.putQuotes`।
- [ ] **Step 4: Render**: `renderResults` में `adapter.submitList(LiveQuotes.overlay(shown, state.quotes, now))`; quotes बदले पर (`state.quotes !== shownQuotes`) बिना reorder के भी submit, बिना `scrollToPosition`/layout animation। `renderMarket`: open हो और कोई ताज़ा quote हो तो `hero_live` में सबसे नए quote का `clockTime(at)`।
- [ ] **Step 5: Commit** — `Live prices on the list and the watchlist while the app is on screen`.

### Task 4: Detail — live भाव, "आज / 3 महीने" chart, Order Flow हर मिनट

**Files:**
- Modify: `app/src/main/res/layout/sheet_stock_detail.xml` (chart heading के नीचे `ChipGroup` `@+id/detailChartRange`, singleSelection, दो `chip_choice`)
- Modify: `StockDetailSheet.kt` (`bindHeader` से भाव वाला हिस्सा `bindPrice(quote: LiveQuote?)` में; `bindChart` में range; `show()` में loop; dismiss पर cancel)
- Modify strings ×3: `strings_live.xml` — `detail_chart_today` (आज / आज / Today), `detail_chart_months` (3 महीने / 3 महीने / 3 months), `detail_live_at` ("%1$s · LIVE %2$s" / "%1$s · लाइव %2$s" / "%1$s · LIVE %2$s"), `detail_chart_previous_close` ("पिछला बंद %1$s" / "पिछला बंद %1$s" / "Prev close %1$s"), `detail_chart_today_period` ("आज %1$s" / "आज %1$s" / "Today %1$s")

**Interfaces:**
- Consumes: `IntradayRepository.session(stock, maxAgeMs = DETAIL_MS)`, `LiveQuotes.applyTo/isFresh`, `PriceChartView.setData(closes, levels, color)`।
- Produces: कुछ नहीं (UI)।

- [ ] **Step 1:** chips: market open → "आज" चुना, वरना "3 महीने"; "3 महीने" = मौजूदा `bindChart`; "आज" = session candles के closes, एक `Level(previousClose, detail_chart_previous_close, R.color.neutral)`, रंग `bull/bear` आज के बदलाव से, `detailChartPeriod` = `detail_chart_today_period` + signed change; candles 2 से कम हों तो "3 महीने" पर लौटें।
- [ ] **Step 2:** loop: `val liveJob = activity.lifecycleScope.launch { activity.repeatOnLifecycle(STARTED) { while (true) { if (open) { session = withContext(IO) { runCatching { IntradayRepository.session(stock, DETAIL_MS) }.getOrNull() }; bindPrice(session?.quote); अगर "आज" चुना तो chart; अगर selected tab == TAB_ORDER_FLOW और ≥ FLOW_MS बीते तो `flowCandles = session.candles; bindOrderFlow()` }; delay(DETAIL_MS) } } }`; `dialog.setOnDismissListener` (मौजूदा listener के साथ) में `liveJob.cancel()`।
- [ ] **Step 3:** `bindPrice`: `LiveQuotes.applyTo(stock, quote, now)` से `detailPrice` और `MoveText.both`; ताज़ा हो तो `detail_live_at` में `HH:mm:ss` (IST) वरना मौजूदा व्यवहार।
- [ ] **Step 4:** Build: `gradle :app:assembleDebug` (CI का "Build Android APK" lint + unit tests भी चलाता है)।
- [ ] **Step 5: Commit** — `Detail: live price, today's chart, Order Flow every minute`.

### Task 5: Guide, changelog, emulator जाँच

**Files:**
- Modify: `app/src/main/assets/changelog.json` (top entry पर उस समय का latest GitHub release stamp, नई entry "version": "", IST तारीख)
- Modify: `app/src/main/assets/guide/index.html` (नया हिस्सा "Live भाव", contents, शब्दकोश "Live भाव", आम सवाल "भाव Kite से अलग या पीछे क्यों?")
- Create: `app/src/main/assets/guide/img/live-detail.jpg` (360px JPEG, emulator से)
- Temporary: `.github/live-check.sh`, `.github/workflows/live-check.yml` (merge से पहले हटें)

- [ ] **Step 1:** emulator check: घड़ी किसी कारोबारी दिन 11:00 IST पर (`adb shell su 0 date`/`cmd alarm set-time`), scan, cards पर भाव का बदलना (दो uiautomator dumps 40 s अंतर पर), एक शेयर खोलकर "आज" chip का screenshot, Order Flow tab, Home दबाकर 60 s में Yahoo requests शून्य (`dumpsys netstats`/logcat), list scroll में "Skipped frames" गिनती, और 5 मिनट app खुला रखकर app का mobile/wifi data (`dumpsys netstats` uid) नापकर guide में लिखें।
- [ ] **Step 2:** screenshot को 360px JPEG बनाकर guide में; `GuideAssetTest`, `ChangelogTest` चलाएँ → PASS।
- [ ] **Step 3: Commit + push** (PR #111 merge होने के बाद branch main से नई करके; वरना user से पूछकर), draft PR, subscribe।
