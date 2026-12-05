package com.rohit.share_scan

import org.json.JSONObject
import java.net.URLEncoder

/**
 * A share's latest price from Yahoo, the session's previous close, and when the price was made ([at], epoch millis);
 * with the session's high and low so far when Yahoo gives them (the Order Block screen's boards), and the shares
 * traded so far today ([volume], the बाज़ार screen's buyers and sellers).
 */
data class LiveQuote(
    val price: Double,
    val previousClose: Double,
    val at: Long,
    val dayHigh: Double? = null,
    val dayLow: Double? = null,
    val volume: Long? = null,
) {
    /** Today's move, in percent of the previous close. */
    val change: Double get() = (price / previousClose - 1.0) * 100.0
}

/**
 * Live prices while the app is on the screen in market hours: read from Yahoo's chart answer ([parse]), laid over the
 * scan's rows for the price and today's move only ([applyTo], [overlay]) so the list keeps its order and scores, and
 * dropped once [FRESH_MS] old. Free of Android types so it can be unit tested.
 */
object LiveQuotes {
    /** A price older than this is no longer shown as live (the connection is gone, or Yahoo stopped answering). */
    const val FRESH_MS = 120_000L

    /** Shares asked for in one round: Yahoo answers about six requests a second. */
    const val MAX_SYMBOLS = 30

    /** Shares in one spark request ([sparkAddress]): a round of [MAX_SYMBOLS] takes three. */
    const val SPARK_SYMBOLS = 10

    /** The quote in a Yahoo chart answer's meta; null without a price, a previous close or a time. */
    fun parse(json: String): LiveQuote? {
        val meta = JSONObject(json).optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0)?.optJSONObject("meta")
            ?: return null
        return quoteOf(meta)
    }

    /**
     * Yahoo's spark answer, several shares' one-day charts in one (each about 300 bytes, where a share's own chart is
     * 1.3 KB and a request of its own): each share's quote by its Yahoo ticker; a share without a price is left out.
     */
    fun parseSpark(json: String): Map<String, LiveQuote> {
        val result = JSONObject(json).optJSONObject("spark")?.optJSONArray("result") ?: return emptyMap()
        val quotes = LinkedHashMap<String, LiveQuote>()
        for (i in 0 until result.length()) {
            val item = result.optJSONObject(i) ?: continue
            val ticker = item.optString("symbol").ifEmpty { null } ?: continue
            val meta = item.optJSONArray("response")?.optJSONObject(0)?.optJSONObject("meta") ?: continue
            quoteOf(meta)?.let { quotes[ticker] = it }
        }
        return quotes
    }

    /** The spark request for [tickers] (at most [SPARK_SYMBOLS]), each escaped: "M&M.NS" would end the list early. */
    fun sparkAddress(tickers: List<String>): String =
        "https://query1.finance.yahoo.com/v7/finance/spark?symbols=" +
            tickers.joinToString(",") { URLEncoder.encode(it, "UTF-8") } + "&range=1d&interval=1d"

    /** The spark request for [tickers]' day at 5-minute steps ([parseSparkLines]); escaped as [sparkAddress]. */
    fun sparkLinesAddress(tickers: List<String>): String =
        "https://query1.finance.yahoo.com/v7/finance/spark?symbols=" +
            tickers.joinToString(",") { URLEncoder.encode(it, "UTF-8") } + "&range=1d&interval=5m"

    /**
     * Each share's day from a 5-minute spark answer, by Yahoo ticker: the previous close and the closes at each step
     * (a step without a close is skipped). A share without a previous close or any close is left out.
     */
    fun parseSparkLines(json: String): Map<String, MarketSeries.Line> {
        val result = JSONObject(json).optJSONObject("spark")?.optJSONArray("result") ?: return emptyMap()
        val lines = LinkedHashMap<String, MarketSeries.Line>()
        for (i in 0 until result.length()) {
            val item = result.optJSONObject(i) ?: continue
            val ticker = item.optString("symbol").ifEmpty { null } ?: continue
            val response = item.optJSONArray("response")?.optJSONObject(0) ?: continue
            val meta = response.optJSONObject("meta") ?: continue
            val previous = meta.optDouble("chartPreviousClose").takeIf { it.isFinite() && it > 0.0 }
                ?: meta.optDouble("previousClose").takeIf { it.isFinite() && it > 0.0 } ?: continue
            val times = response.optJSONArray("timestamp") ?: continue
            val closes = response.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close") ?: continue
            val points = ArrayList<MarketSeries.Point>()
            for (k in 0 until minOf(times.length(), closes.length())) {
                val at = times.optLong(k).takeIf { it > 0L } ?: continue
                val close = closes.optDouble(k).takeIf { !closes.isNull(k) && it.isFinite() && it > 0.0 } ?: continue
                points += MarketSeries.Point(at, close)
            }
            if (points.isNotEmpty()) lines[ticker] = MarketSeries.Line(previous, points)
        }
        return lines
    }

    private fun quoteOf(meta: JSONObject): LiveQuote? {
        fun positive(name: String) = meta.optDouble(name).takeIf { it.isFinite() && it > 0.0 }
        val price = positive("regularMarketPrice") ?: return null
        val close = positive("chartPreviousClose") ?: positive("previousClose") ?: return null
        val at = meta.optLong("regularMarketTime").takeIf { it > 0L } ?: return null
        val volume = meta.optLong("regularMarketVolume").takeIf { it > 0L }
        return LiveQuote(price, close, at * 1000L, positive("regularMarketDayHigh"), positive("regularMarketDayLow"), volume)
    }

    fun isFresh(quote: LiveQuote, now: Long): Boolean = now - quote.at < FRESH_MS

    /** [stock] with [quote]'s price and today's move, marked live; [stock] itself when there is no fresh quote. */
    fun applyTo(stock: ScanResult, quote: LiveQuote?, now: Long): ScanResult {
        if (quote == null || !isFresh(quote, now)) return stock
        return stock.copy(price = quote.price, change1d = quote.change, live = true)
    }

    /** [rows] in the same order, those with a fresh quote copied with it; [rows] itself when none has one. */
    fun overlay(rows: List<RankedStock>, quotes: Map<String, LiveQuote>, now: Long): List<RankedStock> {
        if (quotes.isEmpty()) return rows
        var changed = false
        val out = rows.map { row ->
            val stock = applyTo(row.stock, quotes[row.stock.symbol], now)
            if (stock === row.stock) {
                row
            } else {
                changed = true
                row.copy(stock = stock)
            }
        }
        return if (changed) out else rows
    }

    /** The shares to ask for: those on the screen first, then the watchlist's, each once, at most [MAX_SYMBOLS]. */
    fun pick(visible: List<String>, watchlist: Collection<String>): List<String> =
        (visible.asSequence() + watchlist.asSequence()).distinct().take(MAX_SYMBOLS).toList()
}
