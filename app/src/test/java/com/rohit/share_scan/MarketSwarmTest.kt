package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Test

/** [MarketSwarm]: the बाज़ार strip's dots, gainers stacked above the axis and losers below. */
class MarketSwarmTest {
    @Test
    fun rangeIsThe95thPercentileRoundedUpBetween2And10() {
        // |%| 0.2 … 4.0: the 95th percentile (19th of 20) is 3.8, rounded up to 4.
        assertEquals(4.0, MarketSwarm.range((1..20).map { if (it % 2 == 0) 0.2 * it else -0.2 * it }), 0.0)
        assertEquals(2.0, MarketSwarm.range(List(20) { 0.5 }), 0.0)
        assertEquals(10.0, MarketSwarm.range(List(20) { 15.0 }), 0.0)
        assertEquals(2.0, MarketSwarm.range(emptyList()), 0.0)
    }

    @Test
    fun gainersStackUpLosersDown() {
        // ±4% in 8 bins of 1%: +1.0 and +1.1 share the bin from +1 to +2, −1.0 the one from −1 to 0.
        val slots = MarketSwarm.layout(listOf(1.0, 1.1, -1.0), range = 4.0, bins = 8, maxLevel = 6)
        assertEquals(MarketSwarm.Slot(5.5f / 8, 1), slots[0])
        assertEquals(MarketSwarm.Slot(5.5f / 8, 2), slots[1])
        assertEquals(MarketSwarm.Slot(3.5f / 8, -1), slots[2])
    }

    @Test
    fun nearestTheAxisIsTheSmallestMove() {
        val slots = MarketSwarm.layout(listOf(1.1, 1.0, -1.9, -1.2), range = 4.0, bins = 8, maxLevel = 6)
        assertEquals(listOf(2, 1, -2, -1), slots.map { it.level })
    }

    @Test
    fun aFlatShareSitsOnTheAxis() {
        assertEquals(0, MarketSwarm.layout(listOf(0.0), range = 4.0, bins = 8, maxLevel = 6).single().level)
    }

    @Test
    fun outlierSitsAtTheEnd() {
        val slots = MarketSwarm.layout(listOf(18.0, -18.0), range = 10.0, bins = 20, maxLevel = 6)
        assertEquals(19.5f / 20, slots[0].x, 0f)
        assertEquals(0.5f / 20, slots[1].x, 0f)
    }

    @Test
    fun stackStopsAtMaxLevel() {
        val slots = MarketSwarm.layout(listOf(1.1, 1.2, 1.3, 1.4, 1.5), range = 4.0, bins = 8, maxLevel = 3)
        assertEquals(listOf(1, 2, 3, 3, 3), slots.map { it.level })
    }
}
