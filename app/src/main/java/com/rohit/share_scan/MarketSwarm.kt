package com.rohit.share_scan

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The बाज़ार strip's dots: every share on an axis from −range to +range % by today's move, the axis cut into bins one
 * dot wide; within a bin gainers stack upward and losers downward, the smallest move nearest the axis. Free of Android
 * types so it can be unit tested.
 */
object MarketSwarm {
    /** A dot: [x] across the axis (0 = −range, 1 = +range), at a bin's centre; [level] 1, 2, … up, −1, −2, … down, 0 flat. */
    data class Slot(val x: Float, val level: Int)

    private const val MIN_RANGE = 2.0
    private const val MAX_RANGE = 10.0

    /** The axis's half width: the 95th percentile of |[changes]| rounded up to a whole percent, between 2 and 10. */
    fun range(changes: List<Double>): Double {
        if (changes.isEmpty()) return MIN_RANGE
        val sorted = changes.map { abs(it) }.sorted()
        val p95 = sorted[(ceil(0.95 * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)]
        return ceil(p95).coerceIn(MIN_RANGE, MAX_RANGE)
    }

    /** Each of [changes]' dot, in the same order; a move beyond [range] sits in the end bin; stacks stop at [maxLevel]. */
    fun layout(changes: List<Double>, range: Double, bins: Int, maxLevel: Int): List<Slot> {
        val binOf = IntArray(changes.size) { i ->
            val x = (changes[i].coerceIn(-range, range) + range) / (2 * range)
            floor(x * bins).toInt().coerceIn(0, bins - 1)
        }
        val levels = IntArray(changes.size)
        changes.indices.groupBy { binOf[it] }.values.forEach { inBin ->
            inBin.filter { changes[it] > 0.0 }.sortedBy { changes[it] }
                .forEachIndexed { rank, i -> levels[i] = minOf(rank + 1, maxLevel) }
            inBin.filter { changes[it] < 0.0 }.sortedBy { -changes[it] }
                .forEachIndexed { rank, i -> levels[i] = -minOf(rank + 1, maxLevel) }
        }
        return changes.indices.map { Slot((binOf[it] + 0.5f) / bins, levels[it]) }
    }
}
