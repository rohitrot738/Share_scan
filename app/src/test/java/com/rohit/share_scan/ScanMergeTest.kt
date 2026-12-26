package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** [ScanOutput.over]: a scan cut short keeps the shares it did not reach from the scan before. */
class ScanMergeTest {
    private fun row(symbol: String, price: Double, score: Double) =
        ScanResult(symbol = symbol, price = price, score = score, rvol = 1.0, change5d = 0.0)

    private val old = ScanOutput(
        listOf(row("TCS", 100.0, 80.0), row("INFY", 50.0, 70.0), row("SBIN", 20.0, 60.0)),
        marketCapDate = LocalDate.of(2026, 12, 24),
        unscanned = listOf(row("OLDNO", 0.0, 0.0)),
    )

    @Test
    fun aScanTheInternetCutKeepsTheOldRowsItDidNotReachAndSaysItWasCut() {
        val fresh = ScanOutput(listOf(row("INFY", 55.0, 75.0)), null, stopped = true, lost = true, unscanned = listOf(row("SBIN", 0.0, 0.0)))
        val kept = fresh.over(old)

        assertEquals(mapOf("INFY" to 55.0, "TCS" to 100.0, "SBIN" to 20.0), kept.results.associate { it.symbol to it.price })
        assertEquals(listOf("OLDNO"), kept.unscanned.map { it.symbol })
        assertEquals(LocalDate.of(2026, 12, 24), kept.marketCapDate)
        assertTrue(kept.stopped)
        assertTrue(kept.lost)
    }

    @Test
    fun liveModeOutOfTimeReadsAsTheWholeScanItWasMergedInto() {
        val kept = ScanOutput(listOf(row("INFY", 55.0, 75.0)), null, stopped = true).over(old)

        assertEquals(3, kept.results.size)
        assertFalse(kept.stopped)
        assertFalse(kept.lost)
    }
}
