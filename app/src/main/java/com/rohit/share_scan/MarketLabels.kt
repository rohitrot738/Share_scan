package com.rohit.share_scan

import kotlin.math.ceil
import kotlin.math.floor

/**
 * Where a lit sector's name tags sit on बाज़ार ([MarketLinesView]): one per share, beside its line's end, in the lines'
 * order from top to bottom, never overlapping and never outside the plot. Free of Android types so it can be unit
 * tested.
 */
object MarketLabels {
    /** A share's tag to place: its [change] today (%) and the height [y] its line ends at. */
    class Item(val symbol: String, val change: Double, val y: Float)

    /** A placed tag: its line's end at [lineY], the tag's centre at [y]. */
    class Placed(val symbol: String, val change: Double, val lineY: Float, val y: Float)

    /**
     * Tags [height] tall for [items] between [top] and [bottom], sorted top to bottom, each centred as near its line's
     * end as the others allow. When more items than fit, the highest and lowest movers today (half each, the extra one
     * to the highest); the rest get none.
     */
    fun place(items: List<Item>, top: Float, bottom: Float, height: Float): List<Placed> {
        if (height <= 0f || bottom - top < height) return emptyList()
        val fit = floor((bottom - top) / height).toInt()
        val chosen = if (items.size <= fit) {
            items
        } else {
            val byMove = items.sortedByDescending { it.change }
            val high = ceil(fit / 2.0).toInt()
            byMove.take(high) + byMove.takeLast(fit - high)
        }
        val sorted = chosen.sortedWith(compareBy<Item> { it.y }.thenByDescending { it.change })
        val lowest = top + height / 2f
        val highest = bottom - height / 2f
        val ys = FloatArray(sorted.size) { sorted[it].y.coerceIn(lowest, highest) }
        // Down the list, each tag at least a tag below the one above; then up, so the last stays inside.
        for (i in 1 until ys.size) ys[i] = maxOf(ys[i], ys[i - 1] + height)
        if (ys.isNotEmpty() && ys.last() > highest) {
            ys[ys.lastIndex] = highest
            for (i in ys.lastIndex - 1 downTo 0) ys[i] = minOf(ys[i], ys[i + 1] - height)
        }
        return sorted.mapIndexed { i, item -> Placed(item.symbol, item.change, item.y, ys[i]) }
    }
}
