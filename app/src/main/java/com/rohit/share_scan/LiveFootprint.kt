package com.rohit.share_scan

import java.math.BigDecimal
import java.time.Instant

/**
 * A share's live footprint from Angel One's snapshots ([AngelTick]): each snapshot's new volume (today's volume less
 * the last snapshot's) counted at its price, as buying when it reached the previous best ask, selling when it reached
 * the previous best bid, else by the move from the previous price, else as the last side; with no side yet it is
 * split. Snapshots are not single trades: all the volume between two of them is counted at the later price.
 * Free of Android types so it can be unit tested.
 */
internal class LiveFootprint(val symbol: String) {
    /** The exchange time of the first snapshot: the live part starts there. */
    var liveSince: Instant? = null
        private set

    private class Minute(val start: Instant, val open: BigDecimal) {
        val levels = sortedMapOf<BigDecimal, OrderFlowLevel>()
        var high = open
        var low = open
        var close = open
    }

    private enum class Side { BUY, SELL }

    private val minutes = sortedMapOf<Long, Minute>()
    private var lastVolume: Long? = null
    private var lastPrice: BigDecimal? = null
    private var lastBid: BigDecimal? = null
    private var lastAsk: BigDecimal? = null
    private var lastSide: Side? = null

    /** Counts [tick]'s new volume; true when some was counted. The first snapshot only sets the baseline. */
    fun add(tick: AngelTick): Boolean {
        val volume = tick.dayVolume ?: return false
        if (liveSince == null) liveSince = Instant.ofEpochMilli(tick.exchangeMillis)
        val before = lastVolume
        val traded = if (before == null || volume < before) 0L else volume - before
        val side = if (traded > 0) side(tick.price) else null
        lastVolume = volume
        lastPrice = tick.price
        tick.bestBid?.let { lastBid = it }
        tick.bestAsk?.let { lastAsk = it }
        if (traded == 0L) return false
        lastSide = side ?: lastSide
        count(tick, traded, side)
        return true
    }

    /** Forgets the last snapshot, so the next one after a gap (a reconnect) only sets the baseline again. */
    fun resetBaseline() {
        lastVolume = null
        lastPrice = null
        lastBid = null
        lastAsk = null
        lastSide = null
    }

    /** The one-minute bars so far, oldest first; fresh copies the caller may change. */
    fun bars(): List<OrderFlowBar> = minutes.values.map { minute ->
        OrderFlowBar(
            symbol = symbol,
            start = minute.start,
            levels = minute.levels.mapValuesTo(sortedMapOf()) { (_, level) -> level.copy() },
            open = minute.open,
            high = minute.high,
            low = minute.low,
            close = minute.close,
        )
    }

    /** Whose volume a trade at [price] was, judged against the snapshot before it. */
    private fun side(price: BigDecimal): Side? {
        val ask = lastAsk
        val bid = lastBid
        val previous = lastPrice
        return when {
            ask != null && price >= ask -> Side.BUY
            bid != null && price <= bid -> Side.SELL
            previous != null && price > previous -> Side.BUY
            previous != null && price < previous -> Side.SELL
            else -> lastSide
        }
    }

    private fun count(tick: AngelTick, traded: Long, side: Side?) {
        val key = Math.floorDiv(tick.exchangeMillis, 60_000L)
        val price = tick.price
        val minute = minutes.getOrPut(key) { Minute(Instant.ofEpochMilli(key * 60_000L), price) }
        minute.high = minute.high.max(price)
        minute.low = minute.low.min(price)
        minute.close = price
        val level = minute.levels.getOrPut(price) { OrderFlowLevel(price) }
        when (side) {
            Side.BUY -> level.askVolume += traded
            Side.SELL -> level.bidVolume += traded
            null -> {
                level.bidVolume += traded / 2
                level.askVolume += traded - traded / 2
            }
        }
    }
}

/** The Order Flow tab's bars in live mode: the estimate up to the live feed's start, then the live bars. */
internal object LiveFlow {
    /** [bars] to draw, the first [estimateCount] of them estimated; [cumulative] counts from the first live bar. */
    data class Drawn(val bars: List<OrderFlowBar>, val estimateCount: Int, val cumulative: List<Long>)

    /**
     * [estimate]'s bars (already [minutes] long) that start before the [minutes]-long bucket holding [liveSince],
     * then [live]'s one-minute bars put together into [minutes]; the last [shown] of them.
     */
    fun combine(estimate: List<OrderFlowBar>, live: List<OrderFlowBar>, liveSince: Instant, minutes: Int, shown: Int): Drawn {
        val span = minutes * 60L
        val bucket = liveSince.epochSecond - Math.floorMod(liveSince.epochSecond, span)
        val before = estimate.filter { it.start.epochSecond < bucket }
        val after = OrderFlowBars.aggregate(live, minutes)
        var running = 0L
        val sums = before.map { 0L } + after.map { bar -> (running + bar.delta).also { running = it } }
        val all = before + after
        val from = (all.size - shown).coerceAtLeast(0)
        return Drawn(all.drop(from), (before.size - from).coerceAtLeast(0), sums.drop(from))
    }
}
