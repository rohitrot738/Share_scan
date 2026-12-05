package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [MarketFlow]: buyers and sellers from each minute's volume and the price's direction. */
class MarketFlowTest {
    // 10:00 IST on Fri 4 Dec 2026, and a minute.
    private val ten = 1_796_358_600_000L
    private val minute = 60_000L

    @Test
    fun oneRoundIsNotReady() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 1_000L)
        assertFalse(flow.ready())
        flow.take("SBIN", ten + minute, 101.0, 1_500L)
        assertTrue(flow.ready())
    }

    @Test
    fun aRiseCountsToBuyers() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 1_000L)
        flow.take("SBIN", ten + minute, 101.0, 1_500L)
        assertEquals(500.0 * 101.0, flow.net("SBIN", ten + minute), 1e-6)
        assertEquals(0.0, flow.net("TCS", ten + minute), 0.0)
    }

    @Test
    fun aFallCountsToSellers() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 1_000L)
        flow.take("SBIN", ten + minute, 99.0, 1_300L)
        assertEquals(-300.0 * 99.0, flow.net("SBIN", ten + minute), 1e-6)
    }

    @Test
    fun anUnchangedPriceKeepsTheLastDirection() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 1_000L)
        flow.take("SBIN", ten + minute, 101.0, 1_500L)
        flow.take("SBIN", ten + 2 * minute, 101.0, 1_700L)
        assertEquals((500.0 + 200.0) * 101.0, flow.net("SBIN", ten + 2 * minute), 1e-6)
    }

    @Test
    fun noDirectionYetCountsNothing() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 1_000L)
        flow.take("SBIN", ten + minute, 100.0, 1_500L)
        assertEquals(0.0, flow.net("SBIN", ten + minute), 0.0)
        assertTrue(flow.ready())
    }

    @Test
    fun eventsOlderThanTheWindowDrop() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 1_000L)
        flow.take("SBIN", ten + minute, 101.0, 1_500L)
        assertEquals(500.0 * 101.0, flow.net("SBIN", ten + 15 * minute), 1e-6)
        assertEquals(0.0, flow.net("SBIN", ten + 16 * minute + 1), 0.0)
    }

    @Test
    fun fallingVolumeRestartsTheShare() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 5_000L)
        flow.take("SBIN", ten + minute, 101.0, 100L)
        assertEquals(0.0, flow.net("SBIN", ten + minute), 0.0)
        flow.take("SBIN", ten + 2 * minute, 102.0, 300L)
        assertEquals(200.0 * 102.0, flow.net("SBIN", ten + 2 * minute), 1e-6)
    }

    @Test
    fun missingVolumeCountsNothing() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 1_000L)
        flow.take("SBIN", ten + minute, 101.0, null)
        assertEquals(0.0, flow.net("SBIN", ten + minute), 0.0)
        assertFalse(flow.ready())
        flow.take("SBIN", ten + 2 * minute, 102.0, 1_500L)
        assertEquals(500.0 * 102.0, flow.net("SBIN", ten + 2 * minute), 1e-6)
    }

    @Test
    fun theSameQuoteTwiceCountsOnce() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 1_000L)
        flow.take("SBIN", ten + minute, 101.0, 1_500L)
        flow.take("SBIN", ten + minute, 101.0, 1_500L)
        assertEquals(500.0 * 101.0, flow.net("SBIN", ten + minute), 1e-6)
    }

    @Test
    fun clearForgetsEverything() {
        val flow = MarketFlow()
        flow.take("SBIN", ten, 100.0, 1_000L)
        flow.take("SBIN", ten + minute, 101.0, 1_500L)
        flow.clear()
        assertFalse(flow.ready())
        assertEquals(0.0, flow.net("SBIN", ten + minute), 0.0)
    }
}
