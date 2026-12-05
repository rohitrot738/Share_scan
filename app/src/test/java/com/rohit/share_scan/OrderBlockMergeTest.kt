package com.rohit.share_scan

import com.rohit.share_scan.OrderBlockMerge.DayRange
import com.rohit.share_scan.OrderBlockMerge.Opening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** [OrderBlockMerge]: a share's day for the boards, from its opening read and the minute's spark. */
class OrderBlockMergeTest {
    private val day = LocalDate.of(2026, 12, 4)

    // SBIN's daily candle as Yahoo gave it on 4 Dec 2026 (the probe), read at the first look.
    private val opening = Opening(IntradayPlan.Candle(1796355900, 1115.2, 1120.0, 1110.0, 1118.0, 0.0), 1116.0, day)

    @Test
    fun theSparksDayRangeWidensTheOpeningCandle() {
        val quote = LiveQuote(1126.9, 1116.0, 0L, dayHigh = 1135.0, dayLow = 1106.8)
        val row = OrderBlockMerge.row("SBIN", 14.0, opening, quote, null)
        assertEquals(1115.2, row.open, 0.0)
        assertEquals(1135.0, row.high, 0.0)
        assertEquals(1106.8, row.low, 0.0)
        assertEquals(1126.9, row.price, 0.0)
        assertEquals(14.0, row.atr!!, 0.0)
    }

    @Test
    fun aMinuteWithoutAQuoteKeepsTheOpeningRead() {
        val row = OrderBlockMerge.row("SBIN", 14.0, opening, null, null)
        assertEquals(1118.0, row.price, 0.0)
        assertEquals(1120.0, row.high, 0.0)
        assertEquals(1110.0, row.low, 0.0)
        assertEquals(1116.0, row.previousClose, 0.0)
    }

    @Test
    fun pricesSeenWidenTheRangeWhenTheSparkHasNone() {
        val quote = LiveQuote(1119.0, 1116.0, 0L)
        val row = OrderBlockMerge.row("SBIN", 14.0, opening, quote, DayRange(1124.5, 1108.0, day))
        assertEquals(1124.5, row.high, 0.0)
        assertEquals(1108.0, row.low, 0.0)
    }

    @Test
    fun aRangeSeenOnAnotherDayIsIgnored() {
        val row = OrderBlockMerge.row("SBIN", 14.0, opening, null, DayRange(1300.0, 900.0, day.minusDays(1)))
        assertEquals(1120.0, row.high, 0.0)
        assertEquals(1110.0, row.low, 0.0)
    }

    @Test
    fun thePreviousCloseIsTheQuotesElseTheOpeningReads() {
        assertEquals(1117.5, OrderBlockMerge.row("SBIN", 14.0, opening, LiveQuote(1120.0, 1117.5, 0L), null).previousClose, 0.0)
        assertEquals(1116.0, OrderBlockMerge.row("SBIN", 14.0, opening, null, null).previousClose, 0.0)
    }

    @Test
    fun theRangeSeenGrowsWithEachPriceAndStartsAgainOnANewDay() {
        val first = OrderBlockMerge.seen(null, 1120.0, day)
        val second = OrderBlockMerge.seen(first, 1104.0, day)
        assertEquals(DayRange(1120.0, 1104.0, day), second)
        assertEquals(DayRange(1130.0, 1130.0, day.plusDays(1)), OrderBlockMerge.seen(second, 1130.0, day.plusDays(1)))
    }

    @Test
    fun noAtrStaysNull() {
        assertNull(OrderBlockMerge.row("SBIN", null, opening, null, null).atr)
    }

    @Test
    fun anOpeningFromAnEarlierSessionIsStaleOnlyInMarketHours() {
        // Read on Fri 4 Dec; the screen still open on Mon 7 Dec at 9:15.
        assertTrue(OrderBlockMerge.stale(opening, today = day.plusDays(3), open = true))
        assertFalse(OrderBlockMerge.stale(opening, today = day.plusDays(3), open = false))
        assertFalse(OrderBlockMerge.stale(opening, today = day, open = true))
    }

    // Mon 7 Dec at 9:16: SBIN, TCS and INFY were read on Fri 4 Dec, RELIANCE already today, HDFCBANK never.
    private val monday = day.plusDays(3)
    private val symbols = listOf("SBIN", "TCS", "INFY", "RELIANCE", "HDFCBANK")
    private val openings = mapOf(
        "SBIN" to opening,
        "TCS" to opening,
        "INFY" to opening,
        "RELIANCE" to opening.copy(date = monday),
    )

    @Test
    fun earlierSessionsAreReadAgainOneProbeFirst() {
        // On a holiday (or before Yahoo has the day's candle) the probe comes back from Friday and the rest wait:
        // one request a round, not one per share.
        val reads = OrderBlockMerge.reads(symbols, openings, monday, open = true, round = 0)
        assertEquals(listOf("HDFCBANK"), reads.unread)
        assertEquals("SBIN", reads.probe)
        assertEquals(listOf("TCS", "INFY"), reads.rest)
    }

    @Test
    fun eachRoundProbesAnotherEarlierShare() {
        // A share with no session today (suspended) cannot hold the others back for good.
        assertEquals("TCS", OrderBlockMerge.reads(symbols, openings, monday, open = true, round = 1).probe)
        assertEquals(listOf("SBIN", "INFY"), OrderBlockMerge.reads(symbols, openings, monday, open = true, round = 1).rest)
        assertEquals("SBIN", OrderBlockMerge.reads(symbols, openings, monday, open = true, round = 3).probe)
    }

    @Test
    fun withTheMarketClosedOnlySharesNeverReadAreRead() {
        val reads = OrderBlockMerge.reads(symbols, openings, monday, open = false, round = 0)
        assertEquals(listOf("HDFCBANK"), reads.unread)
        assertNull(reads.probe)
        assertEquals(emptyList<String>(), reads.rest)
    }
}
