package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

/** [BidAskFormat]: the numbers of the live Bid/Ask strip. */
class BidAskFormatTest {
    @Test
    fun `quantities are grouped the indian way`() {
        assertEquals("0", BidAskFormat.grouped(0))
        assertEquals("999", BidAskFormat.grouped(999))
        assertEquals("1,000", BidAskFormat.grouped(1_000))
        assertEquals("1,85,000", BidAskFormat.grouped(185_000))
        assertEquals("1,23,45,678", BidAskFormat.grouped(12_345_678))
        assertEquals("-1,250", BidAskFormat.grouped(-1_250))
    }

    @Test
    fun `a price has two decimals and a missing one is a dash`() {
        assertEquals("812.30", BidAskFormat.price(BigDecimal("812.3")))
        assertEquals("0.05", BidAskFormat.price(BigDecimal("0.05")))
        assertEquals("—", BidAskFormat.price(null))
    }

    @Test
    fun `no totals give no share`() {
        assertNull(BidAskFormat.buyShare(0, 0))
    }

    @Test
    fun `the buy share is buyers over both`() {
        assertEquals(0.5f, BidAskFormat.buyShare(100, 100)!!, 0.0001f)
        assertEquals(185_000f / 325_000f, BidAskFormat.buyShare(185_000, 140_000)!!, 0.0001f)
        assertEquals(1f, BidAskFormat.buyShare(10, 0)!!, 0.0001f)
    }

    @Test
    fun `a level's share is its quantity over the largest`() {
        assertEquals(0.25f, BidAskFormat.levelShare(250, 1_000), 0.0001f)
        assertEquals(0f, BidAskFormat.levelShare(10, 0), 0.0001f)
        assertEquals(1f, BidAskFormat.levelShare(2_000, 1_000), 0.0001f)
    }
}
