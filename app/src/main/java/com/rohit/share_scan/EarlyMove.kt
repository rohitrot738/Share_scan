package com.rohit.share_scan

import kotlin.math.max

/**
 * 🎯 संभावना's 🚀 उछाल शुरू: a share already 2–8% up in the morning, described by the four numbers the morning table
 * (learner/early.py) bands it by. The evening job's rows builder (learner/Intraday.kt) works them out from each past
 * session's 5-minute bars and the phone from today's forming daily bar, both with this code, so the table and the
 * phone mean the same thing by every number. Free of Android types so it can be unit tested.
 */
object EarlyMove {
    /** A share counts from this rise over the previous close. */
    const val FROM = 0.02

    /** The move the table is about: the day's high this far over the previous close. */
    const val JUMP = 0.08

    /** The evening learning's floor (median turnover a session, crore): the table learned from no thinner share. */
    const val MIN_TURNOVER_CR = 0.5

    /** Minutes after 09:15 at which the table took its snapshots: from 09:20, as its 5-minute bars allow. */
    val CHECKPOINTS: List<Int> = listOf(5, 10, 15, 20, 30, 45, 60, 90, 120, 180)

    data class Inputs(
        /** The price over the previous close, less one. */
        val rise: Double,
        /** Volume so far ÷ the mean volume of the 50 sessions to the previous close. */
        val pace: Double,
        /** The price under the day's high so far: 0 at the high, −0.02 for 2% under it. */
        val offHigh: Double,
        /** An 8% jump (high over the previous close) fell in the 60 sessions to the previous close. */
        val jumper: Boolean,
        /** 2% to under 8% up, never 8% up so far today, not locked at a limit, the 50-session volume known. */
        val candidate: Boolean,
    )

    /** The four numbers of a share at [price] (day's [high], [low] and [volume] so far); null without a usable close. */
    fun inputs(prevClose: Double, price: Double, high: Double, low: Double, volume: Double, vol50: Double, spikes60: Int): Inputs? {
        if (!prevClose.isFinite() || !price.isFinite() || prevClose <= 0.0 || price <= 0.0) return null
        if (!high.isFinite() || !low.isFinite() || high <= 0.0 || low <= 0.0) return null
        val top = maxOf(high, price)
        val rise = price / prevClose - 1.0
        val known = vol50.isFinite() && vol50 > 0.0 && volume.isFinite() && volume >= 0.0
        val pace = if (known) volume / vol50 else Double.NaN
        val candidate = known && rise >= FROM && rise < JUMP && top / prevClose - 1.0 < JUMP && top > low
        return Inputs(rise, pace, price / top - 1.0, spikes60 > 0, candidate)
    }

    /** The mean volume of the 50 sessions to session [t] (fewer at the chart's start), as the rows builder has it. */
    fun vol50(volume: DoubleArray, t: Int): Double {
        if (t < 0 || t >= volume.size) return Double.NaN
        var sum = 0.0
        var n = 0
        for (i in max(0, t - 49)..t) {
            sum += volume[i]
            n++
        }
        return sum / n
    }

    /** The sessions in the 60 to session [t] whose high was 8% or more over the close before. */
    fun spikes60(close: DoubleArray, high: DoubleArray, t: Int): Int {
        var count = 0
        for (i in max(1, t - 59)..t) if (high[i] / close[i - 1] - 1.0 >= JUMP) count++
        return count
    }

    /** The latest checkpoint at or before [minutesSinceOpen] minutes after 09:15; null before the first. */
    fun checkpoint(minutesSinceOpen: Double): Int? = CHECKPOINTS.lastOrNull { it <= minutesSinceOpen }

    /** The band [value] falls in: how many of the rising [edges] are at or below it. */
    fun band(value: Double, edges: List<Double>): Int = edges.count { value >= it }
}
