package com.rohit.share_scan

import com.rohit.share_scan.IntradayPlan.Candle
import java.time.Instant

/**
 * The order block setup drawn on the Order Block screen's chart, from today's 5-minute candles ([fiveMinute]).
 *
 * - The zone is the freshest open block on the board's side ([SmartMoney.orderBlocks]): for a bullish share, the last
 *   open bullish block at or under the price; for a bearish one, the last open bearish block at or over it.
 * - Swing points are candles whose high (or low) beats the [SWING] candles on each side.
 * - Bullish: the target is the lowest swing high over the price (else the day's high over it), called resistance;
 *   support is the highest swing low under the zone; liquidity, where stops gather, the next swing low under support
 *   (else the day's low under it). Entry is the zone's top, the stop [STOP_BUFFER] of the zone's height under it.
 * - Bearish is the mirror: the target is support under the price, resistance the guard over the zone, liquidity over
 *   resistance.
 *
 * Free of Android types so it can be unit tested.
 */
object OrderBlockSetup {
    /** Candles on each side a swing point must beat. */
    const val SWING = 2

    /** How far past the zone the stop sits, in parts of the zone's height. */
    const val STOP_BUFFER = 0.1

    private const val FIVE_MINUTES = 300L

    data class Setup(
        val zone: SmartMoney.Zone,
        val resistance: Double?,
        val support: Double?,
        val liquidity: Double?,
        val entry: Double,
        val stop: Double,
        val target: Double?,
        val rewardRisk: Double?,
        /** The day's other blocks on either side, drawn faintly. */
        val earlier: List<SmartMoney.Zone>,
    )

    /** One-minute candles joined into 5-minute ones counted from 9:15 IST, each stamped with its start. */
    fun fiveMinute(minutes: List<Candle>): List<Candle> = minutes
        .groupBy { bucketStart(it.at) }
        .toSortedMap()
        .map { (start, group) ->
            Candle(start, group.first().open, group.maxOf { it.high }, group.minOf { it.low }, group.last().close, group.sumOf { it.volume })
        }

    private fun bucketStart(at: Long): Long {
        val local = Instant.ofEpochSecond(at).atZone(MarketClock.INDIA)
        val open = local.toLocalDate().atTime(MarketClock.OPEN).atZone(MarketClock.INDIA).toEpochSecond()
        return open + Math.floorDiv(at - open, FIVE_MINUTES) * FIVE_MINUTES
    }

    fun swingHighs(candles: List<Candle>): List<Double> = swings(candles) { a, b -> a.high > b.high }.map { it.high }

    fun swingLows(candles: List<Candle>): List<Double> = swings(candles) { a, b -> a.low < b.low }.map { it.low }

    private fun swings(candles: List<Candle>, beats: (Candle, Candle) -> Boolean): List<Candle> =
        (SWING until candles.size - SWING).map { candles[it] }.filterIndexed { i, candle ->
            val at = i + SWING
            (at - SWING..at + SWING).all { it == at || beats(candle, candles[it]) }
        }

    fun setup(candles: List<Candle>, price: Double, bullish: Boolean): Setup? {
        if (candles.size <= 2 * SWING) return null
        val blocks = SmartMoney.orderBlocks(candles, lookback = candles.size)
        val zone = blocks.lastOrNull { block ->
            block.open && block.kind.bullish == bullish && if (bullish) block.high <= price else block.low >= price
        } ?: return null
        val highs = swingHighs(candles)
        val lows = swingLows(candles)
        val dayHigh = candles.maxOf { it.high }
        val dayLow = candles.minOf { it.low }
        val buffer = (zone.high - zone.low) * STOP_BUFFER
        val earlier = blocks.filter { it != zone }
        return if (bullish) {
            val target = highs.filter { it > price }.minOrNull() ?: dayHigh.takeIf { it > price }
            val support = lows.filter { it < zone.low }.maxOrNull()
            val liquidity = support?.let { s -> lows.filter { it < s }.maxOrNull() ?: dayLow.takeIf { it < s } }
            val entry = zone.high
            val stop = zone.low - buffer
            Setup(zone, target, support, liquidity, entry, stop, target, target?.let { (it - entry) / (entry - stop) }, earlier)
        } else {
            val target = lows.filter { it < price }.maxOrNull() ?: dayLow.takeIf { it < price }
            val resistance = highs.filter { it > zone.high }.minOrNull()
            val liquidity = resistance?.let { r -> highs.filter { it > r }.minOrNull() ?: dayHigh.takeIf { it > r } }
            val entry = zone.low
            val stop = zone.high + buffer
            Setup(zone, resistance, target, liquidity, entry, stop, target, target?.let { (entry - it) / (stop - entry) }, earlier)
        }
    }
}
