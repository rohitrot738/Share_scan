package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [FnoSectors]: the बाज़ार screen's sector names for the F&O shares. */
class FnoSectorsTest {
    private val fine = FnoSectors.parse("""{"v":1,"updated":"2026-12-06","sectors":{"SBIN":"PSU BANK","HDFCBANK":"BANK"}}""")

    @Test
    fun fineNameFirst() {
        assertEquals("PSU BANK", FnoSectors.label("SBIN", "Financial Services", fine))
        assertEquals("BANK", FnoSectors.label("HDFCBANK", "Financial Services", fine))
    }

    @Test
    fun industryShortName() {
        assertEquals("CAP GOODS", FnoSectors.label("BEL", "Capital Goods", fine))
        assertEquals("CEMENT", FnoSectors.label("ULTRACEMCO", "Construction Materials", fine))
        assertEquals("FINANCE", FnoSectors.label("BAJFINANCE", "Financial Services", fine))
        assertEquals("AUTO", FnoSectors.label("TATAMOTORS", "Automobile and Auto Components", fine))
    }

    @Test
    fun unknownIndustryUpperCased() {
        assertEquals("SPACE MINING", FnoSectors.label("NEWCO", "Space Mining", fine))
    }

    @Test
    fun noIndustryIsOther() {
        assertEquals("OTHER", FnoSectors.label("NEWCO", "", fine))
        assertEquals("OTHER", FnoSectors.label("NEWCO", SectorBook.OTHER, fine))
    }

    @Test
    fun badJsonIsEmpty() {
        assertTrue(FnoSectors.parse("not json").isEmpty())
        assertTrue(FnoSectors.parse("""{"v":1}""").isEmpty())
    }
}
