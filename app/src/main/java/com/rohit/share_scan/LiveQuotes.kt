package com.rohit.share_scan

import org.json.JSONObject

/** A share's latest price from Yahoo, the session's previous close, and when the price was made ([at], epoch millis). */
data class LiveQuote(val price: Double, val previousClose: Double, val at: Long) {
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

    /** The quote in a Yahoo chart answer's meta; null without a price, a previous close or a time. */
    fun parse(json: String): LiveQuote? {
        val meta = JSONObject(json).optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0)?.optJSONObject("meta")
            ?: return null
        fun positive(name: String) = meta.optDouble(name).takeIf { it.isFinite() && it > 0.0 }
        val price = positive("regularMarketPrice") ?: return null
        val close = positive("chartPreviousClose") ?: positive("previousClose") ?: return null
        val at = meta.optLong("regularMarketTime").takeIf { it > 0L } ?: return null
        return LiveQuote(price, close, at * 1000L)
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
