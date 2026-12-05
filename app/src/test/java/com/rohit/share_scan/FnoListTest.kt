package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Test

/** [FnoList]: NSE's F&O lot-size file read for its shares, indices left out. */
class FnoListTest {
    // The file's own layout (nsearchives, Dec 2026): indices first, then a row naming the shares' part.
    private val csv = "UNDERLYING                          ,SYMBOL    ,DEC-26     ,JAN-27     \n" +
        "NIFTY 50                            ,NIFTY     ,65         ,65         \n" +
        "NIFTY FPI 150                       ,NIFTYFPI  ,1100       ,1100       \n" +
        "Derivatives on Individual Securities,Symbol    ,DEC-26     ,JAN-27     \n" +
        "360 ONE WAM LIMITED                 ,360ONE    ,500        ,500        \n" +
        "MAHINDRA & MAHINDRA LTD             ,M&M       ,350        ,350        \n" +
        "BAJAJ AUTO LTD                      ,BAJAJ-AUTO,75         ,75         \n" +
        "STATE BANK OF INDIA                 ,SBIN      ,750        ,750        \n" +
        "STATE BANK OF INDIA                 ,SBIN      ,750        ,750        \n"

    @Test
    fun readsTheSharesAfterTheIndicesKeepingAmpersandsAndDashes() {
        assertEquals(listOf("360ONE", "M&M", "BAJAJ-AUTO", "SBIN"), FnoList.parse(csv))
    }

    @Test
    fun withoutTheSharesRowIndicesAreStillLeftOut() {
        val noMarker = csv.lines().filterNot { it.startsWith("Derivatives") }.joinToString("\n")
        assertEquals(listOf("360ONE", "M&M", "BAJAJ-AUTO", "SBIN"), FnoList.parse(noMarker))
    }

    @Test
    fun anEmptyOrBlockedAnswerGivesNothing() {
        assertEquals(emptyList<String>(), FnoList.parse(""))
        assertEquals(emptyList<String>(), FnoList.parse("<html><body>Access Denied</body></html>"))
    }

    @Test
    fun theBundledListIsAJsonArrayOfSymbols() {
        assertEquals(listOf("SBIN", "M&M"), FnoList.bundled("[\"SBIN\",\"M&M\"]"))
        assertEquals(emptyList<String>(), FnoList.bundled("not json"))
    }
}
