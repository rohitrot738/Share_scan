package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import java.math.BigDecimal
import java.time.Instant

/** [OrderFlowBars]: longer candles, price rows and the estimate from one-minute candles. */
class OrderFlowBarsTest {
    /** 24 Nov 2026, 09:15 IST in epoch seconds. */
    private val open = 1_795_491_900L

    /** Prices compared by value: an imported price keeps no trailing zeros (100.00 is 1E+2). */
    private fun assertPrice(expected: String, actual: BigDecimal?) = assertEquals(0, BigDecimal(expected).compareTo(actual))

    private fun candle(minute: Int, o: Double, h: Double, l: Double, c: Double, v: Double) =
        IntradayPlan.Candle(open + minute * 60L, o, h, l, c, v)

    @Test
    fun aMinutesBuyingShareIsWhereItClosedInItsRange() {
        assertEquals(1.0, OrderFlowBars.buyShare(candle(0, 100.0, 101.0, 100.0, 101.0, 10.0), null), 1e-9)
        assertEquals(0.0, OrderFlowBars.buyShare(candle(0, 101.0, 101.0, 100.0, 100.0, 10.0), null), 1e-9)
        assertEquals(0.25, OrderFlowBars.buyShare(candle(0, 100.0, 104.0, 100.0, 101.0, 10.0), null), 1e-9)
        // No range: up from the minute before is buying, down is selling, unchanged is half and half.
        assertEquals(1.0, OrderFlowBars.buyShare(candle(1, 100.0, 100.0, 100.0, 100.0, 10.0), 99.5), 1e-9)
        assertEquals(0.0, OrderFlowBars.buyShare(candle(1, 100.0, 100.0, 100.0, 100.0, 10.0), 100.5), 1e-9)
        assertEquals(0.5, OrderFlowBars.buyShare(candle(1, 100.0, 100.0, 100.0, 100.0, 10.0), null), 1e-9)
    }

    @Test
    fun rowsAreRoundSizesThatFitTheRange() {
        assertEquals(BigDecimal("0.05"), OrderFlowBars.rowStep(BigDecimal("100.50"), BigDecimal("100.00")))
        assertEquals(BigDecimal("0.5"), OrderFlowBars.rowStep(BigDecimal("1510"), BigDecimal("1500")))
        assertEquals(BigDecimal("100.25"), OrderFlowBars.row(BigDecimal("100.37"), BigDecimal("0.25")))
        assertEquals(BigDecimal("1500.00"), OrderFlowBars.row(BigDecimal("1500.99"), BigDecimal("1")))
    }

    @Test
    fun theEstimateSpreadsEachMinuteOverItsRangeAndSplitsItByItsClose() {
        val candles = listOf(
            // 09:15–09:19: one five-minute candle, rising.
            candle(0, 100.0, 100.4, 100.0, 100.4, 1_000.0),
            candle(1, 100.4, 100.4, 100.2, 100.2, 500.0),
            candle(2, 100.2, 100.6, 100.2, 100.6, 800.0),
            candle(3, 100.6, 100.6, 100.6, 100.6, 0.0),
            candle(4, 100.6, 100.8, 100.4, 100.6, 400.0),
            // 09:20: the next five-minute candle.
            candle(5, 100.6, 100.6, 100.2, 100.2, 600.0),
        )
        val bars = OrderFlowBars.estimate("TEST", candles, minutes = 5, count = 10)
        assertEquals(2, bars.size)
        val first = bars.first()
        assertEquals(Instant.ofEpochSecond(open), first.start)
        assertEquals(BigDecimal("100.00"), first.open)
        assertEquals(BigDecimal("100.80"), first.high)
        assertEquals(BigDecimal("100.00"), first.low)
        assertEquals(BigDecimal("100.60"), first.close)
        // Every share traded is somewhere in the bar (within rounding), and the rising minutes make it net buying.
        assertEquals(2_700.0, first.totalVolume.toDouble(), 20.0)
        assertTrue(first.delta > 0)
        // The second bar is one falling minute: all selling.
        assertEquals(0L, bars[1].askVolume)
        assertEquals(600.0, bars[1].bidVolume.toDouble(), 10.0)
        assertEquals(listOf(first.delta, first.delta + bars[1].delta), OrderFlowBars.cumulativeDeltas(bars))
        // Only the last [count] candles are made.
        assertEquals(listOf(bars[1].start), OrderFlowBars.estimate("TEST", candles, 5, 1).map { it.start })
        // Yahoo's 15:30 candle (the close, no trades) and a quiet stretch with no trades make no candle.
        val close = candle(375, 100.2, 100.2, 100.2, 100.2, 0.0)
        val quiet = candle(10, 100.2, 100.2, 100.2, 100.2, 0.0)
        assertEquals(bars.map { it.start }, OrderFlowBars.estimate("TEST", candles + quiet + close, 5, 10).map { it.start })
    }

    @Test
    fun importedOneMinuteBarsMakeLongerCandlesAndRows() {
        val data = OrderFlowCsv.decode(
            StringReader(
                "symbol,timestamp,price,quantity,aggressor\n" +
                    "ABC,2026-11-24T09:15:01+05:30,100.00,10,buy\n" +
                    "ABC,2026-11-24T09:16:30+05:30,100.35,5,sell\n" +
                    "ABC,2026-11-24T09:19:59+05:30,100.10,7,buy\n" +
                    "ABC,2026-11-24T09:20:00+05:30,101.00,3,buy\n",
            ),
            "sample.csv",
        )
        val minute = data.barsBySymbol.getValue("ABC")
        assertPrice("100", minute.first().open)
        val five = OrderFlowBars.aggregate(minute, 5)
        assertEquals(2, five.size)
        assertPrice("100", five[0].open)
        assertPrice("100.35", five[0].high)
        assertPrice("100.1", five[0].close)
        assertEquals(22L, five[0].totalVolume)
        val rows = OrderFlowBars.rebin(five, BigDecimal("0.25"))
        assertEquals(listOf(BigDecimal("100.00"), BigDecimal("100.25")), rows[0].levels.keys.toList())
        assertEquals(17L, rows[0].levels.getValue(BigDecimal("100.00")).askVolume)
        assertEquals(5L, rows[0].levels.getValue(BigDecimal("100.25")).bidVolume)
    }
}
