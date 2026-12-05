package com.rohit.share_scan

import com.rohit.share_scan.IntradayPlan.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** [OrderBlockSetup]: today's 5-minute candles, their swing points and the order block setup drawn on the chart. */
class OrderBlockSetupTest {
    /** 9:15 IST on Fri 4 Dec 2026, in epoch seconds. */
    private val open = ZonedDateTime.of(2026, 12, 4, 9, 15, 0, 0, ZoneId.of("Asia/Kolkata")).toEpochSecond()

    private fun day(vararg ohlc: Double): List<Candle> =
        ohlc.toList().chunked(4).mapIndexed { i, (o, h, l, c) -> Candle(open + i * 300L, o, h, l, c, 1_000.0) }

    // A rise from a liquidity low (829.70) and a higher low (832.90) into a down candle (836.20–838.40) that a big up
    // candle swallowed: the bullish block. The rise tops at 848.60 and eases back to 842.35.
    private val bullishDay = day(
        838.0, 839.0, 834.5, 835.0,
        835.0, 836.0, 831.0, 832.0,
        832.0, 833.0, 829.7, 830.5,
        830.5, 834.0, 830.2, 833.5,
        833.5, 835.5, 833.0, 835.0,
        835.0, 835.8, 833.4, 834.0,
        834.0, 834.6, 832.9, 833.6,
        833.6, 835.0, 833.3, 834.8,
        834.8, 837.5, 834.5, 837.2,
        837.2, 838.4, 836.2, 836.6,
        836.6, 843.5, 836.5, 843.2,
        843.2, 846.0, 842.5, 845.5,
        845.5, 848.6, 844.8, 847.0,
        847.0, 847.8, 843.5, 844.0,
        844.0, 845.0, 842.0, 842.6,
        842.6, 843.4, 841.8, 842.35,
    )

    /** The same day upside down around 1,000: every bullish part becomes its bearish twin. */
    private val bearishDay = bullishDay.map { Candle(it.at, 2000 - it.open, 2000 - it.low, 2000 - it.high, 2000 - it.close, it.volume) }

    @Test
    fun fiveMinuteCandlesJoinTheMinutesFromTheOpen() {
        val minutes = (0 until 10).map { i -> Candle(open + i * 60L, 100.0 + i, 101.0 + i, 99.0 + i, 100.5 + i, 10.0) }
        val five = OrderBlockSetup.fiveMinute(minutes)
        assertEquals(2, five.size)
        assertEquals(Candle(open, 100.0, 105.0, 99.0, 104.5, 50.0), five[0])
        assertEquals(Candle(open + 300L, 105.0, 110.0, 104.0, 109.5, 50.0), five[1])
    }

    @Test
    fun aSwingNeedsTwoCandlesOnEachSide() {
        assertEquals(listOf(835.8, 848.6), OrderBlockSetup.swingHighs(bullishDay))
        assertEquals(listOf(829.7, 832.9), OrderBlockSetup.swingLows(bullishDay))
    }

    @Test
    fun aBullishSetupTakesTheFreshestOpenBlockUnderThePrice() {
        val setup = OrderBlockSetup.setup(bullishDay, 842.35, bullish = true)!!
        assertEquals(836.2, setup.zone.low, 1e-9)
        assertEquals(838.4, setup.zone.high, 1e-9)
        assertEquals(848.6, setup.resistance!!, 1e-9)
        assertEquals(832.9, setup.support!!, 1e-9)
        assertEquals(829.7, setup.liquidity!!, 1e-9)
        assertEquals(838.4, setup.entry, 1e-9)
        assertEquals(835.98, setup.stop, 1e-9)
        assertEquals(848.6, setup.target!!, 1e-9)
        assertEquals(10.2 / 2.42, setup.rewardRisk!!, 1e-6)
        assertTrue(setup.earlier.isEmpty())
    }

    @Test
    fun aBearishSetupIsTheMirror() {
        val setup = OrderBlockSetup.setup(bearishDay, 1157.65, bullish = false)!!
        assertEquals(1161.6, setup.zone.low, 1e-9)
        assertEquals(1163.8, setup.zone.high, 1e-9)
        assertEquals(1151.4, setup.support!!, 1e-9)
        assertEquals(1167.1, setup.resistance!!, 1e-9)
        assertEquals(1170.3, setup.liquidity!!, 1e-9)
        assertEquals(1161.6, setup.entry, 1e-9)
        assertEquals(1164.02, setup.stop, 1e-9)
        assertEquals(1151.4, setup.target!!, 1e-9)
        assertEquals(10.2 / 2.42, setup.rewardRisk!!, 1e-6)
    }

    @Test
    fun withNoSwingHighAboveThePriceTheDaysHighIsTheResistance() {
        // The price has come back under the day's high (848.60 at 10:15) with nothing after it to make a swing.
        val setup = OrderBlockSetup.setup(bullishDay.take(14), 844.0, bullish = true)!!
        assertEquals(848.6, setup.resistance!!, 1e-9)
    }

    @Test
    fun fewerThanFiveCandlesGiveNoSetupAndNoError() {
        assertNull(OrderBlockSetup.setup(bullishDay.take(4), 832.0, bullish = true))
        assertTrue(OrderBlockSetup.swingHighs(bullishDay.take(4)).isEmpty())
        assertTrue(OrderBlockSetup.fiveMinute(emptyList()).isEmpty())
    }

    @Test
    fun aDayWithoutAnOpenBlockOnThatSideGivesNoSetup() {
        assertNull(OrderBlockSetup.setup(bullishDay.take(9), 837.2, bullish = true))
        assertNull(OrderBlockSetup.setup(bullishDay, 842.35, bullish = false))
    }
}
