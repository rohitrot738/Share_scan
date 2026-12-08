package com.rohit.share_scan

import com.rohit.share_scan.MarketSeries.Line
import com.rohit.share_scan.MarketSeries.Point
import com.rohit.share_scan.MarketSnapshot.Share
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [MarketSnapshot]: the बाज़ार screen's counts, sectors, buyers and sellers from every F&O share. */
class MarketSnapshotTest {
    private val nine15 = 1_796_355_900L

    private fun share(symbol: String, sector: String, change: Double, flow: Double = 0.0, line: Line? = null) =
        Share(symbol, sector, change, line, flow, price = 100.0 * (1 + change / 100.0))

    private val market = listOf(
        share("SBIN", "PSU BANK", 1.2, flow = 9e7),
        share("PNB", "PSU BANK", -0.4, flow = 2e7),
        share("HDFCBANK", "BANK", 0.6, flow = 5e7),
        share("SUNPHARMA", "PHARMA", -0.9, flow = -6e7),
        share("CIPLA", "PHARMA", -0.5, flow = -1e7),
        share("DLF", "REALTY", 2.1, flow = 3e7),
        share("TCS", "IT", 0.0, flow = -4e7),
    )

    @Test
    fun countsAndBreadth() {
        val s = MarketSnapshot.of(market, nifty = 0.4, flowReady = true)
        // TCS is flat: neither.
        assertEquals(3, s.bullish)
        assertEquals(3, s.bearish)
        assertEquals(0.5f, s.breadth, 1e-6f)
        assertEquals(listOf("DLF", "SBIN", "HDFCBANK", "TCS", "PNB", "CIPLA", "SUNPHARMA"), s.shares.map { it.symbol })
    }

    @Test
    fun sectorsRankedByMeanChange() {
        val s = MarketSnapshot.of(market, nifty = 0.4, flowReady = true)
        assertEquals(listOf("REALTY", "BANK", "PSU BANK", "IT", "PHARMA"), s.sectors.map { it.name })
        val psu = s.sectors.first { it.name == "PSU BANK" }
        assertEquals(0.4, psu.change, 1e-9)
        assertEquals(1, psu.up)
        assertEquals(1, psu.down)
        assertEquals(1.1e8, psu.flow, 1.0)
        assertEquals(listOf("SBIN", "PNB"), psu.symbols)
    }

    @Test
    fun leadingAndLagging() {
        val s = MarketSnapshot.of(market, nifty = 0.4, flowReady = true)
        assertEquals("REALTY", s.leading?.name)
        assertEquals("PHARMA", s.lagging?.name)
        assertEquals(-0.7, s.lagging!!.change, 1e-9)
    }

    @Test
    fun everyShareUpAndOneSector() {
        val s = MarketSnapshot.of(listOf(share("SBIN", "PSU BANK", 1.0), share("PNB", "PSU BANK", 0.5)), nifty = null, flowReady = false)
        assertEquals(1f, s.breadth, 0f)
        assertEquals(0, s.bearish)
        assertNull(s.leading)
        assertNull(s.lagging)
    }

    @Test
    fun buyersAndSellersTopThree() {
        val s = MarketSnapshot.of(market, nifty = 0.4, flowReady = true)
        assertEquals(listOf("PSU BANK", "BANK", "REALTY"), s.buyers.map { it.name })
        assertEquals(listOf("PHARMA", "IT"), s.sellers.map { it.name })
        assertEquals(listOf("SBIN", "HDFCBANK", "DLF", "PNB"), s.buyShares)
        assertEquals(listOf("SUNPHARMA", "TCS", "CIPLA"), s.sellShares)
    }

    @Test
    fun flowNotReadyHasNoBuyersOrSellers() {
        val s = MarketSnapshot.of(market, nifty = 0.4, flowReady = false)
        assertTrue(s.buyers.isEmpty())
        assertTrue(s.sellers.isEmpty())
        assertTrue(s.buyShares.isEmpty())
        assertTrue(s.sellShares.isEmpty())
    }

    @Test
    fun ringsOnTheThreeEachEnd() {
        val s = MarketSnapshot.of(market, nifty = 0.4, flowReady = true)
        assertEquals(setOf("DLF", "SBIN", "HDFCBANK", "PNB", "CIPLA", "SUNPHARMA"), s.ringed)
    }

    @Test
    fun outlierDoesNotFlattenTheLines() {
        val calm = (1..50).map { i ->
            val c = 100.0
            share("S$i", "IT", 0.5, line = Line(c, listOf(Point(nine15, c * 1.005), Point(nine15 + 300, c * 0.99), Point(nine15 + 600, c * 1.01))))
        }
        val wild = share("WILD", "IT", 18.0, line = Line(100.0, listOf(Point(nine15, 110.0), Point(nine15 + 300, 115.0), Point(nine15 + 600, 118.0))))
        val s = MarketSnapshot.of(calm + wild, nifty = 0.3, flowReady = false)
        assertTrue("high ${s.lineHigh}", s.lineHigh < 2.0)
        assertTrue("low ${s.lineLow}", s.lineLow < -1.0 && s.lineLow > -2.0)
        assertEquals(nine15, s.firstAt)
        assertEquals(nine15 + 600, s.lastAt)
    }

    @Test
    fun emptyMarket() {
        val s = MarketSnapshot.EMPTY
        assertEquals(0, s.bullish)
        assertEquals(0, s.bearish)
        assertTrue(s.sectors.isEmpty())
        assertNull(s.leading)
        assertEquals(2.0, s.range, 0.0)
        assertTrue(s.lineLow < 0.0 && s.lineHigh > 0.0)
        assertEquals(0L, s.firstAt)
    }
}
