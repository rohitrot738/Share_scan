package com.rohit.share_scan

import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

const val CRORE = 10_000_000.0

/** Keys of the score ingredients in [ScanResult.parts]. */
object ScoreKeys {
    const val LIQUIDITY = "liquidity"
    const val VOLUME = "volume"
    const val MOMENTUM = "momentum"
    const val BREAKOUT = "breakout"
    const val TREND = "trend"

    /** A bonus on top of the weighted parts, for a long-standing support floor ([SupportFloor]). */
    const val SUPPORT = "support"
}

/**
 * A scan that cannot start, for a [reason] the screen words in the app's language: no exchange's stock list came
 * ([Reason.NO_LISTS]), or the industries picked hold no stock ([Reason.NO_SECTOR_STOCKS]). Its message is the reason's
 * name, which [ScanEngine.Failure.message] carries.
 */
class ScanBlocked(val reason: Reason) : IllegalStateException(reason.name) {
    enum class Reason { NO_LISTS, NO_SECTOR_STOCKS }
}

/** One ingredient of the score: its 0–100 value and its weight in the total. */
data class ScorePart(val key: String, val value: Double, val weight: Double)

/** Price structure derived from the recent daily candles, for breakout signals and the detail screen. */
data class PriceStructure(
    /** Up to the last 60 daily closes, oldest first. */
    val closes: List<Double>,
    /** Highest high of the 20 sessions before the latest one. */
    val high20: Double,
    /** Lowest low of the latest 10 sessions. */
    val low10: Double,
    /** 14-session average true range. */
    val atr14: Double,
    val sma20: Double,
    /** Null when fewer than 50 sessions are available. */
    val sma50: Double?,
    /** Highest high of the latest 10 sessions, the top of the base that [low10] bottoms; null when not recorded. */
    val high10: Double? = null,
    /** Epoch day (IST) of each of [closes], same order; empty when the feed gave no dates. */
    val closeDays: List<Long> = emptyList(),
    /**
     * Width of the latest 1, 2, 3 and 4 weeks (5, 10, 15 and 20 sessions), highest high to lowest low, as a percent
     * of the midpoint; empty when not recorded.
     */
    val weekRanges: List<Double> = emptyList(),
    /** RSI (14) at the latest close ([Indicators.rsi]); null when not recorded. */
    val rsi14: Double? = null,
    /** MACD (12, 26, 9) line and signal line at the latest close ([Indicators.macd]); null when not recorded. */
    val macd: Double? = null,
    val macdSignal: Double? = null,
    /** Sessions since the MACD line crossed above its signal (0 = the latest session); null while it is below. */
    val macdCrossAge: Int? = null,
)

data class ScanResult(
    val symbol: String,
    val price: Double,
    val score: Double,
    val rvol: Double,
    val change5d: Double,
    /** Percent change from the session before (today's move, live while the market trades); null in a scan saved
     *  before it was kept. */
    val change1d: Double? = null,
    /** Shares traded in the latest session. */
    val volume: Double = 0.0,
    /** Null when NSE's share-count file was unavailable or did not list the symbol. */
    val marketCapCr: Double? = null,
    /** Null until the scanner has computed it for this stock. */
    val structure: PriceStructure? = null,
    /** How [score] was built; empty when the scanner did not record it. */
    val parts: List<ScorePart> = emptyList(),
    /** Company name from NSE's listing, e.g. "Tata Consultancy Services Limited"; empty when unknown. */
    val name: String = "",
    /** Where it is listed: NSE's main board, NSE's SME platform (Emerge) or only on BSE. */
    val market: Market = Market.NSE,
    /** BSE's numeric scrip code, for BSE-only stocks; empty otherwise. */
    val bseCode: String = "",
    /** The stock's industry ([SectorBook]), NSE's classification; empty when the sector file does not know it. */
    val sector: String = "",
    /** The price and volume are from today's session, still trading; [rvol] then compares the day they point to. */
    val live: Boolean = false,
    /** Scores at the close of earlier sessions, newest first ([BreakoutSignals.Signals.pastScores]). */
    val pastScores: List<DayScore> = emptyList(),
    /** The longest-standing price it has not closed below, over the chart's six months; null without one. */
    val support: SupportFloor? = null,
    /** The [SetupCondition]s that hold at the latest close, as a mask; 0 when not worked out or too thinly traded. */
    val setupMask: Long = 0L,
    /** What each part of [score] was made of ([ScoreFactors]); null in a scan saved before they were kept. */
    val factors: ScoreFactors? = null,
    /** Today's move for 🚀 उछाल शुरू ([EarlyMove]) while the session trades; not kept with a saved scan. */
    val early: EarlyMove.Inputs? = null,
) {
    /** Rupee value traded in the latest session, in crore. */
    val turnoverCr: Double get() = price * volume / CRORE

    /** RSI (14) at the latest close: above 70 overbought, below 30 oversold. */
    val rsi14: Double? get() = structure?.rsi14

    /** The MACD line minus its signal line, as a percent of the price; above 0 the MACD is above its signal. */
    val macdGapPct: Double?
        get() {
            val s = structure ?: return null
            val line = s.macd ?: return null
            val signal = s.macdSignal ?: return null
            return if (price > 0.0) (line - signal) / price * 100.0 else null
        }

    /** Sessions since the MACD crossed above its signal (0 = the latest); null while it is below or unknown. */
    val macdCrossAge: Int? get() = structure?.macdCrossAge

    /** False for a starred stock no chart has come in for yet: a symbol and nothing else to show. */
    val charted: Boolean get() = price > 0.0

    /** Percent below the 20-day high ([PriceStructure.high20]); negative once price has broken above it. */
    val belowHigh20Pct: Double?
        get() = structure?.high20?.takeIf { it > 0.0 }?.let { (it - price) / it * 100.0 }

    /** Width of the latest 10-session base, highest high to lowest low, as a percent of its midpoint; small = tight. */
    val baseRangePct: Double?
        get() = structure?.let { s -> s.high10?.let { high -> BreakoutSignals.rangePct(high, s.low10) } }

    /**
     * Width of the latest [weeks] weeks (1–4), highest high to lowest low, as a percent of its midpoint; small = calm,
     * neither up nor down much. A scan saved before these were recorded knows only the two-week [baseRangePct].
     */
    fun rangePct(weeks: Int): Double? =
        structure?.weekRanges?.getOrNull(weeks - 1) ?: baseRangePct.takeIf { weeks == BreakoutSignals.BASE_WEEKS }

    /** Percent above (+) or below (-) the 50-day simple moving average. */
    val vsSma50Pct: Double?
        get() = structure?.sma50?.takeIf { it > 0.0 }?.let { (price / it - 1.0) * 100.0 }
}

/**
 * Every stock one scan could score, best score first. [marketCapDate] is null when market caps are missing; [stopped]
 * means the scan was cut short, so [results] hold only the stocks scored before that; [lost] that it was the internet
 * going away that cut it ([LineWatch]), not the user.
 */
data class ScanOutput(
    val results: List<ScanResult>,
    val marketCapDate: LocalDate?,
    val stopped: Boolean = false,
    /** Nifty 50's daily closes, the yardstick for the track record; null when Yahoo had none. */
    val benchmark: DailySeries? = null,
    /**
     * The listed shares the scan checked but could not score, by symbol: Yahoo had no chart for them (a suspended or
     * renamed share, one Yahoo does not carry) or fewer sessions than the score needs (a new listing). Each has its
     * symbol, name, exchange and industry and no price ([ScanResult.charted] is false), so the list can still show it.
     */
    val unscanned: List<ScanResult> = emptyList(),
    val lost: Boolean = false,
) {
    /** At least one price is from today's session, still trading. */
    val live: Boolean get() = results.any { it.live }

    /**
     * This scan's rows, then the rows of [old] it did not reach, best score first. Live mode out of time reads on as
     * the scan it was merged into, stopped only when [old] was; one the internet cut stays marked so. The shares
     * without a chart are both scans', less any that now has one.
     */
    fun over(old: ScanOutput): ScanOutput {
        val reached = results.mapTo(HashSet()) { it.symbol }
        val rows = results + old.results.filter { it.symbol !in reached }
        val charted = rows.mapTo(HashSet()) { it.symbol }
        return copy(
            results = rows,
            unscanned = (unscanned + old.unscanned).distinctBy { it.symbol }.filter { it.symbol !in charted }.sortedBy { it.symbol },
            stopped = lost || old.stopped,
            lost = lost || old.lost,
            marketCapDate = marketCapDate ?: old.marketCapDate,
            benchmark = benchmark ?: old.benchmark,
        )
    }
}

/** Daily closes, oldest first, with the epoch day (IST) of each. */
data class DailySeries(val days: List<Long>, val closes: List<Double>) {
    /** The close on [day], or null when the series has no session that day. */
    fun closeOn(day: Long): Double? = days.indexOf(day).takeIf { it >= 0 }?.let { closes[it] }
}

/** Where a stock is listed; decides its Yahoo ticker, chart links and label. */
enum class Market { NSE, NSE_SME, BSE }

/** One row of an exchange's listing file; [isin] lets BSE stocks that also trade on NSE be skipped. */
data class Listing(
    val symbol: String,
    val name: String,
    val market: Market = Market.NSE,
    val isin: String = "",
    val bseCode: String = "",
)

object NseScanner {
    private const val NSE_CSV = "https://archives.nseindia.com/content/equities/EQUITY_L.csv"
    /** NSE Emerge (SME platform) listings; scanned only when the user turns them on in Settings. */
    private val SME_CSVS = listOf(
        "https://nsearchives.nseindia.com/emerge/corporates/content/SME_EQUITY_L.csv",
        "https://archives.nseindia.com/emerge/corporates/content/SME_EQUITY_L.csv",
    )
    private const val SECURITY_FILE = "https://nsearchives.nseindia.com/content/cm/NSE_CM_security_%s.csv.gz"
    private const val BENCHMARK = "%5ENSEI"
    /** BSE's daily equity bhavcopy: every scrip traded that day, with its ISIN; the source of BSE-only stocks. */
    private const val BSE_BHAVCOPY = "https://www.bseindia.com/download/BhavCopy/Equity/BhavCopy_BSE_CM_0_0_0_%s_F_0000.CSV"
    private val INDIA = ZoneId.of("Asia/Kolkata")
    /**
     * Yahoo let about 3,250 chart requests through at full speed, then refused every one for about 85 seconds; a
     * steady 10 a second went through, 20 a second did not. A little under both keeps a full scan clear of the limit.
     */
    private val yahoo = RateGate(burst = 2_400, perSecond = 7.5)
    private const val HTTP_TOO_MANY_REQUESTS = 429
    private const val RATE_LIMIT_TRIES = 6
    private const val RATE_LIMIT_PAUSE_MS = 45_000L
    /** How long a scan holds its requests before it tries a dead line again ([LineWatch]). */
    private const val LINE_PAUSE_MS = 5_000L
    private const val SERVER_ERROR = 500
    /** How often a scan waiting on its pool looks for the user's stop. */
    private const val STOP_CHECK_MS = 200L
    /** How long a stopped scan waits for the chart requests already in flight before it returns without them. */
    private const val STOP_GRACE_MS = 1_000L
    private const val USER_AGENT = "ShareScan/1.0 (Android)"
    private val BYTE_ORDER_MARK = Char(0xFEFF)
    private const val BROWSER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124 Mobile Safari/537.36"

    /**
     * Scans the markets switched on in Settings: NSE's main board ([includeNse]), NSE's SME platform ([includeSme])
     * and BSE ([includeBse]). The NSE list is still read when its stocks are off, to give BSE shares their NSE market
     * cap; an optional list that does not load is skipped and the rest of the scan runs.
     *
     * Once [isStopped] turns true the scan winds down within about a second and returns the stocks scored so far,
     * marked [ScanOutput.stopped]; a stop while the lists load returns no stocks. The internet gone for about a minute
     * ends it the same way, marked [ScanOutput.lost] too; a shorter gap is waited out.
     *
     * [sectors] gives each stock its industry, and only the industries [scope] picks for each exchange are scanned.
     */
    fun scan(
        includeNse: Boolean = true,
        includeSme: Boolean = false,
        includeBse: Boolean = false,
        sectors: SectorBook = SectorBook.EMPTY,
        scope: ScanSectors = ScanSectors(),
        isStopped: () -> Boolean = { false },
        now: () -> Long = System::currentTimeMillis,
        onProgress: (Int, Int) -> Unit,
    ): ScanOutput {
        val main = if (includeNse) {
            daily("nse") { parseListings(get(NSE_CSV), Market.NSE) }
        } else {
            runCatching { daily("nse") { parseListings(get(NSE_CSV), Market.NSE) } }.getOrDefault(emptyList())
        }
        val sme = if (includeSme) daily("sme") { loadSmeListings(isStopped) } else emptyList()
        val bse = if (includeBse) daily("bse") { loadBseListings(isStopped) } else emptyList()
        if (isStopped()) return ScanOutput(emptyList(), null, stopped = true)
        val listed = combine(if (includeNse) main else emptyList(), sme, bse)
        if (listed.isEmpty()) throw ScanBlocked(ScanBlocked.Reason.NO_LISTS)
        val symbols = listed.filter { scope.includes(it.market, sectors.of(it.isin)) }
        if (symbols.isEmpty()) throw ScanBlocked(ScanBlocked.Reason.NO_SECTOR_STOCKS)
        val nseSymbolByIsin = main.filter { it.isin.isNotEmpty() }.associate { it.isin to it.symbol }
        val isinBySymbol = symbols.associate { it.symbol to it.isin }
        onProgress(0, symbols.size)
        val done = AtomicInteger(0)
        val line = LineWatch()
        val halted = { isStopped() || line.lost }
        // Progress counts each stock once, the first time it is asked for.
        val counted = ConcurrentHashMap.newKeySet<String>()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val issuedShares = pool.submit(Callable { runCatching { daily("shares") { loadIssuedShares(halted) ?: error("no share counts") } }.getOrNull() })
            val benchmark = pool.submit(Callable { runCatching { benchmark(halted) }.getOrNull() })
            val (scored, missed) = runWithRetry(pool, { Executors.newFixedThreadPool(4) }, symbols, halted) { listing ->
                try {
                    score(listing, line, halted, now)
                } finally {
                    if (counted.add(listing.symbol)) onProgress(done.incrementAndGet(), symbols.size)
                }
            }
            // After a stop the share counts and Nifty may not have arrived yet; rows then go without them.
            val shares = if (issuedShares.isDone) runCatching { issuedShares.get() }.getOrNull() else null
            val results = scored.map { row ->
                val isin = isinBySymbol[row.symbol].orEmpty()
                val sector = sectors.of(isin)
                val key = sharesKey(row, isin, nseSymbolByIsin)
                val issued = key?.let { shares?.second?.get(it) }
                row.copy(sector = sector, marketCapCr = issued?.let { row.price * it / CRORE })
            }
            // Fewer stocks checked than listed means a stop, or the internet going, cut the scan short. Gone only at the
            // second try, when every stock had been asked once, it cut nothing.
            val stopped = done.get() < symbols.size
            val lost = stopped && line.lost
            val nifty = if (benchmark.isDone) runCatching { benchmark.get() }.getOrNull() else null
            val unscanned = missed.map { listing ->
                ScanResult(
                    symbol = listing.symbol,
                    price = 0.0,
                    score = 0.0,
                    rvol = 0.0,
                    change5d = 0.0,
                    name = listing.name,
                    market = listing.market,
                    bseCode = listing.bseCode,
                    sector = sectors.of(listing.isin),
                )
            }.sortedBy { it.symbol }
            return ScanOutput(results.sortedByDescending { it.score }, shares?.first, stopped, nifty, unscanned, lost)
        } finally {
            // Also interrupts the threads a stop left behind, such as one sleeping out Yahoo's limit, so they end now.
            pool.shutdownNow()
        }
    }

    /**
     * Scores [rows] again, from fresh charts, for a quick look at a few stocks between full scans: name, exchange,
     * industry and market cap carry over (the market cap moves with the price). A stock whose chart does not load
     * keeps its old row.
     */
    fun refresh(rows: List<ScanResult>, isStopped: () -> Boolean = { false }, now: () -> Long = System::currentTimeMillis): List<ScanResult> {
        if (rows.isEmpty()) return rows
        val pool = Executors.newFixedThreadPool(4)
        val line = LineWatch()
        val halted = { isStopped() || line.lost }
        try {
            val fresh = runStoppable(pool, rows, halted) { old ->
                val row = score(Listing(old.symbol, old.name, old.market, bseCode = old.bseCode), line, halted, now)
                    ?: return@runStoppable old
                row.copy(
                    sector = old.sector,
                    marketCapCr = old.marketCapCr?.takeIf { old.price > 0.0 }?.let { it * row.price / old.price },
                )
            }
            val bySymbol = fresh.associateBy { it.symbol }
            return rows.map { bySymbol[it.symbol] ?: it }
        } finally {
            pool.shutdownNow()
        }
    }

    /**
     * Lists that change at most once a day are kept for the day (IST), so the scans that live mode runs through the
     * session download them once. A failed load is not kept.
     */
    private val dayCache = HashMap<String, Pair<LocalDate, Any>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> daily(key: String, load: () -> T): T {
        val today = LocalDate.now(INDIA)
        synchronized(dayCache) {
            dayCache[key]?.takeIf { it.first == today }?.let { return it.second as T }
        }
        val value = load()
        val empty = (value as? Collection<*>)?.isEmpty() == true
        if (!empty) synchronized(dayCache) { dayCache[key] = today to value }
        return value
    }

    /** Nifty 50's daily closes over the same three months as the stocks' charts. */
    private fun benchmark(isStopped: () -> Boolean): DailySeries? {
        if (!yahoo.acquire(isStopped)) return null
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$BENCHMARK?range=3mo&interval=1d"
        val chart = JSONObject(get(url)).getJSONObject("chart").optJSONArray("result")?.optJSONObject(0) ?: return null
        val stamps = chart.optJSONArray("timestamp") ?: return null
        val closes = chart.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.series("close") ?: return null
        val days = ArrayList<Long>()
        val values = ArrayList<Double>()
        for (i in 0 until minOf(stamps.length(), closes.size)) {
            val close = closes[i]?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            days += MarketClock.dayOf(stamps.getLong(i)).toEpochDay()
            values += close
        }
        return if (values.isEmpty()) null else DailySeries(days, values)
    }

    /**
     * Runs [work] on every item across [pool] and returns what it gave, in item order; [pool] takes no new tasks
     * afterwards. Once [isStopped] turns true the items still queued are skipped and the ones under way get [graceMs]
     * to finish. Whatever is later than that is left out, for the caller's shutdownNow() to end.
     */
    internal fun <T, R : Any> runStoppable(
        pool: ExecutorService,
        items: List<T>,
        isStopped: () -> Boolean,
        checkMs: Long = STOP_CHECK_MS,
        graceMs: Long = STOP_GRACE_MS,
        work: (T) -> R?,
    ): List<R> {
        val tasks = items.map { item -> pool.submit(Callable { if (isStopped()) null else work(item) }) }
        pool.shutdown()
        while (!pool.awaitTermination(checkMs, TimeUnit.MILLISECONDS)) {
            if (isStopped()) {
                pool.awaitTermination(graceMs, TimeUnit.MILLISECONDS)
                break
            }
        }
        return tasks.mapNotNull { task -> if (task.isDone) runCatching { task.get() }.getOrNull() else null }
    }

    /**
     * [runStoppable] on [first], then once more, on a pool from [again], for the items [work] gave nothing for: Yahoo
     * now and then fails a chart request it answers a moment later. Returns what [work] gave and the items still
     * without it. After a stop nothing is asked again, and items a stop left never asked are in neither list.
     */
    internal fun <T, R : Any> runWithRetry(
        first: ExecutorService,
        again: () -> ExecutorService,
        items: List<T>,
        isStopped: () -> Boolean,
        work: (T) -> R?,
    ): Pair<List<R>, List<T>> {
        val missed = ConcurrentLinkedQueue<T>()
        val attempt = { item: T -> work(item).also { if (it == null && !isStopped()) missed += item } }
        val found = runStoppable(first, items, isStopped, work = attempt)
        if (missed.isEmpty() || isStopped()) return found to missed.toList()
        val retry = missed.toList()
        val got = ConcurrentHashMap.newKeySet<T>()
        val pool = again()
        try {
            val more = runStoppable(pool, retry, isStopped) { item -> work(item)?.also { got += item } }
            return (found + more) to retry.filter { it !in got }
        } finally {
            pool.shutdownNow()
        }
    }

    /**
     * One list to scan from the chosen markets. BSE adds only the shares not already in [main] or [sme], so a stock
     * listed on both exchanges is scanned once, as NSE; with NSE's main board off, BSE brings its dual-listed shares.
     */
    internal fun combine(main: List<Listing>, sme: List<Listing>, bse: List<Listing>): List<Listing> {
        val nse = main + sme
        return (nse + bseOnly(bse, nse)).distinctBy { it.symbol }
    }

    /**
     * Symbol under which NSE's security file lists [row]'s issued shares: its own for NSE and SME stocks, and for a
     * BSE share the NSE symbol of the same ISIN, so dual-listed BSE shares get a market cap and BSE-only ones none.
     */
    internal fun sharesKey(row: ScanResult, isin: String, nseSymbolByIsin: Map<String, String>): String? =
        if (row.market == Market.BSE) nseSymbolByIsin[isin] else row.symbol

    /**
     * BSE stocks that do not also trade on NSE: matched by ISIN, and by symbol so an unrelated BSE scrip never takes
     * an NSE stock's place in the watchlist or rank history.
     */
    internal fun bseOnly(bse: List<Listing>, nse: List<Listing>): List<Listing> {
        val isins = nse.mapTo(HashSet()) { it.isin }.apply { remove("") }
        val symbols = nse.mapTo(HashSet()) { it.symbol }
        return bse.filter { it.isin !in isins && it.symbol !in symbols }
    }

    /**
     * The latest BSE bhavcopy from the last week; on holidays BSE serves a web page instead, which parses to nothing.
     * A stop ends the search for an older day.
     */
    private fun loadBseListings(isStopped: () -> Boolean): List<Listing> {
        val today = LocalDate.now(INDIA)
        val format = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)
        for (daysBack in 0L until 8L) {
            if (isStopped()) break
            val address = BSE_BHAVCOPY.format(today.minusDays(daysBack).format(format))
            val listings = runCatching {
                parseBseBhavcopy(open(address, browser = true, referer = "https://www.bseindia.com/") {
                    it.bufferedReader().readText()
                })
            }.getOrNull()
            if (listings != null && listings.size >= 500) return listings
        }
        return emptyList()
    }

    /**
     * Shares from a BSE bhavcopy (UDiFF format). ETFs, debt and government securities are left out by their BSE
     * group (SctySrs) and, for ETFs filed under ordinary groups, by name.
     */
    internal fun parseBseBhavcopy(csv: String): List<Listing> {
        val lines = csv.trimStart(BYTE_ORDER_MARK).lineSequence().filter { it.isNotBlank() }.iterator()
        if (!lines.hasNext()) return emptyList()
        val header = splitCsv(lines.next()).map { it.trim() }
        val symbolAt = header.indexOf("TckrSymb")
        val codeAt = header.indexOf("FinInstrmId")
        val isinAt = header.indexOf("ISIN")
        val groupAt = header.indexOf("SctySrs")
        val nameAt = header.indexOf("FinInstrmNm")
        if (symbolAt < 0 || codeAt < 0 || isinAt < 0) return emptyList()
        val listings = ArrayList<Listing>()
        for (line in lines) {
            val cells = splitCsv(line)
            fun cell(index: Int) = cells.getOrNull(index)?.trim().orEmpty()
            val symbol = cell(symbolAt).uppercase(Locale.US)
            if (!symbol.matches(SYMBOL) || cell(groupAt).uppercase(Locale.US) in BSE_NON_EQUITY_GROUPS) continue
            val name = cell(nameAt)
            if (ETF_NAME.containsMatchIn(name)) continue
            listings += Listing(symbol, titleCase(name), Market.BSE, cell(isinAt), cell(codeAt))
        }
        return listings.distinctBy { it.symbol }
    }

    /** BSE groups that are not company shares: ETFs, debt and government securities. */
    private val BSE_NON_EQUITY_GROUPS = setOf("E", "F", "G", "GS", "IF", "IT", "DT")
    private val ETF_NAME = Regex("""\bETF\b|\bBEES\b""", RegexOption.IGNORE_CASE)

    /** BSE writes names in capitals ("AEGIS LOGISTICS LTD."); NSE's style reads better on the cards. */
    internal fun titleCase(name: String): String =
        if (name.any { it.isLowerCase() }) name
        else name.lowercase(Locale.ROOT).split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }

    /** The SME list from whichever NSE host answers; empty when none does, so the main-board scan still runs. */
    private fun loadSmeListings(isStopped: () -> Boolean): List<Listing> {
        for (address in SME_CSVS) {
            if (isStopped()) break
            val listings = runCatching { parseListings(open(address, browser = true) { it.bufferedReader().readText() }, Market.NSE_SME) }
                .getOrNull()
            if (!listings.isNullOrEmpty()) return listings
        }
        return emptyList()
    }

    /**
     * Symbols and company names from an NSE listing file (EQUITY_L.csv or SME_EQUITY_L.csv), whose first two
     * columns are SYMBOL and NAME OF COMPANY. Rows with a malformed symbol are skipped.
     */
    internal fun parseListings(csv: String, market: Market): List<Listing> {
        val lines = csv.trimStart(BYTE_ORDER_MARK).lineSequence().filter { it.isNotBlank() }.iterator()
        if (!lines.hasNext()) return emptyList()
        // EQUITY_L.csv says "NAME OF COMPANY", SME_EQUITY_L.csv "NAME_OF_COMPANY".
        val header = splitCsv(lines.next()).map { it.trim().uppercase(Locale.US).replace('_', ' ') }
        val symbolAt = header.indexOf("SYMBOL").takeIf { it >= 0 } ?: 0
        val nameAt = header.indexOf("NAME OF COMPANY").takeIf { it >= 0 } ?: 1
        val isinAt = header.indexOf("ISIN NUMBER")
        val listings = ArrayList<Listing>()
        for (line in lines) {
            val cells = splitCsv(line)
            val symbol = cells.getOrNull(symbolAt)?.trim().orEmpty()
            if (!symbol.matches(SYMBOL)) continue
            val isin = if (isinAt >= 0) cells.getOrNull(isinAt)?.trim().orEmpty() else ""
            listings += Listing(symbol, cells.getOrNull(nameAt)?.trim().orEmpty(), market, isin)
        }
        return listings.distinctBy { it.symbol }
    }

    private val SYMBOL = Regex("[A-Z0-9&-]+")

    /** The learned setups' conditions at the latest close, as the daily learner works them out; 0 for thin trading. */
    internal fun setupMask(signals: BreakoutSignals.Signals): Long {
        if (signals.medianTurnoverCr < SetupBook.MIN_TURNOVER_CR) return 0L
        return SetupCondition.mask(signals, TradePlan.of(signals.price, signals.structure), signals.pastScores.firstOrNull()?.score)
    }

    /** Yahoo tickers to try for a listing, best first: BSE stocks by symbol, then by scrip code. */
    internal fun yahooTickers(listing: Listing): List<String> = when (listing.market) {
        Market.NSE, Market.NSE_SME -> listOf("${listing.symbol}.NS")
        Market.BSE -> listOfNotNull("${listing.symbol}.BO", listing.bseCode.takeIf { it.isNotEmpty() }?.let { "$it.BO" })
    }

    /** One chart request per ticker: about 62 daily sessions, enough for the 50-day average. */
    private fun score(listing: Listing, line: LineWatch, isStopped: () -> Boolean, now: () -> Long): ScanResult? {
        val symbol = listing.symbol
        val signals = yahooTickers(listing).firstNotNullOfOrNull { ticker ->
            runCatching { askThroughOutage(yahoo, line, isStopped) { signalsFor(ticker, now()) } }.getOrNull()
        } ?: return null
        return ScanResult(
            symbol = symbol,
            price = signals.price,
            score = signals.score,
            rvol = signals.rvol,
            change5d = signals.change5d,
            change1d = signals.change1d,
            volume = signals.volume,
            structure = signals.structure,
            parts = signals.parts,
            name = listing.name,
            market = listing.market,
            bseCode = listing.bseCode,
            live = signals.live,
            pastScores = signals.pastScores,
            support = signals.support,
            setupMask = setupMask(signals),
            factors = signals.factors,
            early = signals.early,
        )
    }

    /**
     * [ask] paced by [gate]. On a 429 every thread waits [RATE_LIMIT_PAUSE_MS] and the same thing is asked again, so a
     * scan that runs into Yahoo's limit slows down instead of losing the rest of its stocks. With the internet gone,
     * or Yahoo down ([line]), every thread waits too and asks again until the line is back or given up on. Null when
     * the request failed on its own or the share is unknown, and once [isStopped] turns true, when nothing more is
     * sent.
     */
    internal fun <T> askThroughOutage(gate: RateGate, line: LineWatch, isStopped: () -> Boolean, ask: () -> T): T? {
        var limited = 0
        while (gate.acquire(isStopped)) {
            val failure = try {
                return ask().also { line.answered() }
            } catch (refused: HttpStatusException) {
                refused
            } catch (gone: IOException) {
                gone
            }
            val status = (failure as? HttpStatusException)?.status
            if (status != null && status < SERVER_ERROR) {
                line.answered()
                if (status != HTTP_TOO_MANY_REQUESTS) return null
                gate.pause(RATE_LIMIT_PAUSE_MS)
                if (++limited >= RATE_LIMIT_TRIES) return null
            } else {
                if (!line.missed() || line.lost) return null
                gate.pause(LINE_PAUSE_MS)
            }
        }
        return null
    }

    /**
     * One of Yahoo's daily arrays; JSON nulls (holidays, a session still forming) stay null for [BreakoutSignals].
     * Each bar is stamped with its session's start, which dates it. While today's regular session (from the chart's
     * `currentTradingPeriod`) is under way, the latest bar is today's and still forming: its volume so far is judged
     * against the share of a day's volume that normally trades by now ([VolumeCurve]).
     */
    private fun signalsFor(ticker: String, nowMillis: Long): BreakoutSignals.Signals? {
        // Six months: the support floor ([SupportFloors]) looks that far back; the score needs only the last 60 sessions.
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$ticker?range=6mo&interval=1d"
        val chart = JSONObject(get(url)).getJSONObject("chart").optJSONArray("result")?.optJSONObject(0) ?: return null
        val quote = chart.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0) ?: return null
        val stamps = chart.optJSONArray("timestamp")
        val days = if (stamps == null) emptyList() else List(stamps.length()) { i ->
            stamps.optLong(i, 0L).takeIf { it > 0L }?.let { MarketClock.dayOf(it).toEpochDay() }
        }
        val session = chart.optJSONObject("meta")?.optJSONObject("currentTradingPeriod")?.optJSONObject("regular")
        val live = liveSession(session?.optLong("start", 0L) ?: 0L, session?.optLong("end", 0L) ?: 0L, nowMillis)
        return BreakoutSignals.analyse(
            closes = quote.series("close"),
            highs = quote.series("high"),
            lows = quote.series("low"),
            volumes = quote.series("volume"),
            days = days,
            liveDay = live?.first,
            liveShare = live?.second ?: 1.0,
        )
    }

    /**
     * Today's epoch day and the share of a day's volume normally traded by [nowMillis], when today's regular session
     * ([start] to [end], epoch seconds) is under way; null otherwise, including on a holiday, when the session the
     * chart names is another day's.
     */
    internal fun liveSession(start: Long, end: Long, nowMillis: Long): Pair<Long, Double>? {
        val now = nowMillis / 1000
        if (start <= 0L || end <= start || now < start || now >= end) return null
        val today = MarketClock.dayOf(now)
        if (MarketClock.dayOf(start) != today) return null
        return today.toEpochDay() to VolumeCurve.shareAt((now - start) / 60.0)
    }

    private fun JSONObject.series(name: String): List<Double?> {
        val values = optJSONArray(name) ?: return emptyList()
        return List(values.length()) { i -> if (values.isNull(i)) null else values.optDouble(i, Double.NaN) }
    }

    /**
     * Issued share counts from NSE's daily security file, the same source the Python scanner uses for
     * market cap. NSE only publishes it on trading days, so recent dates are tried newest first; a stop ends that.
     */
    private fun loadIssuedShares(isStopped: () -> Boolean): Pair<LocalDate, Map<String, Double>>? {
        val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
        val format = DateTimeFormatter.ofPattern("ddMMyyyy", Locale.US)
        for (daysBack in 0L until 10L) {
            if (isStopped()) return null
            val day = today.minusDays(daysBack)
            val shares = runCatching {
                open(SECURITY_FILE.format(day.format(format)), browser = true) { GZIPInputStream(it).use(::parseIssuedShares) }
            }.getOrNull()
            if (shares != null && shares.size >= 500) return day to shares
        }
        return null
    }

    /**
     * Keeps live share rows: `IssdCptl` is the number of issued shares. Besides `EQ` that covers trade-for-trade
     * (`BE`, `BZ`) and SME (`SM`, `ST`, `SZ`) series; `EQ` wins when a symbol is listed in more than one.
     */
    internal fun parseIssuedShares(input: InputStream): Map<String, Double> {
        val lines = input.bufferedReader().lineSequence().iterator()
        if (!lines.hasNext()) return emptyMap()
        val header = splitCsv(lines.next().trimStart(BYTE_ORDER_MARK)).map { it.trim() }
        val symbolAt = header.indexOf("TckrSymb")
        val seriesAt = header.indexOf("SctySrs")
        val issuedAt = header.indexOf("IssdCptl")
        val deletedAt = header.indexOf("DelFlg")
        if (symbolAt < 0 || seriesAt < 0 || issuedAt < 0) return emptyMap()
        val shares = HashMap<String, Double>()
        for (line in lines) {
            val cells = splitCsv(line)
            fun cell(index: Int) = cells.getOrNull(index)?.trim().orEmpty()
            val issued = cell(issuedAt).toDoubleOrNull() ?: continue
            if (!issued.isFinite() || issued <= 0.0) continue
            val series = cell(seriesAt).uppercase(Locale.US)
            if (series !in SHARE_SERIES) continue
            if (deletedAt >= 0 && cell(deletedAt).equals("Y", ignoreCase = true)) continue
            val symbol = cell(symbolAt).uppercase(Locale.US)
            if (symbol.isEmpty() || (symbol in shares && series != "EQ")) continue
            shares[symbol] = issued
        }
        return shares
    }

    private val SHARE_SERIES = setOf("EQ", "BE", "BZ", "SM", "ST", "SZ")

    /** Splits one CSV line, honouring quoted cells that contain commas or doubled quotes. */
    internal fun splitCsv(line: String): List<String> {
        val cells = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && line.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { cells.add(cell.toString()); cell.setLength(0) }
                else -> cell.append(c)
            }
            i++
        }
        cells.add(cell.toString())
        return cells
    }

    private fun get(address: String): String = open(address) { it.bufferedReader().use { reader -> reader.readText() } }

    private fun <T> open(
        address: String,
        browser: Boolean = false,
        referer: String = "https://www.nseindia.com/all-reports",
        read: (InputStream) -> T,
    ): T {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            if (browser) {
                // nsearchives and BSE's downloads serve report files to browser-like requests only.
                setRequestProperty("User-Agent", BROWSER_AGENT)
                setRequestProperty("Referer", referer)
                setRequestProperty("Accept", "text/csv,application/gzip,application/octet-stream,*/*")
            } else {
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json,text/plain,*/*")
            }
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                // Read the short error body too, so its connection can be reused like any other.
                connection.errorStream?.use { it.readBytes() }
                throw HttpStatusException(status)
            }
            // No disconnect(): a fully read response hands its connection back to the system's pool, so a scan's
            // thousands of chart requests share a few connections. A new TLS connection per request left thousands
            // of closed sockets waiting to be freed, and the heap ran out during the BSE part of a long scan.
            return connection.inputStream.use(read)
        } catch (failure: IOException) {
            // A timed-out or broken connection must not go back to the pool.
            connection.disconnect()
            throw failure
        }
    }
}
