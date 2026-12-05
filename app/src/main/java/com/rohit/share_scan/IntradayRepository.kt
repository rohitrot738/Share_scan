package com.rohit.share_scan

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * The latest session's 5-minute candles from Yahoo's chart, as the scan reads its daily ones, turned into an intraday
 * call ([IntradayPlan]). Each stock's answer is kept for [FRESH_MS], so the detail sheet and the intraday list share
 * one request; requests are paced like the scan's, and a 429 pauses them all.
 */
object IntradayRepository {
    private const val USER_AGENT = "ShareScan/1.0 (Android)"
    private const val FRESH_MS = 60_000L
    private const val RATE_LIMIT_PAUSE_MS = 5_000L
    private const val HTTP_TOO_MANY_REQUESTS = 429
    private val yahoo = RateGate(burst = 20, perSecond = 6.0)
    private val kept = ConcurrentHashMap<String, Pair<Long, Answer>>()
    private val keptDaily = ConcurrentHashMap<String, Pair<Long, List<IntradayPlan.Candle>>>()
    private const val DAILY_FRESH_MS = 30 * 60_000L

    /** What Yahoo gave: the call, or null when its candles hold no opening range (no trading yet, or ever). */
    class Answer(val plan: IntradayPlan?)

    fun ticker(stock: ScanResult): String = when (stock.market) {
        Market.NSE, Market.NSE_SME -> "${stock.symbol}.NS"
        Market.BSE -> "${stock.bseCode.ifBlank { stock.symbol }}.BO"
    }

    /** [stock]'s intraday call; null when Yahoo did not answer, or [isStopped] turned true while waiting. */
    fun plan(stock: ScanResult, isStopped: () -> Boolean = { false }, now: Long = System.currentTimeMillis()): Answer? {
        val ticker = ticker(stock)
        kept[ticker]?.let { (at, answer) -> if (now - at < FRESH_MS) return answer }
        repeat(2) {
            if (!yahoo.acquire(isStopped)) return null
            val body = try {
                get("https://query1.finance.yahoo.com/v8/finance/chart/$ticker?range=1d&interval=5m")
            } catch (limited: HttpStatus) {
                if (limited.status != HTTP_TOO_MANY_REQUESTS) return null
                yahoo.pause(RATE_LIMIT_PAUSE_MS)
                null
            } catch (_: IOException) {
                return null
            } ?: return@repeat
            val answer = runCatching { Answer(IntradayPlan.of(candles(body))) }.getOrNull() ?: return null
            kept[ticker] = now to answer
            return answer
        }
        return null
    }

    /**
     * [stock]'s daily candles of the last six months, for the trade window's smart-money zones ([SmartMoney]) and its
     * odds ([TimeMachine]); kept [DAILY_FRESH_MS]. Null when Yahoo did not answer.
     */
    fun daily(stock: ScanResult, isStopped: () -> Boolean = { false }, now: Long = System.currentTimeMillis()): List<IntradayPlan.Candle>? {
        val ticker = ticker(stock)
        keptDaily[ticker]?.let { (at, candles) -> if (now - at < DAILY_FRESH_MS) return candles }
        repeat(2) {
            if (!yahoo.acquire(isStopped)) return null
            val body = try {
                get("https://query1.finance.yahoo.com/v8/finance/chart/$ticker?range=6mo&interval=1d")
            } catch (limited: HttpStatus) {
                if (limited.status != HTTP_TOO_MANY_REQUESTS) return null
                yahoo.pause(RATE_LIMIT_PAUSE_MS)
                null
            } catch (_: IOException) {
                return null
            } ?: return@repeat
            val candles = runCatching { candles(body) }.getOrNull() ?: return null
            keptDaily[ticker] = now to candles
            return candles
        }
        return null
    }

    /** The latest session as Yahoo's one-minute chart gives it: the latest price ([LiveQuotes]) and the candles. */
    class Session(val quote: LiveQuote?, val candles: List<IntradayPlan.Candle>)

    /** A one-minute chart answer read as a [Session]; a missing price leaves [Session.quote] null. */
    internal fun sessionOf(json: String): Session = Session(runCatching { LiveQuotes.parse(json) }.getOrNull(), candles(json))

    /**
     * [stock]'s one-minute candles of the latest session, for the Order Flow tab's estimated footprint
     * ([OrderFlowBars.estimate]); kept [MINUTES_FRESH_MS]. Null when Yahoo did not answer.
     */
    fun minutes(stock: ScanResult, isStopped: () -> Boolean = { false }, now: Long = System.currentTimeMillis()): List<IntradayPlan.Candle>? =
        session(stock, MINUTES_FRESH_MS, now, isStopped)?.candles

    /**
     * [stock]'s latest session from one request: its live price and its one-minute candles, for the detail's live
     * price, its "आज" chart and the Order Flow tab. One read is kept [maxAgeMs]. Null when Yahoo did not answer.
     */
    fun session(
        stock: ScanResult,
        maxAgeMs: Long = MINUTES_FRESH_MS,
        now: Long = System.currentTimeMillis(),
        isStopped: () -> Boolean = { false },
    ): Session? {
        val ticker = ticker(stock)
        keptSessions[ticker]?.let { (at, session) -> if (now - at < maxAgeMs) return session }
        val body = fetch("https://query1.finance.yahoo.com/v8/finance/chart/$ticker?range=1d&interval=1m", isStopped) ?: return null
        val session = runCatching { sessionOf(body) }.getOrNull() ?: return null
        keptSessions[ticker] = now to session
        return session
    }

    /**
     * [stock]'s latest session as one daily candle (its open, high, low and close) with its quote, for the Order Block
     * screen's opening read ([OrderBlockFeed]); kept [DAY_FRESH_MS]. Null when Yahoo did not answer or gave no candle.
     */
    fun day(stock: ScanResult, isStopped: () -> Boolean = { false }, now: Long = System.currentTimeMillis()): Session? {
        val ticker = ticker(stock)
        keptDays[ticker]?.let { (at, session) -> if (now - at < DAY_FRESH_MS) return session }
        val body = fetch("https://query1.finance.yahoo.com/v8/finance/chart/$ticker?range=1d&interval=1d", isStopped) ?: return null
        val session = runCatching { sessionOf(body) }.getOrNull()?.takeIf { it.candles.isNotEmpty() } ?: return null
        keptDays[ticker] = now to session
        session.quote?.let { keptQuotes[ticker] = now to it }
        return session
    }

    /**
     * [stock]'s live price alone, for a share [quotes] did not get from the spark: the smallest chart Yahoo gives (one
     * daily candle), kept [maxAgeMs]. Null when Yahoo did not answer or gave no price.
     */
    fun quote(stock: ScanResult, maxAgeMs: Long = QUOTE_FRESH_MS, now: Long = System.currentTimeMillis()): LiveQuote? {
        val ticker = ticker(stock)
        keptQuotes[ticker]?.let { (at, quote) -> if (now - at < maxAgeMs) return quote }
        val body = fetch("https://query1.finance.yahoo.com/v8/finance/chart/$ticker?range=1d&interval=1d") ?: return null
        val quote = runCatching { LiveQuotes.parse(body) }.getOrNull() ?: return null
        keptQuotes[ticker] = now to quote
        return quote
    }

    /**
     * Live prices of [stocks] for the list's cards and the watchlist, by the app's symbol: Yahoo's spark, up to
     * [LiveQuotes.SPARK_SYMBOLS] shares in one request ([LiveQuotes.parseSpark]), each kept [maxAgeMs]. A share the
     * spark did not carry (or a spark that failed) is asked for alone ([quote]); one Yahoo did not answer for is left out.
     */
    fun quotes(stocks: List<ScanResult>, maxAgeMs: Long = QUOTE_FRESH_MS, now: Long = System.currentTimeMillis()): Map<String, LiveQuote> {
        val quotes = HashMap<String, LiveQuote>()
        val asked = LinkedHashMap<String, ScanResult>()
        for (stock in stocks) {
            val ticker = ticker(stock)
            val kept = keptQuotes[ticker]?.takeIf { (at, _) -> now - at < maxAgeMs }?.second
            if (kept != null) quotes[stock.symbol] = kept else asked[ticker] = stock
        }
        for (chunk in asked.keys.chunked(LiveQuotes.SPARK_SYMBOLS)) {
            val spark = fetch(LiveQuotes.sparkAddress(chunk))?.let { runCatching { LiveQuotes.parseSpark(it) }.getOrNull() }.orEmpty()
            for (ticker in chunk) {
                val stock = asked.getValue(ticker)
                val quote = spark[ticker]?.also { keptQuotes[ticker] = now to it } ?: quote(stock, maxAgeMs, now)
                if (quote != null) quotes[stock.symbol] = quote
            }
        }
        return quotes
    }

    /**
     * Each of [tickers]' day at 5-minute steps for the बाज़ार screen's lines ([LiveQuotes.parseSparkLines]): one paced
     * spark request per [LiveQuotes.SPARK_SYMBOLS] tickers, reporting the tickers done to [progress]. A ticker Yahoo
     * did not answer for is left out.
     */
    fun lines(tickers: List<String>, progress: (Int) -> Unit = {}): Map<String, MarketSeries.Line> {
        val lines = HashMap<String, MarketSeries.Line>()
        var done = 0
        for (chunk in tickers.chunked(LiveQuotes.SPARK_SYMBOLS)) {
            fetch(LiveQuotes.sparkLinesAddress(chunk))?.let { body ->
                runCatching { LiveQuotes.parseSparkLines(body) }.getOrNull()?.let { lines.putAll(it) }
            }
            done += chunk.size
            progress(done)
        }
        return lines
    }

    /** An index's live level (Nifty 50 is "^NSEI") from one spark request, kept [maxAgeMs]; null when Yahoo did not answer. */
    fun indexQuote(ticker: String, maxAgeMs: Long, now: Long = System.currentTimeMillis()): LiveQuote? {
        keptQuotes[ticker]?.let { (at, quote) -> if (now - at < maxAgeMs) return quote }
        val quote = fetch(LiveQuotes.sparkAddress(listOf(ticker)))
            ?.let { runCatching { LiveQuotes.parseSpark(it) }.getOrNull() }?.get(ticker) ?: return null
        keptQuotes[ticker] = now to quote
        return quote
    }

    /** One paced Yahoo request, tried twice; a 429 pauses every request. Null on another error or when stopped. */
    private fun fetch(address: String, isStopped: () -> Boolean = { false }): String? {
        repeat(2) {
            if (!yahoo.acquire(isStopped)) return null
            try {
                return get(address)
            } catch (limited: HttpStatus) {
                if (limited.status != HTTP_TOO_MANY_REQUESTS) return null
                yahoo.pause(RATE_LIMIT_PAUSE_MS)
            } catch (_: IOException) {
                return null
            }
        }
        return null
    }

    private val keptSessions = ConcurrentHashMap<String, Pair<Long, Session>>()
    private const val MINUTES_FRESH_MS = 45_000L
    private val keptQuotes = ConcurrentHashMap<String, Pair<Long, LiveQuote>>()
    private val keptDays = ConcurrentHashMap<String, Pair<Long, Session>>()
    private const val DAY_FRESH_MS = 60_000L
    private const val QUOTE_FRESH_MS = 10_000L

    /**
     * [ticker]'s 5-minute candles reaching back to [since] (epoch seconds), for the paper account ([PaperStore]):
     * the latest session's, the last five days', or the last month's (the oldest Yahoo keeps 5-minute candles for).
     * Kept [RECENT_FRESH_MS]. Null when Yahoo did not answer.
     */
    fun recent(ticker: String, since: Long, now: Long = System.currentTimeMillis(), isStopped: () -> Boolean = { false }): List<IntradayPlan.Candle>? {
        val days = java.time.temporal.ChronoUnit.DAYS.between(MarketClock.dayOf(since), MarketClock.now(now).toLocalDate())
        val range = when {
            days <= 0 -> "1d"
            days <= 5 -> "5d"
            else -> "1mo"
        }
        val key = "$ticker/$range"
        keptRecent[key]?.let { (at, candles) -> if (now - at < RECENT_FRESH_MS) return candles }
        repeat(2) {
            if (!yahoo.acquire(isStopped)) return null
            val body = try {
                get("https://query1.finance.yahoo.com/v8/finance/chart/$ticker?range=$range&interval=5m")
            } catch (limited: HttpStatus) {
                if (limited.status != HTTP_TOO_MANY_REQUESTS) return null
                yahoo.pause(RATE_LIMIT_PAUSE_MS)
                null
            } catch (_: IOException) {
                return null
            } ?: return@repeat
            val candles = runCatching { candles(body) }.getOrNull() ?: return null
            keptRecent[key] = now to candles
            return candles
        }
        return null
    }

    private val keptRecent = ConcurrentHashMap<String, Pair<Long, List<IntradayPlan.Candle>>>()
    private const val RECENT_FRESH_MS = 20_000L

    /** The candles in a Yahoo chart answer; a candle with a missing price is left out. */
    internal fun candles(json: String): List<IntradayPlan.Candle> {
        val chart = JSONObject(json).getJSONObject("chart").optJSONArray("result")?.optJSONObject(0) ?: return emptyList()
        val stamps = chart.optJSONArray("timestamp") ?: return emptyList()
        val quote = chart.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0) ?: return emptyList()
        fun value(name: String, i: Int): Double? =
            quote.optJSONArray(name)?.takeUnless { it.isNull(i) }?.optDouble(i)?.takeIf { it.isFinite() }
        return (0 until stamps.length()).mapNotNull { i ->
            val open = value("open", i) ?: return@mapNotNull null
            val high = value("high", i) ?: return@mapNotNull null
            val low = value("low", i) ?: return@mapNotNull null
            val close = value("close", i) ?: return@mapNotNull null
            IntradayPlan.Candle(stamps.optLong(i), open, high, low, close, value("volume", i) ?: 0.0)
        }
    }

    private class HttpStatus(val status: Int) : IOException("HTTP $status")

    private fun get(address: String): String {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json,text/plain,*/*")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                connection.errorStream?.use { it.readBytes() }
                throw HttpStatus(status)
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } catch (failure: IOException) {
            connection.disconnect()
            throw failure
        }
    }
}
