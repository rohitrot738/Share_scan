package com.rohit.share_scan

import kotlin.math.ceil

/**
 * The बाज़ार screen at one moment, from every F&O share's move today, line and flow ([MarketFlow]): the counts of
 * shares up and down, sectors ranked by their mean move, the leading and lagging sector, the swarm's axis
 * ([MarketSwarm.range]), the shares ringed at each end, where buyers and sellers are going, and the lines' % range.
 * Free of Android types so it can be unit tested.
 */
data class MarketSnapshot(
    /** By today's move, highest first. */
    val shares: List<Share>,
    /** By mean move, highest first. */
    val sectors: List<Sector>,
    val bullish: Int,
    val bearish: Int,
    /** Of the shares that moved, the share up (0..1). */
    val breadth: Float,
    /** Null with fewer than two sectors. */
    val leading: Sector?,
    val lagging: Sector?,
    val range: Double,
    val ringed: Set<String>,
    val buyers: List<Sector>,
    val sellers: List<Sector>,
    val buyShares: List<String>,
    val sellShares: List<String>,
    val flowReady: Boolean,
    /** Nifty 50's move today (%), when Yahoo gave it. */
    val nifty: Double?,
    /** The lines' % range, outliers clipped. */
    val lineLow: Double,
    val lineHigh: Double,
    /** The lines' first and last point (epoch seconds); 0 without lines. */
    val firstAt: Long,
    val lastAt: Long,
) {
    /**
     * A share: its [sector] name ([FnoSectors]), today's [change] (%), its [line] when read, its net [flow] (₹), and the
     * [price] the change is from.
     */
    data class Share(val symbol: String, val sector: String, val change: Double, val line: MarketSeries.Line?, val flow: Double, val price: Double)

    /** A sector: its mean [change], shares [up] and [down], net [flow], and its [symbols] by move, highest first. */
    data class Sector(val name: String, val change: Double, val up: Int, val down: Int, val flow: Double, val symbols: List<String>)

    companion object {
        private const val RINGS = 3
        private const val SIDE_SECTORS = 3
        private const val SIDE_SHARES = 5
        private const val MIN_SPAN = 1.0

        val EMPTY: MarketSnapshot = of(emptyList(), null, false)

        fun of(shares: List<Share>, nifty: Double?, flowReady: Boolean): MarketSnapshot {
            val ranked = shares.sortedWith(compareByDescending<Share> { it.change }.thenBy { it.symbol })
            val bullish = ranked.count { it.change > 0.0 }
            val bearish = ranked.count { it.change < 0.0 }
            val sectors = ranked.groupBy { it.sector }.map { (name, members) ->
                Sector(
                    name,
                    members.sumOf { it.change } / members.size,
                    members.count { it.change > 0.0 },
                    members.count { it.change < 0.0 },
                    members.sumOf { it.flow },
                    members.map { it.symbol },
                )
            }.sortedWith(compareByDescending<Sector> { it.change }.thenBy { it.name })
            val ringed = (ranked.take(RINGS) + ranked.takeLast(RINGS)).map { it.symbol }.toSet()
            val buyers = if (flowReady) sectors.filter { it.flow > 0.0 }.sortedByDescending { it.flow }.take(SIDE_SECTORS) else emptyList()
            val sellers = if (flowReady) sectors.filter { it.flow < 0.0 }.sortedBy { it.flow }.take(SIDE_SECTORS) else emptyList()
            val buyShares = if (flowReady) ranked.filter { it.flow > 0.0 }.sortedByDescending { it.flow }.take(SIDE_SHARES).map { it.symbol } else emptyList()
            val sellShares = if (flowReady) ranked.filter { it.flow < 0.0 }.sortedBy { it.flow }.take(SIDE_SHARES).map { it.symbol } else emptyList()

            val points = ranked.mapNotNull { it.line }.flatMap { line -> line.points.map { (it.price / line.previousClose - 1.0) * 100.0 } }.sorted()
            var low = listOfNotNull(percentile(points, 0.02), 0.0, nifty).min()
            var high = listOfNotNull(percentile(points, 0.98), 0.0, nifty).max()
            if (high - low < MIN_SPAN) {
                val mid = (high + low) / 2
                low = mid - MIN_SPAN / 2
                high = mid + MIN_SPAN / 2
            }
            val pad = (high - low) * 0.1
            val lines = ranked.mapNotNull { it.line?.points?.takeIf { p -> p.isNotEmpty() } }
            return MarketSnapshot(
                shares = ranked,
                sectors = sectors,
                bullish = bullish,
                bearish = bearish,
                breadth = if (bullish + bearish == 0) 0f else bullish.toFloat() / (bullish + bearish),
                leading = sectors.takeIf { it.size >= 2 }?.first(),
                lagging = sectors.takeIf { it.size >= 2 }?.last(),
                range = MarketSwarm.range(ranked.map { it.change }),
                ringed = ringed,
                buyers = buyers,
                sellers = sellers,
                buyShares = buyShares,
                sellShares = sellShares,
                flowReady = flowReady,
                nifty = nifty,
                lineLow = low - pad,
                lineHigh = high + pad,
                firstAt = lines.minOfOrNull { it.first().at } ?: 0L,
                lastAt = lines.maxOfOrNull { it.last().at } ?: 0L,
            )
        }

        /** The nearest-rank [p] percentile of [sorted]; null when empty. */
        private fun percentile(sorted: List<Double>, p: Double): Double? =
            if (sorted.isEmpty()) null else sorted[(ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)]
    }
}
