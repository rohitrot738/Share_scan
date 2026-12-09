package com.rohit.share_scan

import com.rohit.share_scan.MarketPick.Trace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [MarketPick]: which share's line or bar a tap on बाज़ार lands on. */
class MarketPickTest {
    private val sbin = Trace("SBIN", floatArrayOf(0f, 100f, 200f), floatArrayOf(100f, 100f, 100f))
    private val tcs = Trace("TCS", floatArrayOf(0f, 100f, 200f), floatArrayOf(120f, 120f, 120f))

    @Test
    fun nearestPicksTheClosestLine() {
        assertEquals("SBIN", MarketPick.nearest(listOf(sbin, tcs), 50f, 104f, reach = 14f))
        assertEquals("TCS", MarketPick.nearest(listOf(sbin, tcs), 50f, 117f, reach = 14f))
    }

    @Test
    fun aTapFarFromEveryLineGetsNothing() {
        assertNull(MarketPick.nearest(listOf(sbin, tcs), 50f, 160f, reach = 14f))
        assertNull(MarketPick.nearest(emptyList(), 50f, 100f, reach = 14f))
    }

    @Test
    fun distanceIsToTheSegmentNotItsEnds() {
        // From (0, 0) to (200, 200): the tap at (100, 90) is 7.07 from the segment, 134 from either end.
        val diagonal = Trace("INFY", floatArrayOf(0f, 200f), floatArrayOf(0f, 200f))
        assertEquals("INFY", MarketPick.nearest(listOf(diagonal), 100f, 90f, reach = 8f))
        assertNull(MarketPick.nearest(listOf(diagonal), 100f, 90f, reach = 7f))
    }

    @Test
    fun aLitSectorsLineWinsWithinReachOverANearerOther() {
        // At y 114 SBIN (lit) is 14 away, TCS 6: the lit sector's share is the one meant.
        assertEquals("SBIN", MarketPick.nearest(listOf(sbin), listOf(sbin, tcs), 50f, 114f, reach = 14f))
        assertEquals("TCS", MarketPick.nearest(listOf(sbin, tcs), 50f, 114f, reach = 14f))
    }

    @Test
    fun withNoLitLineInReachTheNearestOtherOpens() {
        val far = Trace("HDFCBANK", floatArrayOf(0f, 200f), floatArrayOf(10f, 10f))
        assertEquals("TCS", MarketPick.nearest(listOf(far), listOf(far, sbin, tcs), 50f, 123f, reach = 14f))
        assertNull(MarketPick.nearest(listOf(far), listOf(far, sbin, tcs), 50f, 170f, reach = 14f))
    }

    @Test
    fun aOnePointLineIsItsPoint() {
        val dot = Trace("ITC", floatArrayOf(40f), floatArrayOf(40f))
        assertEquals("ITC", MarketPick.nearest(listOf(dot), 43f, 44f, reach = 6f))
        assertNull(MarketPick.nearest(listOf(dot), 50f, 50f, reach = 6f))
    }
}
