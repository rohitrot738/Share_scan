package com.rohit.share_scan

/**
 * Every F&O share's day for the बाज़ार screen's lines: the 5-minute closes Yahoo's spark gives at open
 * ([LiveQuotes.parseSparkLines]), then each minute's price added as it comes. Free of Android types so it can be unit
 * tested.
 */
object MarketSeries {
    /** A price this close (seconds) to the line's last replaces it: one point a minute at most. */
    private const val SAME_MINUTE_S = 60L

    /** Lines whose newest point is older than this (seconds) are read again in market hours. */
    private const val STALE_S = 600L

    /** A price at [at] (epoch seconds). */
    data class Point(val at: Long, val price: Double)

    /** A share's day: the previous session's close and its prices so far, oldest first. */
    data class Line(val previousClose: Double, val points: List<Point>)

    /** [line] with [price] at [at] (epoch seconds) added; one within a minute of the last replaces it; an older one is ignored. */
    fun append(line: Line, at: Long, price: Double): Line {
        val last = line.points.lastOrNull() ?: return line.copy(points = listOf(Point(at, price)))
        if (at <= last.at || !price.isFinite() || price <= 0.0) return line
        val kept = if (at - last.at < SAME_MINUTE_S) line.points.dropLast(1) else line.points
        return line.copy(points = kept + Point(at, price))
    }

    /**
     * [line] with a live feed's [price] at [at] (epoch seconds), which comes every few seconds: one in the same minute
     * as the last point replaces it, one in a later minute adds a point, so the line keeps a point a minute and its end
     * follows the price; an older one is ignored.
     */
    fun tick(line: Line, at: Long, price: Double): Line {
        val last = line.points.lastOrNull() ?: return line.copy(points = listOf(Point(at, price)))
        if (at <= last.at || !price.isFinite() || price <= 0.0) return line
        val kept = if (at / 60L == last.at / 60L) line.points.dropLast(1) else line.points
        return line.copy(points = kept + Point(at, price))
    }

    /**
     * True when the lines must be read (again): none yet, or in market hours ([open]) their newest point is older than
     * ten minutes or from another day (IST) than [nowS].
     */
    fun stale(lines: Map<String, Line>, nowS: Long, open: Boolean): Boolean {
        val newest = lines.values.mapNotNull { it.points.lastOrNull()?.at }.maxOrNull() ?: return true
        if (!open) return false
        return nowS - newest > STALE_S || MarketClock.dayOf(newest) != MarketClock.dayOf(nowS)
    }

    /**
     * The shares whose lines to read now: all of [symbols] when the lines are [stale], else those without a line once
     * [RETRY_S] has passed since the last try ([lastTryS]): a chunk Yahoo refused (often a 429 right after the boards'
     * opening reads) is asked again a couple of minutes later instead of never.
     */
    fun toRead(symbols: Collection<String>, lines: Map<String, Line>, stale: Boolean, lastTryS: Long, nowS: Long): List<String> {
        if (stale) return symbols.toList()
        if (nowS - lastTryS < RETRY_S) return emptyList()
        return symbols.filter { it !in lines }
    }

    /** How long (seconds) a share without a line waits before it is asked again. */
    private const val RETRY_S = 120L

    /** The narrowest time axis (seconds): one 5-minute step, so a lone first point is not stretched across the screen. */
    private const val MIN_SPAN_S = 300L

    /**
     * The lines' time axis (epoch seconds): from 9:15 (IST) of [firstAt]'s day, or [firstAt] if earlier, to [lastAt],
     * the newest price, so the lines always end at the screen's "now" line; at least [MIN_SPAN_S] wide.
     */
    fun window(firstAt: Long, lastAt: Long): Pair<Long, Long> {
        val start = if (firstAt > 0L) {
            MarketClock.dayOf(firstAt).atTime(MarketClock.OPEN).atZone(MarketClock.INDIA).toEpochSecond().coerceAtMost(firstAt)
        } else {
            0L
        }
        return start to maxOf(lastAt, start + MIN_SPAN_S)
    }

    /** Today's move of [line]'s last price, in percent of the previous close; null without a price. */
    fun change(line: Line): Double? = line.points.lastOrNull()?.let { (it.price / line.previousClose - 1.0) * 100.0 }
}
