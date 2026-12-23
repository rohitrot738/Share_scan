// Tests of learner/Intraday.kt, the 15-minute snapshots behind 🚀 उछाल शुरू (compiled and run by sambhavna.yml).
package com.rohit.share_scan.sambhavna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class IntradayTest {
    private val india = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 18)

    /** Daily arrays of 60 sessions ending on [day], each close 100 and volume 1,000, today's close [todayClose]. */
    private fun daily(todayClose: Double = 109.0, todayHigh: Double = 110.0): Triple<LongArray, DoubleArray, Pair<DoubleArray, DoubleArray>> {
        val n = 60
        val days = LongArray(n) { day.toEpochDay() - (n - 1 - it) }
        val close = DoubleArray(n) { 100.0 }
        val high = DoubleArray(n) { 100.5 }
        val volume = DoubleArray(n) { 1000.0 }
        close[n - 1] = todayClose
        high[n - 1] = todayHigh
        return Triple(days, close, high to volume)
    }

    private fun bar(time: String, close: Double, high: Double = close, low: Double = close, volume: Double = 100.0, on: LocalDate = day) =
        Intraday.Bar(on.atTime(LocalTime.parse(time)).atZone(india).toEpochSecond(), high, low, close, volume)

    private fun row(lines: List<String>): Map<String, String> {
        assertEquals(1, lines.size)
        return Intraday.HEADER.zip(lines[0].split(",")).toMap()
    }

    @Test
    fun checkpointSnapshotFromBarsSoFar() {
        val (days, close, hv) = daily()
        val bars = listOf(bar("09:15", 102.0, high = 102.5, low = 99.5, volume = 300.0), bar("09:30", 103.0, high = 103.4, low = 102.0, volume = 200.0))
        val r = row(Intraday.lines("ABC", "NSE", days, close, hv.first, hv.second, bars))
        assertEquals(day.toEpochDay().toString(), r["day"])
        assertEquals("100.00", r["prev_close"])
        assertEquals("109.00", r["close"])
        assertEquals("110.00", r["high"])
        assertEquals("1000.0", r["vol50"])
        assertEquals("0", r["jumper"])
        assertEquals("103.00", r["p30"])
        assertEquals("0.030000", r["rise30"])
        assertEquals("0.50000", r["pace30"])
        assertEquals(103.0 / 103.4 - 1, r.getValue("off30").toDouble(), 1e-5)
        assertEquals("1", r["cand30"])
        // No 09:45 bar: the 45-minute checkpoint and later are blank.
        assertEquals("", r["p45"])
        assertEquals("", r["cand180"])
    }

    @Test
    fun fiveMinuteBarsReachTheEarlyCheckpoints() {
        val (days, close, hv) = daily()
        val bars = listOf(bar("09:15", 102.0, high = 102.5, volume = 100.0), bar("09:20", 102.6, high = 102.8, volume = 100.0))
        val r = row(Intraday.lines("ABC", "NSE", days, close, hv.first, hv.second, bars, barMinutes = 5))
        assertEquals("102.00", r["p5"])
        assertEquals("102.60", r["p10"])
        assertEquals("0.20000", r["pace10"])
        assertEquals("1", r["cand10"])
        // No 09:25 bar: 15 minutes and later are blank.
        assertEquals("", r["p15"])
        assertEquals("", r["p30"])
    }

    @Test
    fun aCheckpointTheBarsDoNotEndOnIsBlank() {
        val (days, close, hv) = daily()
        val r = row(Intraday.lines("ABC", "NSE", days, close, hv.first, hv.second, listOf(bar("09:15", 102.0), bar("09:30", 103.0))))
        assertEquals("", r["p5"])
        assertEquals("", r["p10"])
        assertEquals("102.00", r["p15"])
        assertEquals("", r["p20"])
        assertEquals("103.00", r["p30"])
    }

    @Test
    fun sessionWithoutOpeningBarIsSkipped() {
        val (days, close, hv) = daily()
        val bars = listOf(bar("09:30", 103.0), bar("09:45", 103.0))
        assertTrue(Intraday.lines("ABC", "NSE", days, close, hv.first, hv.second, bars).isEmpty())
    }

    @Test
    fun holeBeforeCheckpointLeavesItBlank() {
        val (days, close, hv) = daily()
        // 09:30 is missing: 45 minutes would rest on two bars of three.
        val bars = listOf(bar("09:15", 102.0), bar("09:45", 103.0))
        val r = row(Intraday.lines("ABC", "NSE", days, close, hv.first, hv.second, bars))
        assertEquals("", r["p30"])
        assertEquals("", r["p45"])
    }

    @Test
    fun dayNotInTheDailyChartIsSkipped() {
        val (days, close, hv) = daily()
        val bars = listOf(bar("09:15", 102.0, on = day.plusDays(1)))
        assertTrue(Intraday.lines("ABC", "NSE", days, close, hv.first, hv.second, bars).isEmpty())
    }

    @Test
    fun lastHourFromTwoThirty() {
        val (days, close, hv) = daily(todayClose = 106.0)
        val bars = (0 until 25).map { i ->
            val t = LocalTime.of(9, 15).plusMinutes(15L * i).toString()
            // 105 at the 14:15 bar's close (offset 300); volume 100 a bar, 300 a bar from 14:30.
            bar(t, if (i == 20) 105.0 else 104.0, volume = if (i >= 21) 300.0 else 100.0)
        }
        val r = row(Intraday.lines("ABC", "NSE", days, close, hv.first, hv.second, bars))
        assertEquals(106.0 / 105.0 - 1, r.getValue("lh_chg").toDouble(), 1e-5)
        assertEquals(1200.0 / (21 * 100.0 + 1200.0), r.getValue("lh_vol").toDouble(), 1e-5)
    }

    @Test
    fun jumperFromThePreviousSixtySessions() {
        val (days, close, hv) = daily()
        hv.first[30] = 109.0  // 9% over the close before, 29 sessions before the evening before
        val r = row(Intraday.lines("ABC", "NSE", days, close, hv.first, hv.second, listOf(bar("09:15", 102.0))))
        assertEquals("1", r["jumper"])
    }
}
