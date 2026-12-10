package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Test

class SambhavnaNumbersTest {
    @Test
    fun theAverageTradeKeepsItsSignAndOneDecimal() {
        assertEquals("+0.1%", SambhavnaNumbers.signed(0.001))
        assertEquals("−4.3%", SambhavnaNumbers.signed(-0.043))
        assertEquals("+5.7%", SambhavnaNumbers.signed(0.0572))
        assertEquals("—", SambhavnaNumbers.signed(null))
    }

    @Test
    fun anAverageThatRoundsToNothingHasNoSign() {
        assertEquals("0.0%", SambhavnaNumbers.signed(-0.00004))
        assertEquals("0.0%", SambhavnaNumbers.signed(0.0))
        assertEquals("−0.1%", SambhavnaNumbers.signed(-0.0006))
    }

    @Test
    fun aShareIsAWholePercent() {
        assertEquals("68%", SambhavnaNumbers.pct(0.683))
        assertEquals("—", SambhavnaNumbers.pct(null))
    }
}
