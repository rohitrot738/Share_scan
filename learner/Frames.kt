// The candles of every size 🎯 संभावना learns from and compares (learner/frames.py, learner/sambhavna.py): 1, 3, 5,
// 10, 15 and 30 minutes, 1 and 4 hours, and a week, next to the day that is the learning's base. Yahoo gives 1-minute
// bars for the last few days, 5-minute ones for the last 60 days and hourly ones for the last two years; the rest are
// built from them: 3 minutes from 1, 10, 15 and 30 minutes from 5, 4 hours from hourly ones split at 13:15 (09:15–13:15
// and 13:15–15:30), and a week as the five sessions to the close, so it never reads past the close and the phone could
// build the same from its daily chart.
//
// At each session's close every candle gets five measures from its own bars up to that close (learner/frames.py
// MEASURES): the close over the mean close of the last 20 bars (trend), the last 20 bars' high–low over the close
// (span), the mean volume of the last 5 bars over the last 50 (vol), where the close sits in the 20 bars' span (pos),
// and the change over the last 5 bars (last). A measure without enough bars is left blank.
package com.rohit.share_scan.sambhavna

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

object Frames {
    private val INDIA: ZoneId = ZoneId.of("Asia/Kolkata")
    private const val OPEN_MINUTE = 9 * 60 + 15

    /** 09:15 to 15:30: a bar starting outside it (a pre-open print, Muhurat trading) is left out. */
    const val SESSION_MINUTES = 375

    /** The candles the 1-, 5- and 60-minute bars give, in the order of the file's columns. */
    val INTRADAY: List<String> = listOf("m1", "m3", "m5", "m10", "m15", "m30", "h1", "h4")
    val MEASURES: List<String> = listOf("trend", "span", "vol", "pos", "last")

    fun columns(frame: String): List<String> = MEASURES.map { "${frame}_$it" }

    /** The weekly candle's columns, which the rows themselves carry. */
    val WEEKLY: List<String> = columns("w1")

    val HEADER: List<String> = listOf("symbol", "market", "day") + INTRADAY.flatMap(::columns)

    private const val TREND_BARS = 20
    private const val VOL_RECENT = 5
    private const val VOL_BARS = 50
    private const val LAST_BARS = 5
    private const val WEEK = 5

    private fun f(v: Double): String = if (!v.isFinite()) "" else String.format(Locale.US, "%.5g", v)

    private fun dayOf(bar: Intraday.Bar): Long = Instant.ofEpochSecond(bar.start).atZone(INDIA).toLocalDate().toEpochDay()

    private fun offset(bar: Intraday.Bar): Int {
        val t = Instant.ofEpochSecond(bar.start).atZone(INDIA).toLocalTime()
        return t.hour * 60 + t.minute - OPEN_MINUTE
    }

    /** [bars] joined into bars of [minutes] counted from 09:15 each session; bars outside the session left out. */
    fun bucket(bars: List<Intraday.Bar>, minutes: Int): List<Intraday.Bar> {
        val out = ArrayList<Intraday.Bar>()
        var key: Pair<Long, Int>? = null
        var start = 0L
        var high = 0.0
        var low = 0.0
        var close = 0.0
        var volume = 0.0
        for (bar in bars.sortedBy { it.start }) {
            val off = offset(bar)
            if (off < 0 || off >= SESSION_MINUTES) continue
            val k = dayOf(bar) to off / minutes
            if (k != key) {
                if (key != null) out += Intraday.Bar(start, high, low, close, volume)
                key = k
                start = bar.start
                high = bar.high
                low = bar.low
                volume = 0.0
            }
            high = max(high, bar.high)
            low = min(low, bar.low)
            close = bar.close
            volume += bar.volume
        }
        if (key != null) out += Intraday.Bar(start, high, low, close, volume)
        return out
    }

    /** The five measures at bar [i] of the arrays, from bars up to it: trend, span, vol, pos, last (NaN without enough bars). */
    fun measures(high: DoubleArray, low: DoubleArray, close: DoubleArray, volume: DoubleArray, i: Int): DoubleArray {
        val out = DoubleArray(MEASURES.size) { Double.NaN }
        if (i < 0 || i >= close.size) return out
        val c = close[i]
        if (i >= TREND_BARS - 1) {
            var sum = 0.0
            var hi = Double.NEGATIVE_INFINITY
            var lo = Double.POSITIVE_INFINITY
            for (k in i - TREND_BARS + 1..i) {
                sum += close[k]
                hi = max(hi, high[k])
                lo = min(lo, low[k])
            }
            out[0] = c / (sum / TREND_BARS) - 1.0
            out[1] = (hi - lo) / c
            out[3] = if (hi > lo) (c - lo) / (hi - lo) else Double.NaN
        }
        if (i >= VOL_BARS - 1) {
            var recent = 0.0
            var all = 0.0
            for (k in i - VOL_BARS + 1..i) {
                all += volume[k]
                if (k > i - VOL_RECENT) recent += volume[k]
            }
            out[2] = if (all > 0.0) (recent / VOL_RECENT) / (all / VOL_BARS) else Double.NaN
        }
        if (i >= LAST_BARS) out[4] = c / close[i - LAST_BARS] - 1.0
        return out
    }

    /** The weekly candle's measures at session [t]: blocks of five sessions ending at [t], [t] − 5, and so on. */
    fun weekly(high: DoubleArray, low: DoubleArray, close: DoubleArray, volume: DoubleArray, t: Int): DoubleArray {
        val blocks = min(VOL_BARS, (t + 1) / WEEK)
        if (blocks <= 0) return DoubleArray(MEASURES.size) { Double.NaN }
        val h = DoubleArray(blocks)
        val l = DoubleArray(blocks)
        val c = DoubleArray(blocks)
        val v = DoubleArray(blocks)
        for (j in 0 until blocks) {
            val end = t - WEEK * (blocks - 1 - j)
            var hi = Double.NEGATIVE_INFINITY
            var lo = Double.POSITIVE_INFINITY
            var vol = 0.0
            for (k in end - WEEK + 1..end) {
                hi = max(hi, high[k])
                lo = min(lo, low[k])
                vol += volume[k]
            }
            h[j] = hi
            l[j] = lo
            c[j] = close[end]
            v[j] = vol
        }
        return measures(h, l, c, v, blocks - 1)
    }

    /**
     * One line per session of the daily chart ([days], epoch days) that any bar falls in: the measures of every
     * intraday candle at that session's last bar, from [m1], [m5] and [h1] (1-, 5- and 60-minute bars), in
     * [HEADER]'s order without a line break.
     */
    fun lines(symbol: String, market: String, days: LongArray, m1: List<Intraday.Bar>, m5: List<Intraday.Bar>, h1: List<Intraday.Bar>): List<String> {
        val sources = mapOf(
            "m1" to (m1 to 1), "m3" to (m1 to 3), "m5" to (m5 to 5), "m10" to (m5 to 10), "m15" to (m5 to 15),
            "m30" to (m5 to 30), "h1" to (h1 to 60), "h4" to (h1 to 240),
        )
        val known = days.toHashSet()
        val byDay = sortedMapOf<Long, MutableMap<String, DoubleArray>>()
        for (frame in INTRADAY) {
            val (bars, minutes) = sources.getValue(frame)
            if (bars.isEmpty()) continue
            val b = bucket(bars, minutes)
            val high = DoubleArray(b.size) { b[it].high }
            val low = DoubleArray(b.size) { b[it].low }
            val close = DoubleArray(b.size) { b[it].close }
            val volume = DoubleArray(b.size) { b[it].volume }
            for (i in b.indices) {
                val d = dayOf(b[i])
                if (i + 1 < b.size && dayOf(b[i + 1]) == d) continue // not the session's last bar
                if (d !in known) continue
                byDay.getOrPut(d) { HashMap() }[frame] = measures(high, low, close, volume, i)
            }
        }
        return byDay.map { (d, frames) ->
            (listOf(symbol, market, d.toString()) + INTRADAY.flatMap { frame ->
                val m = frames[frame]
                MEASURES.indices.map { if (m == null) "" else f(m[it]) }
            }).joinToString(",")
        }
    }
}
