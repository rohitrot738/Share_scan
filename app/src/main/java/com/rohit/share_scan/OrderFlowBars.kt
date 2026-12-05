package com.rohit.share_scan

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import kotlin.math.roundToLong

/**
 * Footprint bars as the Order Flow tab draws them: one-minute bars put together into longer candles ([aggregate]),
 * their prices gathered into rows of one size ([rebin], [rowStep]), and, for a share with no imported trades, an
 * estimate from Yahoo's one-minute candles ([estimate]). Free of Android types so it can be unit tested.
 */
internal object OrderFlowBars {
    /** NSE's smallest price step. */
    val TICK: BigDecimal = BigDecimal("0.05")

    /** Rows the chart is drawn in at most, whatever the price range. */
    const val MAX_ROWS = 28

    /** Row sizes to pick from, smallest first: whole multiples of [TICK], round numbers to read. */
    private val STEPS = listOf(
        "0.05", "0.1", "0.2", "0.25", "0.5", "1", "2", "2.5", "5", "10", "20", "25", "50", "100", "200", "250", "500",
        "1000", "2000", "2500", "5000",
    ).map(::BigDecimal)

    /** The smallest row size that fits [high] to [low] in [maxRows] rows. */
    fun rowStep(high: BigDecimal, low: BigDecimal, maxRows: Int = MAX_ROWS): BigDecimal {
        val raw = (high - low).max(BigDecimal.ZERO).divide(BigDecimal(maxRows), 6, RoundingMode.UP)
        return STEPS.firstOrNull { it >= raw } ?: STEPS.last()
    }

    /** [price]'s row: the multiple of [step] at or below it. */
    fun row(price: BigDecimal, step: BigDecimal): BigDecimal =
        price.divide(step, 0, RoundingMode.FLOOR).multiply(step).setScale(2, RoundingMode.HALF_UP)

    /**
     * [bars] put together into candles of [minutes] minutes, counted from the hour (NSE's 9:15 open falls on every
     * 1-, 3-, 5- and 15-minute boundary): their volumes summed price by price, their candle from the first open, the
     * highest high, the lowest low and the last close.
     */
    fun aggregate(bars: List<OrderFlowBar>, minutes: Int): List<OrderFlowBar> {
        if (minutes <= 1) return bars
        val span = minutes * 60L
        return bars.sortedBy { it.start }
            .groupBy { it.start.epochSecond - Math.floorMod(it.start.epochSecond, span) }
            .map { (start, group) ->
                val levels = sortedMapOf<BigDecimal, OrderFlowLevel>()
                group.forEach { bar ->
                    bar.levels.values.forEach { level ->
                        val into = levels.getOrPut(level.price) { OrderFlowLevel(level.price) }
                        into.bidVolume += level.bidVolume
                        into.askVolume += level.askVolume
                    }
                }
                OrderFlowBar(
                    symbol = group.first().symbol,
                    start = Instant.ofEpochSecond(start),
                    levels = levels,
                    open = group.firstNotNullOfOrNull { it.open },
                    high = group.mapNotNull { it.high }.maxOrNull(),
                    low = group.mapNotNull { it.low }.minOrNull(),
                    close = group.lastOrNull { it.close != null }?.close,
                )
            }
    }

    /** [bars] with their prices gathered into rows of [step] ([row]); volumes in a row are summed. */
    fun rebin(bars: List<OrderFlowBar>, step: BigDecimal): List<OrderFlowBar> = bars.map { bar ->
        val levels = sortedMapOf<BigDecimal, OrderFlowLevel>()
        bar.levels.values.forEach { level ->
            val price = row(level.price, step)
            val into = levels.getOrPut(price) { OrderFlowLevel(price) }
            into.bidVolume += level.bidVolume
            into.askVolume += level.askVolume
        }
        bar.copy(levels = levels)
    }

    /** The row size that fits all of [bars] (their candles, else their levels) in [maxRows] rows. */
    fun rowStep(bars: List<OrderFlowBar>, maxRows: Int = MAX_ROWS): BigDecimal {
        val highs = bars.mapNotNull { it.high ?: it.levels.keys.maxOrNull() }
        val lows = bars.mapNotNull { it.low ?: it.levels.keys.minOrNull() }
        if (highs.isEmpty() || lows.isEmpty()) return TICK
        return rowStep(highs.max(), lows.min(), maxRows)
    }

    /**
     * An estimated footprint from one-minute candles, for a share with no executed trades to show: the latest
     * session's [candles] up to the 15:30 close put into candles of [minutes] minutes, those with trades, the last
     * [count] of them, in rows that fit [maxRows]. Each minute's volume is spread evenly over the rows from its low to its high; its buying share is
     * where it closed in its range (at the high all buying, at the low all selling; a minute with no range goes by its
     * close against the minute before). Not the exchange's order flow: no candle says who was the aggressor.
     */
    fun estimate(
        symbol: String,
        candles: List<IntradayPlan.Candle>,
        minutes: Int,
        count: Int,
        maxRows: Int = MAX_ROWS,
    ): List<OrderFlowBar> {
        if (candles.isEmpty()) return emptyList()
        val sorted = candles.sortedBy { it.at }
        val day = MarketClock.dayOf(sorted.last().at)
        // The session's trading minutes: Yahoo adds a 15:30 candle for the close, which has no trades of its own.
        val session = sorted.filter { MarketClock.dayOf(it.at) == day && MarketClock.timeOf(it.at) < MarketClock.CLOSE }
        val span = minutes.coerceAtLeast(1) * 60L
        val groups = session.groupBy { it.at - Math.floorMod(it.at, span) }
            .filterValues { group -> group.any { it.volume > 0.0 } }
            .toSortedMap().entries.toList().takeLast(count)
        if (groups.isEmpty()) return emptyList()
        val shown = groups.flatMap { it.value }
        val step = rowStep(price(shown.maxOf { it.high }), price(shown.minOf { it.low }), maxRows)
        val before = HashMap<Long, Double>()
        session.zipWithNext().forEach { (a, b) -> before[b.at] = a.close }
        return groups.map { (start, group) ->
            val sells = HashMap<BigDecimal, Double>()
            val buys = HashMap<BigDecimal, Double>()
            group.forEach { c ->
                if (!(c.volume > 0.0)) return@forEach
                val top = row(price(c.high), step)
                val bottom = row(price(c.low), step)
                val rows = generateSequence(bottom) { (it + step).takeIf { next -> next <= top } }.toList()
                val share = buyShare(c, before[c.at])
                val each = c.volume / rows.size
                rows.forEach { r ->
                    buys[r] = (buys[r] ?: 0.0) + each * share
                    sells[r] = (sells[r] ?: 0.0) + each * (1.0 - share)
                }
            }
            val levels = sortedMapOf<BigDecimal, OrderFlowLevel>()
            (buys.keys + sells.keys).forEach { r ->
                levels[r] = OrderFlowLevel(r, bidVolume = (sells[r] ?: 0.0).roundToLong(), askVolume = (buys[r] ?: 0.0).roundToLong())
            }
            OrderFlowBar(
                symbol = symbol,
                start = Instant.ofEpochSecond(start),
                levels = levels,
                open = price(group.first().open),
                high = price(group.maxOf { it.high }),
                low = price(group.minOf { it.low }),
                close = price(group.last().close),
            )
        }
    }

    /** The buying share of a minute: where it closed in its range; with no range, its close against [previousClose]. */
    fun buyShare(c: IntradayPlan.Candle, previousClose: Double?): Double {
        val range = c.high - c.low
        if (range > 0.0) return ((c.close - c.low) / range).coerceIn(0.0, 1.0)
        val before = previousClose ?: return 0.5
        return when {
            c.close > before -> 1.0
            c.close < before -> 0.0
            else -> 0.5
        }
    }

    /** Each bar's delta summed from the first: the session's cumulative delta at each bar. */
    fun cumulativeDeltas(bars: List<OrderFlowBar>): List<Long> {
        var total = 0L
        return bars.map { total += it.delta; total }
    }

    private fun price(value: Double): BigDecimal = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
}
