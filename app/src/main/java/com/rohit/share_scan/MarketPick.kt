package com.rohit.share_scan

import kotlin.math.sqrt

/**
 * Which share a tap on बाज़ार lands on: the line passing nearest the finger. A bar row is a line across the bars, so the
 * same rule picks bars (rows are a few pixels tall; a finger covers several). Free of Android types so it can be unit
 * tested.
 */
object MarketPick {
    /** A share's line on screen: the x and y of each point, oldest first. */
    class Trace(val symbol: String, val xs: FloatArray, val ys: FloatArray)

    /** The share whose line passes nearest ([x], [y]), no farther than [reach]; null when none does. */
    fun nearest(traces: List<Trace>, x: Float, y: Float, reach: Float): String? {
        var best: String? = null
        var bestDistance = reach
        for (trace in traces) {
            val distance = distance(trace, x, y)
            if (distance <= bestDistance) {
                best = trace.symbol
                bestDistance = distance
            }
        }
        return best
    }

    /**
     * The [preferred] share (a lit sector's) whose line passes nearest ([x], [y]) within [reach]; when none does, the
     * nearest of [others].
     */
    fun nearest(preferred: List<Trace>, others: List<Trace>, x: Float, y: Float, reach: Float): String? =
        nearest(preferred, x, y, reach) ?: nearest(others, x, y, reach)

    /** How far ([x], [y]) is from [trace]'s nearest segment (or its only point). */
    private fun distance(trace: Trace, x: Float, y: Float): Float {
        val n = minOf(trace.xs.size, trace.ys.size)
        if (n == 0) return Float.MAX_VALUE
        if (n == 1) return hypot(x - trace.xs[0], y - trace.ys[0])
        var nearest = Float.MAX_VALUE
        for (i in 1 until n) {
            val ax = trace.xs[i - 1]
            val ay = trace.ys[i - 1]
            val dx = trace.xs[i] - ax
            val dy = trace.ys[i] - ay
            val length = dx * dx + dy * dy
            val t = if (length == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / length).coerceIn(0f, 1f)
            nearest = minOf(nearest, hypot(x - (ax + t * dx), y - (ay + t * dy)))
        }
        return nearest
    }

    private fun hypot(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)
}
