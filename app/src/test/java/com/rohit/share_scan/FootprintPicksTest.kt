package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Test

/** Menu → Footprint और Order Flow's shares for a live footprint ([FootprintPicks]). */
class FootprintPicksTest {
    private data class Share(val symbol: String, val nse: Boolean = true)

    private fun picks(shares: List<Share>, starred: Set<String>, top: Int = FootprintPicks.TOP) =
        FootprintPicks.of(shares, starred, { it.symbol }, { it.nse }, top)

    @Test
    fun starredComeFirstFromAToZAndAreNotRepeatedInTheTop() {
        val got = picks(listOf(Share("TCS"), Share("INFY"), Share("ACC"), Share("WIPRO")), setOf("WIPRO", "ACC"))
        assertEquals(listOf("ACC", "WIPRO"), got.starred.map { it.symbol })
        assertEquals(listOf("TCS", "INFY"), got.top.map { it.symbol })
    }

    @Test
    fun theTopKeepsTheScansOrderAndStopsAtItsSize() {
        val got = picks((1..30).map { Share("S$it") }, emptySet(), top = 20)
        assertEquals((1..20).map { "S$it" }, got.top.map { it.symbol })
    }

    @Test
    fun bseSharesAreLeftOutAsTheLiveFootprintIsForNseOnly() {
        val got = picks(listOf(Share("BSEONLY", nse = false), Share("TCS"), Share("STARBSE", nse = false)), setOf("STARBSE"))
        assertEquals(emptyList<String>(), got.starred.map { it.symbol })
        assertEquals(listOf("TCS"), got.top.map { it.symbol })
    }

    @Test
    fun aShareListedTwiceIsOfferedOnce() {
        val got = picks(listOf(Share("TCS"), Share("INFY"), Share("TCS"), Share("INFY")), setOf("INFY"))
        assertEquals(listOf("INFY"), got.starred.map { it.symbol })
        assertEquals(listOf("TCS"), got.top.map { it.symbol })
    }
}
