# Angel One Live Footprint Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Order Flow tab draws a live one-minute footprint from the user's own Angel One SmartAPI feed, with keys entered once on Menu → Angel One and kept encrypted on the phone.

**Architecture:** Pure, JVM-tested pieces (TOTP, login request/response, binary packet parser, tick → bar builder, estimate + live combination, token file) under Android-only shells (Keystore vault, OkHttp WebSocket feed, the Angel One sheet, the Order Flow tab's live mode). A GitHub workflow builds the small symbol → token file the app ships and refreshes weekly.

**Tech Stack:** Kotlin, Android Views + ViewBinding, Material 3, coroutines, OkHttp 4.12.0 (WebSocket), Android Keystore (AES-GCM), org.json, Python 3 (token builder), GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-09-angel-one-live-footprint-design.md`

## Global Constraints

- Never commit, log, print or send to CI any Angel One credential (API key, client ID, PIN, TOTP key). No login, real or fake, from CI or the emulator.
- The app calls only `loginByPassword` and the WebSocket; never an order or GTT endpoint.
- NSE cash shares only; exchangeType 1, mode 3 (SNAP_QUOTE).
- Login headers: `X-ClientLocalIP: 127.0.0.1`, `X-ClientPublicIP: 106.193.147.98`, `X-MACAddress: 02:00:00:00:00:00`, `X-UserType: USER`, `X-SourceID: WEB`, `X-PrivateKey: <api key>`, JSON content type and accept.
- WebSocket `wss://smartapisocket.angelone.in/smart-stream`; headers `Authorization: Bearer <jwt>`, `x-api-key`, `x-client-code`, `x-feed-token`; text `ping` every 10 s.
- Strings go in all three of `res/values` (Hinglish), `res/values-en`, `res/values-hi`.
- Every user-visible change: changelog entry (previous top entry gets "1.2.157") and the guide (CLAUDE.md).
- JVM harness: `$H/run.sh` with `H=/tmp/claude-0/-home-user-Share-scan/10d98f9e-296f-5a47-9a58-ad057d939fd8/scratchpad/jvmlive`; new pure sources and tests are symlinked into `$H/srcs/` and `$H/tests/`. Android compile is checked by the PR's "Order Flow Android CI".

## Review Focus

1. A packet shorter than its mode's length, or a text frame ("pong", an error JSON), reaching the parser → ignored, no crash. (Task 2 test `short and unknown frames are ignored`.)
2. Day volume that goes down (feed restart) or a reconnect mid-session → baseline reset, no huge fake bar. (Task 3 tests `smaller day volume resets the baseline`, `reset baseline skips the gap`.)
3. A TOTP key typed with spaces or in lower case (as Angel One shows it in groups) → same code. (Task 1 test.)
4. Credentials restored onto a new phone from backup → excluded from backup; an undecryptable blob → treated as not set up. (Task 6, by construction; no JVM test: Keystore.)
5. The live tab left open past 15:30 or the phone locked → feed closed. (Task 8, by construction in the lifecycle loop.)

---

### Task 1: TOTP

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/AngelTotp.kt`
- Test: `app/src/test/java/com/rohit/share_scan/AngelTotpTest.kt`

**Interfaces:**
- Produces: `internal object AngelTotp { fun decodeBase32(secret: String): ByteArray?; fun code(secret: String, epochSeconds: Long): String? }` — `code` is null when the key is not Base32; 6 digits, zero-padded, 30 s step, HMAC-SHA1.

- [ ] **Step 1: Write the failing tests**

```kotlin
private val rfc = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ" // "12345678901234567890"
@Test fun `rfc 6238 vectors give their last six digits`() {
    assertEquals("287082", AngelTotp.code(rfc, 59))
    assertEquals("081804", AngelTotp.code(rfc, 1111111109))
    assertEquals("050471", AngelTotp.code(rfc, 1111111111))
    assertEquals("005924", AngelTotp.code(rfc, 1234567890))
    assertEquals("279037", AngelTotp.code(rfc, 2000000000))
}
@Test fun `spaces lower case and padding are ignored`() {
    assertEquals("287082", AngelTotp.code("gezd gnbv gy3t qojq gezd gnbv gy3t qojq==", 59))
}
@Test fun `a key that is not base32 gives no code`() {
    assertNull(AngelTotp.code("not-a-key!", 59)); assertNull(AngelTotp.code("", 59))
}
@Test fun `base32 decodes to the secret bytes`() {
    assertEquals("12345678901234567890", String(AngelTotp.decodeBase32(rfc)!!))
}
```

- [ ] **Step 2: Run** `$H/run.sh 'com.rohit.share_scan.AngelTotpTest'` — Expected: compile error, `AngelTotp` unresolved.
- [ ] **Step 3: Implement** with `javax.crypto.Mac("HmacSHA1")`, counter = epochSeconds / 30 as 8 big-endian bytes, RFC 4226 dynamic truncation, `% 1_000_000`.
- [ ] **Step 4: Run** the same command — Expected: 4 tests pass.
- [ ] **Step 5: Commit** `git commit -m "Angel One: TOTP codes from the key"`

### Task 2: Packet parser and subscribe message

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/AngelPacket.kt`
- Test: `app/src/test/java/com/rohit/share_scan/AngelPacketTest.kt`

**Interfaces:**
- Produces:
  - `internal data class AngelTick(val token: String, val mode: Int, val exchangeMillis: Long, val price: BigDecimal, val dayVolume: Long?, val bestBid: BigDecimal?, val bestAsk: BigDecimal?)` — prices in rupees, scale 2.
  - `internal object AngelPacket { const val LTP = 1; const val QUOTE = 2; const val SNAP_QUOTE = 3; const val NSE_CM = 1; fun parse(bytes: ByteArray): AngelTick?; fun subscribe(token: String, correlationId: String): String }`
- Layout (little-endian): mode B[0], exchange B[1], token ASCII [2,27) up to first NUL, sequence q[27], exchange time q[35] ms, LTP q[43] paise; QUOTE/SNAP add last qty q[51], avg q[59], day volume q[67], total buy d[75], total sell d[83], OHLC q[91..123); SNAP adds last trade time q[123], OI q[131], OI% q[139], 10 × 20-byte levels at [147,347) (flag H, qty q, price q, orders H), circuits and 52-week [347,379). Lengths: LTP 51, QUOTE 123, SNAP 379.
- Bid/ask: split the 10 levels by flag; ignore price 0; the group whose best price is lower is the bids (best bid = its max), the other the asks (best ask = its min).

- [ ] **Step 1: Write the failing tests** (a test helper `frame(mode, token, time, ltpPaise, volume, levels)` writes a `ByteBuffer.LITTLE_ENDIAN` frame)

```kotlin
@Test fun `snap quote gives price volume and the best bid and ask`() {
    val tick = AngelPacket.parse(frame(3, "3045", 1_765_000_000_000, 81_235, 1_200_000,
        bids = listOf(81_230L to 50L, 81_225L to 10L), asks = listOf(81_240L to 70L, 81_245L to 5L)))!!
    assertEquals("3045", tick.token); assertEquals(1_765_000_000_000, tick.exchangeMillis)
    assertEquals(BigDecimal("812.35"), tick.price); assertEquals(1_200_000L, tick.dayVolume)
    assertEquals(BigDecimal("812.30"), tick.bestBid); assertEquals(BigDecimal("812.40"), tick.bestAsk)
}
@Test fun `bids and asks are told apart by price whatever the flag`()  // same frame with flags swapped → same bid/ask
@Test fun `quote mode has volume but no book`()   // mode 2, 123 bytes → dayVolume set, bestBid/bestAsk null
@Test fun `ltp mode has only the price`()         // mode 1, 51 bytes → dayVolume null
@Test fun `short and unknown frames are ignored`() {
    assertNull(AngelPacket.parse(ByteArray(0))); assertNull(AngelPacket.parse("pong".toByteArray()))
    assertNull(AngelPacket.parse(frame(3, "3045", 1, 1, 1).copyOf(200)))
    assertNull(AngelPacket.parse(frame(3, "3045", 1, 1, 1).also { it[0] = 9 }))
}
@Test fun `subscribe asks for one nse token in snap quote mode`() {
    val json = JSONObject(AngelPacket.subscribe("3045", "ss1"))
    assertEquals(1, json.getInt("action")); assertEquals("ss1", json.getString("correlationID"))
    val params = json.getJSONObject("params"); assertEquals(3, params.getInt("mode"))
    val list = params.getJSONArray("tokenList").getJSONObject(0)
    assertEquals(1, list.getInt("exchangeType")); assertEquals("3045", list.getJSONArray("tokens").getString(0))
}
```

- [ ] **Step 2: Run** `$H/run.sh 'com.rohit.share_scan.AngelPacketTest'` — Expected: compile error.
- [ ] **Step 3: Implement** `AngelPacket` with `ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)`.
- [ ] **Step 4: Run** — Expected: 6 pass.
- [ ] **Step 5: Commit** `git commit -m "Angel One: read the feed's binary packets"`

### Task 3: Ticks to one-minute bars, and estimate + live

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/LiveFootprint.kt`
- Test: `app/src/test/java/com/rohit/share_scan/LiveFootprintTest.kt`

**Interfaces:**
- Consumes: `AngelTick` (Task 2); `OrderFlowBar`, `OrderFlowLevel`, `OrderFlowBars.aggregate`.
- Produces:
  - `internal class LiveFootprint(val symbol: String) { var liveSince: Instant? ; fun add(tick: AngelTick): Boolean; fun resetBaseline(); fun bars(): List<OrderFlowBar> }` — `add` is true when volume was counted; `liveSince` is the exchange time of the first tick ever added; `bars()` returns fresh one-minute bars, oldest first.
  - `internal object LiveFlow { data class Drawn(val bars: List<OrderFlowBar>, val estimateCount: Int, val cumulative: List<Long>); fun combine(estimate: List<OrderFlowBar>, live: List<OrderFlowBar>, liveSince: Instant, minutes: Int, shown: Int): Drawn }` — `estimate` is already in `minutes`-long bars; estimate bars kept only when they start before the `minutes` bucket holding `liveSince`; live bars are `OrderFlowBars.aggregate(live, minutes)`; the last `shown` are returned; `cumulative` is 0 for estimate bars and the running delta from the first live bar.
- Classification (spec): vs the previous tick: price ≥ previous best ask → ask; ≤ previous best bid → bid; else up-tick → ask, down-tick → bid; else the last side; none yet → split (bid gets `dv / 2`, ask the rest).

- [ ] **Step 1: Write the failing tests** (helper `tick(sec, price, volume, bid, ask)` with time `T0 = 2026-12-09T04:12:00Z` = 09:42 IST)

```kotlin
@Test fun `first tick only sets the baseline`()            // add → false; bars() empty; liveSince == T0
@Test fun `a trade at the ask counts as buying`()          // base vol 1000 bid 100.00 ask 100.05; next vol 1300 price 100.05 → level 100.05 ask 300 bid 0
@Test fun `a trade at the bid counts as selling`()         // next vol 1200 price 100.00 → bid 200
@Test fun `inside the spread the tick rule decides`()      // prev price 100.00, book 99.90/100.20, price 100.10 → ask; then 100.05 → bid
@Test fun `an unchanged price keeps the last side`()
@Test fun `with no side yet the volume is split`()         // no book, same price → bid 50 ask 51 for dv 101
@Test fun `ticks go into one-minute bars with their candle`() // 3 ticks in 09:42, 1 in 09:43 → 2 bars; open/high/low/close of 09:42 checked
@Test fun `smaller day volume resets the baseline`()        // vol 5000 then 100 → false, nothing added; then 160 → 60 counted
@Test fun `reset baseline skips the gap`()                  // resetBaseline(); next tick vol +9999 → false
@Test fun `no volume change adds nothing but updates the book`()
@Test fun `combine keeps estimate bars before the live bucket and live bars after`() {
    // estimate 5-min bars at 09:30, 09:35, 09:40; liveSince 09:42:10; live 1-min bars at 09:42, 09:43, 09:45
    val drawn = LiveFlow.combine(estimate, live, liveSince, 5, 12)
    assertEquals(listOf("09:30", "09:35", "09:40", "09:45"), drawn.bars.map { hhmm(it.start) })
    assertEquals(2, drawn.estimateCount)
    assertEquals(listOf(0L, 0L, d1, d1 + d2), drawn.cumulative)   // d1 = 09:40 live bucket delta, d2 = 09:45's
}
@Test fun `combine shows only the last bars`()             // shown = 2 → last two; estimateCount counts within them
```

- [ ] **Step 2: Run** `$H/run.sh 'com.rohit.share_scan.LiveFootprintTest'` — Expected: compile error.
- [ ] **Step 3: Implement** with a `sortedMapOf<Long, MutableBar>` keyed by epoch minute.
- [ ] **Step 4: Run** — Expected: 12 pass.
- [ ] **Step 5: Commit** `git commit -m "Angel One: count each tick's volume as buying or selling, minute by minute"`

### Task 4: Login request and response; credentials JSON

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/AngelLogin.kt`
- Test: `app/src/test/java/com/rohit/share_scan/AngelLoginTest.kt`

**Interfaces:**
- Consumes: `AngelTotp.code`.
- Produces:
  - `internal data class AngelCredentials(val apiKey: String, val clientCode: String, val pin: String, val totpKey: String) { fun toJson(): String; fun trimmed(): AngelCredentials; companion object { fun fromJson(text: String?): AngelCredentials? } }` — `toString()` overridden to hide every value.
  - `internal data class AngelSession(val jwt: String, val feedToken: String, val apiKey: String, val clientCode: String, val day: LocalDate)` — `toString()` hides tokens.
  - `internal sealed interface AngelLoginResult { data class Ok(val session: AngelSession); data class Refused(val message: String, val code: String) }`
  - `internal object AngelLogin { const val URL; fun headers(apiKey: String): Map<String, String>; fun body(credentials: AngelCredentials, totp: String): String; fun parse(text: String, credentials: AngelCredentials, day: LocalDate): AngelLoginResult; fun login(credentials: AngelCredentials, nowMillis: Long = System.currentTimeMillis()): AngelLoginResult }` — `login` is blocking (HttpURLConnection, 15 s/20 s timeouts), throws `IOException` on network failure; a bad TOTP key gives `Refused("TOTP key सही नहीं", "TOTP")` without a request.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun `body carries client code pin and totp`()       // JSONObject(body) clientcode/password/totp
@Test fun `headers mirror the official sdk`()             // the Global Constraints values; X-PrivateKey = api key
@Test fun `a good response gives the session`()           // {"status":true,"message":"SUCCESS","errorcode":"","data":{"jwtToken":"j","refreshToken":"r","feedToken":"f"}} → Ok(jwt "j", feed "f", day)
@Test fun `a refusal gives angel one's message and code`() // {"status":false,"message":"Invalid totp","errorcode":"AB1050","data":null}
@Test fun `a response that is not json is a refusal`()
@Test fun `credentials survive json`()                    // round trip; fromJson(null) and fromJson("{}") null
@Test fun `credentials never print their values`()        // toString() contains none of the four values
```

- [ ] **Step 2: Run** `$H/run.sh 'com.rohit.share_scan.AngelLoginTest'` — Expected: compile error.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — Expected: 7 pass.
- [ ] **Step 5: Commit** `git commit -m "Angel One: login request and reply"`

### Task 5: Token file (builder, workflow, reader)

**Files:**
- Create: `build_angel_tokens.py`, `.github/workflows/angel-tokens.yml`, `app/src/main/java/com/rohit/share_scan/AngelTokenBook.kt` (pure), `app/src/main/java/com/rohit/share_scan/AngelTokens.kt` (Android)
- Test: `app/src/test/java/com/rohit/share_scan/AngelTokensTest.kt`

**Interfaces:**
- Produces:
  - `internal class AngelTokenBook(val updated: String, private val tokens: Map<String, String>) { val size: Int; fun token(symbol: String): String?; companion object { val EMPTY: AngelTokenBook; fun parse(text: String?): AngelTokenBook? } }` — lookup upper-cases the symbol.
  - `object AngelTokens { internal fun book(context: Context): AngelTokenBook; fun refreshIfStale(context: Context) }` — `SOURCE = "https://raw.githubusercontent.com/rohitrot738/Share_scan/main/app/src/main/assets/angel-tokens.json"`, asset `angel-tokens.json`, file `angel-tokens.json`, weekly, `MIN_SYMBOLS = 1_000`; same shape as `SectorRepository`.
- Script: `python3 build_angel_tokens.py OUT` downloads `https://margincalculator.angelbroking.com/OpenAPI_File/files/OpenAPIScripMaster.json`, keeps `exch_seg == "NSE"` rows whose symbol ends `-EQ`, `-BE`, `-BZ`, `-SM` or `-ST` (that order of preference), key = symbol before the last `-`, writes `{"updated": <IST date>, "tokens": {sorted}}` with `separators=(",", ":")`; exits 1 without writing when fewer than 1,000.
- Workflow: like `fno-sectors.yml` (Sundays 07:20 IST, dispatch, push on the script or workflow), commits the asset.

- [ ] **Step 1: Write the failing tests** — `parse reads updated and tokens`, `lookup ignores case`, `junk is not a book` (`parse("<html>")`, `parse(null)` null).
- [ ] **Step 2: Run** `$H/run.sh 'com.rohit.share_scan.AngelTokensTest'` — Expected: compile error.
- [ ] **Step 3: Implement** `AngelTokenBook` in `AngelTokenBook.kt`, then `AngelTokens`, the script and the workflow.
- [ ] **Step 4: Run** — Expected: 3 pass. Run `python3 -I -c` smoke of the script's filter on a 3-row fixture.
- [ ] **Step 5: Commit** `git commit -m "Angel One: symbol to token list, built weekly"`

### Task 6: Vault, backup rules, feed (Android)

**Files:**
- Create: `AngelVault.kt`, `AngelFeed.kt`, `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`
- Modify: `AndroidManifest.xml` (`android:fullBackupContent="@xml/backup_rules"`, `android:dataExtractionRules="@xml/data_extraction_rules"`), `app/build.gradle.kts` (`implementation("com.squareup.okhttp3:okhttp:4.12.0")`)

**Interfaces:**
- Produces:
  - `internal object AngelVault { fun isSaved(context: Context): Boolean; fun load(context: Context): AngelCredentials?; fun save(context: Context, credentials: AngelCredentials); fun clear(context: Context); fun session(context: Context, fresh: Boolean = false): AngelLoginResult }` — prefs `angel_one`, keys `blob`, `iv`; Keystore alias `angel_one`, AES-256-GCM, 128-bit tag; `session` caches the Ok session in memory for its IST day unless `fresh`; `clear` drops the cache and the Keystore key.
  - `internal object AngelFeed { sealed interface State { object Connecting; object Live; data class Failed(val message: String) }; suspend fun run(context: Context, token: String, onState: (State) -> Unit, onTick: (AngelTick) -> Unit) }` — runs until cancelled; callbacks on the main thread; logs in through `AngelVault.session`; 401/403 on the upgrade → one fresh login, then `Failed`; other drops → `Connecting` and retry after 2, 4, 8, 16, then 30 s; text `ping` every 10 s; app-wide one socket (a new `run` closes the previous socket); cancellation closes the socket with code 1000.
- Backup rules exclude `sharedpref` `angel_one.xml` in `full-backup-content` and in `data-extraction-rules` (`cloud-backup` and `device-transfer`).

- [ ] **Step 1:** Write the files; no JVM test (Keystore, OkHttp).
- [ ] **Step 2:** Run `$H/run.sh` — Expected: all JVM tests still pass (these files are not in the harness).
- [ ] **Step 3: Commit** `git commit -m "Angel One: encrypted keys on the phone, live feed connection"`

### Task 7: Menu → Angel One sheet

**Files:**
- Create: `AngelOneSheet.kt`, `res/layout/sheet_angel_one.xml`, `res/values{,-en,-hi}/strings_angel.xml`
- Modify: `MenuSheets.kt` (`Entry.ANGEL_ONE` after `ORDER_FLOW`, icon `R.drawable.ic_broker_angel_one`, title `R.string.menu_angel`), `MainActivity.kt` (`MenuSheet.Entry.ANGEL_ONE -> showMenuSheet { AngelOneSheet(this, ::openMenu).show() }`)

**Interfaces:**
- Consumes: `AngelVault`, `AngelLogin`, `AngelCredentials`.
- Produces: `class AngelOneSheet(activity: AppCompatActivity, onBack: () -> Unit) { fun show(): BottomSheetDialog }`; string `menu_angel` = "Angel One live data" (values).

- [ ] **Step 1:** Sheet: title, subtitle, four `TextInputLayout`s (API key, Client ID, PIN numeric password, TOTP key; password toggle on the three secrets), status line, progress, "जोड़ें" (login on `Dispatchers.IO`, save on Ok, show "✓ जुड़ गया"; Refused → "Angel One ने मना किया: <message>"; IOException → network message), "हटाएँ" (confirm dialog, `AngelVault.clear`), a safety note card (keys stay on this phone, data only, never orders). With saved keys the fields show "••••" hints and the status "✓ जुड़ा है · Client ••<last 2>".
- [ ] **Step 2:** Run `$H/run.sh` — Expected: `GuideAssetTest` FAILS (menu title missing from the guide) — fixed in Task 10.
- [ ] **Step 3: Commit** `git commit -m "Menu → Angel One: add, test and remove keys"`

### Task 8: Order Flow tab live mode

**Files:**
- Modify: `FootprintCanvasView.kt`, `StockDetailSheet.kt`, `strings_live.xml` ×3 (new strings in `strings_angel.xml` ×3)

**Interfaces:**
- Consumes: `AngelFeed.run`, `AngelTokens.book`, `AngelVault.isSaved`, `LiveFootprint`, `LiveFlow.combine`.
- Produces: `FootprintCanvasView.setBars(value, rowStep, cumulativeDeltas, estimateCount: Int = 0, live: Boolean = false)` and `panel(..., estimateCount: Int = 0, live: Boolean = false)`; estimate bars drawn through `saveLayerAlpha` at 40% with "अनुमान" (`R.string.orderflow_estimate_tag`) where Cum Δ goes; when `live`, the first live bar's time reads "● LIVE HH:mm" in the buy colour.

- [ ] **Step 1:** `StockDetailSheet`: `feedJob` started by `showTab` when the Order Flow tab shows and live is possible (NSE, `AngelVault.isSaved`, token found); stopped by another tab and by dismiss. Inside `repeatOnLifecycle(STARTED)`: while the market is open, run `AngelFeed.run` under `withTimeoutOrNull(millis until 15:30)`; a 1 s loop redraws when ticks arrived (`dirty`). `Connecting` after a drop → `liveFootprint.resetBaseline()`. Source line per state: `angel_live` (bull), `angel_connecting`, `angel_failed` (warn), `angel_market_closed`. Not set up → a secondary line `angel_hint`. Redraw in place: keep the panel's chart and summary `TextView`; follow the latest bar only when scrolled to the right edge.
- [ ] **Step 2:** Run `$H/run.sh` — Expected: only `GuideAssetTest` fails (Task 10).
- [ ] **Step 3: Commit** `git commit -m "Order Flow tab: live footprint from Angel One"`

### Task 9: Readable Order Flow sheet buttons

**Files:** Modify `OrderFlowSheet.kt:144-151`.

- [ ] **Step 1:** `button()` builds `MaterialButton(activity, null, materialButtonOutlinedStyle)` with `isCheckable = true`, `isChecked = selected`, no text colour override.
- [ ] **Step 2: Commit** `git commit -m "Order Flow sheet: readable selected buttons"`

### Task 10: Guide and changelog

**Files:** `app/src/main/assets/guide/index.html`, `app/src/main/assets/changelog.json`, `app/src/main/assets/guide/img/angel-*.jpg` (after Task 11's shots).

- [ ] **Step 1:** New lesson "Angel One से live order flow" after the Order Flow lesson: what it is, SmartAPI app and TOTP key (where to find it), Menu → Angel One steps, reading the live tab (● LIVE, धूसर अनुमान bars, Cum Δ from LIVE), an example with numbers, cautions (keys only on this phone; snapshot counting; gaps on reconnect; 3-connection limit; never share keys; regenerate the TOTP key if seen by anyone). Contents list, Menu list ("Angel One live data"), शब्दकोश (TOTP, API key, WebSocket/live feed, Bid/Ask), आम सवाल (3).
- [ ] **Step 2:** changelog: top entry `"version": "1.2.157"`; new top entry `"version": ""`, `"date": "2026-12-09"`, Hindi lines.
- [ ] **Step 3:** Run `$H/run.sh` — Expected: all pass.
- [ ] **Step 4: Commit** `git commit -m "Guide and changelog: Angel One live order flow"`

### Task 11: Emulator screenshots, CI, review

- [ ] **Step 1:** Temporary `.github/workflows/angel-shots.yml` (pattern of `ob-tap.yml` in a01ab5e6): Menu (scrolled to Angel One), Angel One sheet, Order Flow tab of an NSE share (hint line), Menu → Footprint और Order Flow buttons. No login pressed.
- [ ] **Step 2:** Guide images 360 px wide JPEG from the shots; commit.
- [ ] **Step 3:** PR CI green (unit tests, lint, assemble); token workflow run committed `angel-tokens.json`.
- [ ] **Step 4:** Self-review per executing-plans; remove the temporary workflow before merge.
