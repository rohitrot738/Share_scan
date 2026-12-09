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
    fun aShareIsAWholePercent() {
        assertEquals("68%", SambhavnaNumbers.pct(0.683))
        assertEquals("—", SambhavnaNumbers.pct(null))
    }
}
