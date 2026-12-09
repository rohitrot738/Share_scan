package com.rohit.share_scan

import com.rohit.share_scan.MarketSeries.Line
import com.rohit.share_scan.MarketSeries.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** [MarketSeries]: every share's line for the बाज़ार screen, grown with each minute's price. */
class MarketSeriesTest {
    // SBIN on Fri 4 Dec 2026: 9:15 and 9:20 (IST) from the 5-minute spark.
    private val nine15 = 1_796_355_900L
    private val line = Line(1116.0, listOf(Point(nine15, 1116.5), Point(nine15 + 300, 1119.0)))

    @Test
    fun appendAddsALaterPrice() {
        val grown = MarketSeries.append(line, nine15 + 420, 1120.5)
        assertEquals(listOf(1116.5, 1119.0, 1120.5), grown.points.map { it.price })
        assertEquals(1116.0, grown.previousClose, 0.0)
    }

    @Test
    fun aPriceWithinAMinuteReplacesTheLast() {
        val grown = MarketSeries.append(MarketSeries.append(line, nine15 + 420, 1120.5), nine15 + 450, 1121.0)
        assertEquals(listOf(nine15, nine15 + 300, nine15 + 450), grown.points.map { it.at })
        assertEquals(1121.0, grown.points.last().price, 0.0)
    }

    @Test
    fun anOlderPriceIsIgnored() {
        assertSame(line, MarketSeries.append(line, nine15 + 300, 1200.0))
        assertSame(line, MarketSeries.append(line, nine15 + 10, 1200.0))
    }

    @Test
    fun staleWhenEmptyOldOrAnotherDay() {
        val lines = mapOf("SBIN.NS" to line)
        val newest = nine15 + 300
        assertTrue(MarketSeries.stale(emptyMap(), newest, open = true))
        assertTrue(MarketSeries.stale(emptyMap(), newest, open = false))
        assertTrue(MarketSeries.stale(lines, newest + 601, open = true))
        assertFalse(MarketSeries.stale(lines, newest + 599, open = true))
        assertFalse(MarketSeries.stale(lines, newest + 86_400, open = false))
        // Read on Friday, the screen still open on Monday at 9:16: another day.
        assertTrue(MarketSeries.stale(mapOf("SBIN.NS" to Line(1116.0, listOf(Point(newest + 3 * 86_400 - 700, 1.0)))), newest + 3 * 86_400 - 60, open = true))
    }

    @Test
    fun staleReadsEveryShare() {
        val lines = mapOf("SBIN" to line)
        assertEquals(listOf("SBIN", "TCS"), MarketSeries.toRead(listOf("SBIN", "TCS"), lines, stale = true, lastTryS = nine15, nowS = nine15 + 10))
    }

    @Test
    fun freshLinesReadOnlyTheMissingOnceTheRetryIsDue() {
        val lines = mapOf("SBIN" to line)
        assertEquals(listOf("TCS", "INFY"), MarketSeries.toRead(listOf("SBIN", "TCS", "INFY"), lines, stale = false, lastTryS = nine15, nowS = nine15 + 120))
    }

    @Test
    fun missingBeforeTheRetryIsDueReadsNothing() {
        val lines = mapOf("SBIN" to line)
        assertEquals(emptyList<String>(), MarketSeries.toRead(listOf("SBIN", "TCS"), lines, stale = false, lastTryS = nine15, nowS = nine15 + 119))
    }

    @Test
    fun noneMissingReadsNothing() {
        val lines = mapOf("SBIN" to line, "TCS" to line)
        assertEquals(emptyList<String>(), MarketSeries.toRead(listOf("SBIN", "TCS"), lines, stale = false, lastTryS = 0L, nowS = nine15))
    }

    @Test
    fun changeIsPercentOfPreviousClose() {
        assertEquals(1.0, MarketSeries.change(Line(1116.0, listOf(Point(nine15, 1127.16)))) ?: Double.NaN, 1e-9)
        assertNull(MarketSeries.change(Line(1116.0, emptyList())))
    }

    @Test
    fun theLinesReachNowEarlyInTheDay() {
        // 9:33: the lines run 9:15 → 9:33, not out to an hour that has not come yet.
        assertEquals(nine15 to nine15 + 18 * 60, MarketSeries.window(nine15, nine15 + 18 * 60))
    }

    @Test
    fun aLoneFirstPointGetsFiveMinutes() {
        assertEquals(nine15 to nine15 + 300, MarketSeries.window(nine15, nine15))
        assertEquals(nine15 to nine15 + 300, MarketSeries.window(nine15, nine15 + 60))
    }

    @Test
    fun theWindowStartsAtNineFifteenOfTheLinesDay() {
        // The first point at 9:20 (Yahoo's spark skipped 9:15): the axis still starts at 9:15.
        assertEquals(nine15 to nine15 + 6 * 3600, MarketSeries.window(nine15 + 300, nine15 + 6 * 3600))
        assertEquals(0L to 300L, MarketSeries.window(0L, 0L))
    }

    @Test
    fun aTickInTheSameMinuteReplacesTheLastPoint() {
        val grown = MarketSeries.tick(line, nine15 + 305, 1119.5)
        assertEquals(listOf(nine15, nine15 + 305), grown.points.map { it.at })
        assertEquals(1119.5, grown.points.last().price, 0.0)
    }

    @Test
    fun aTickInALaterMinuteAddsAPoint() {
        val grown = MarketSeries.tick(MarketSeries.tick(line, nine15 + 305, 1119.5), nine15 + 365, 1120.0)
        assertEquals(listOf(nine15, nine15 + 305, nine15 + 365), grown.points.map { it.at })
        assertEquals(listOf(nine15, nine15 + 305, nine15 + 370), MarketSeries.tick(grown, nine15 + 370, 1120.5).points.map { it.at })
    }

    @Test
    fun fiveSecondTicksKeepOnePointAMinute() {
        val grown = (1..36).fold(line) { l, i -> MarketSeries.tick(l, nine15 + 300 + i * 5L, 1119.0 + i) }
        assertEquals(listOf(nine15, nine15 + 355, nine15 + 415, nine15 + 475, nine15 + 480), grown.points.map { it.at })
        assertEquals(1155.0, grown.points.last().price, 0.0)
    }

    @Test
    fun anOlderOrBrokenTickIsIgnored() {
        assertSame(line, MarketSeries.tick(line, nine15 + 200, 1118.0))
        assertSame(line, MarketSeries.tick(line, nine15 + 305, Double.NaN))
    }
}
