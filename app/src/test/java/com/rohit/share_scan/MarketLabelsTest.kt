package com.rohit.share_scan

import com.rohit.share_scan.MarketLabels.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [MarketLabels]: where a lit sector's name tags sit beside its lines' ends on बाज़ार. */
class MarketLabelsTest {
    @Test
    fun aLoneTagSitsAtItsLine() {
        val placed = MarketLabels.place(listOf(Item("SBIN", 1.2, 50f)), top = 0f, bottom = 200f, height = 10f)
        assertEquals(1, placed.size)
        assertEquals(50f, placed[0].y, 0.001f)
        assertEquals(50f, placed[0].lineY, 0.001f)
    }

    @Test
    fun tagsKeepTheirLinesOrderAndNeverOverlap() {
        val items = listOf(Item("HDFCBANK", -0.80, 102f), Item("AXISBANK", -0.23, 100f), Item("KOTAKBANK", -0.37, 101f))
        val placed = MarketLabels.place(items, top = 0f, bottom = 200f, height = 10f)
        assertEquals(listOf("AXISBANK", "KOTAKBANK", "HDFCBANK"), placed.map { it.symbol })
        for (i in 1 until placed.size) assertTrue(placed[i].y - placed[i - 1].y >= 10f - 0.001f)
        assertEquals(100f, placed[0].y, 0.001f)
    }

    @Test
    fun tagsPushedOffAnEdgeStayInside() {
        val low = listOf(Item("A", -1.0, 195f), Item("B", -1.1, 197f), Item("C", -1.2, 199f))
        val placed = MarketLabels.place(low, top = 0f, bottom = 200f, height = 10f)
        assertEquals(195f, placed.last().y, 0.001f)
        assertEquals(175f, placed.first().y, 0.001f)
        val high = MarketLabels.place(listOf(Item("D", 4.0, -30f), Item("E", 3.9, 2f)), top = 0f, bottom = 200f, height = 10f)
        assertEquals(5f, high.first().y, 0.001f)
        assertEquals(15f, high.last().y, 0.001f)
    }

    @Test
    fun tooManyKeepTheHighestAndLowestMovers() {
        val items = listOf(
            Item("UP1", 4.0, 10f), Item("UP2", 3.0, 20f), Item("MID", 0.5, 30f),
            Item("DOWN2", -0.5, 40f), Item("DOWN1", -1.0, 50f),
        )
        // Three tags fit in 30: the two highest and the lowest movers.
        val placed = MarketLabels.place(items, top = 0f, bottom = 30f, height = 10f)
        assertEquals(listOf("UP1", "UP2", "DOWN1"), placed.map { it.symbol })
        assertTrue(placed.all { it.y in 5f..25f })
    }

    @Test
    fun noRoomGivesNoTags() {
        assertTrue(MarketLabels.place(listOf(Item("SBIN", 1.0, 5f)), top = 0f, bottom = 8f, height = 10f).isEmpty())
        assertTrue(MarketLabels.place(emptyList(), top = 0f, bottom = 200f, height = 10f).isEmpty())
    }
}
