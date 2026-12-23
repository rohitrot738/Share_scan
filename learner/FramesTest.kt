// Tests of learner/Frames.kt, the candles of every size the learning compares (compiled and run by sambhavna.yml).
package com.rohit.share_scan.sambhavna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class FramesTest {
    private val india = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 18)

    private fun bar(time: String, close: Double, high: Double = close, low: Double = close, volume: Double = 100.0, on: LocalDate = day) =
        Intraday.Bar(on.atTime(LocalTime.parse(time)).atZone(india).toEpochSecond(), high, low, close, volume)

    @Test
    fun smallBarsJoinIntoBiggerOnes() {
        val bars = listOf(
            bar("09:15", 100.0, high = 101.0, low = 99.0, volume = 10.0),
            bar("09:16", 102.0, high = 103.0, low = 100.0, volume = 20.0),
            bar("09:17", 101.0, high = 102.0, low = 98.0, volume = 30.0),
            bar("09:18", 104.0, volume = 40.0),
        )
        val three = Frames.bucket(bars, 3)
        assertEquals(2, three.size)
        assertEquals(bars[0].start, three[0].start)
        assertEquals(103.0, three[0].high, 0.0)
        assertEquals(98.0, three[0].low, 0.0)
        assertEquals(101.0, three[0].close, 0.0)
        assertEquals(60.0, three[0].volume, 0.0)
        assertEquals(104.0, three[1].close, 0.0)
    }

    @Test
    fun barsOutsideTheSessionAreLeftOut() {
        val bars = listOf(bar("09:00", 90.0), bar("09:15", 100.0), bar("15:29", 101.0), bar("15:30", 102.0), bar("18:15", 103.0))
        assertEquals(listOf(100.0, 101.0), Frames.bucket(bars, 1).map { it.close })
    }

    @Test
    fun fourHourCandlesSplitTheSessionAt1315() {
        val bars = listOf("09:15", "10:15", "11:15", "12:15", "13:15", "14:15", "15:15").mapIndexed { i, t -> bar(t, 100.0 + i) }
        val four = Frames.bucket(bars, 240)
        assertEquals(listOf(103.0, 106.0), four.map { it.close })
    }

    @Test
    fun theFiveMeasuresAtABar() {
        val n = 50
        val close = DoubleArray(n) { if (it >= 45) 110.0 else 100.0 }
        val volume = DoubleArray(n) { if (it >= 45) 300.0 else 100.0 }
        val m = Frames.measures(close.copyOf(), close.copyOf(), close, volume, n - 1)
        assertEquals(110.0 / 102.5 - 1, m[0], 1e-9) // trend: over the mean of the last 20 closes
        assertEquals(10.0 / 110.0, m[1], 1e-9) // span: the last 20 bars' high-low over the close
        assertEquals(2.5, m[2], 1e-9) // vol: the last 5 bars' volume over the last 50
        assertEquals(1.0, m[3], 1e-9) // pos: at the top of the span
        assertEquals(0.1, m[4], 1e-9) // last: over the last 5 bars
    }

    @Test
    fun tooFewBarsLeaveAMeasureBlank() {
        val close = DoubleArray(30) { 100.0 + it }
        val m = Frames.measures(close, close, close, DoubleArray(30) { 1.0 }, 29)
        assertTrue(m[0].isFinite())
        assertTrue(m[2].isNaN()) // vol needs 50 bars
        val few = Frames.measures(close, close, close, DoubleArray(30) { 1.0 }, 10)
        assertTrue(few[0].isNaN())
        assertTrue(few[4].isFinite())
    }

    @Test
    fun aWeekIsTheFiveSessionsToTheClose() {
        val n = 300
        val close = DoubleArray(n) { 100.0 + it }
        val high = DoubleArray(n) { 101.0 + it }
        val low = DoubleArray(n) { 99.0 + it }
        val volume = DoubleArray(n) { 1.0 }
        val w = Frames.weekly(high, low, close, volume, n - 1)
        // Blocks end at 299, 294, ...: the last five blocks' closes 399 and 374 apart by 25.
        assertEquals(399.0 / 374.0 - 1, w[4], 1e-9)
        assertEquals(1.0, w[2], 1e-9)
        // The newest block's high is session 299's, the 20th block back starts at session 200: its low is 299.
        assertEquals((400.0 - 299.0) / 399.0, w[1], 1e-9)
        // Nothing after the close is read.
        val cut = Frames.weekly(high.copyOf(200), low.copyOf(200), close.copyOf(200), volume.copyOf(200), 199)
        assertEquals(Frames.weekly(high, low, close, volume, 199).toList(), cut.toList())
    }

    @Test
    fun oneLinePerSessionWithEveryCandle() {
        val other = day.minusDays(1)
        val days = longArrayOf(other.toEpochDay(), day.toEpochDay())
        fun session(on: LocalDate, minutes: Int, step: Int, from: Double) =
            (0 until 375 step step).mapIndexed { i, off -> bar(LocalTime.of(9, 15).plusMinutes(off.toLong()).toString(), from + i * 0.1, volume = 10.0, on = on) }
        val m5 = session(other, 375, 5, 100.0) + session(day, 375, 5, 110.0)
        val h1 = session(other, 375, 60, 100.0) + session(day, 375, 60, 110.0)
        val lines = Frames.lines("ABC", "NSE", days, emptyList(), m5, h1)
        assertEquals(2, lines.size)
        val r = Frames.HEADER.zip(lines[1].split(",")).toMap()
        assertEquals(day.toEpochDay().toString(), r["day"])
        assertEquals("", r["m1_trend"])
        assertEquals("", r["m3_trend"])
        assertTrue(r.getValue("m5_trend").isNotEmpty())
        assertTrue(r.getValue("m30_span").isNotEmpty())
        assertTrue(r.getValue("h1_last").isNotEmpty())
        // The 5-minute day's last bar is the latest close: at the top of its last 20 bars.
        assertEquals(1.0, r.getValue("m5_pos").toDouble(), 1e-6)
    }

    @Test
    fun aSessionTheDailyChartLacksIsSkipped() {
        val days = longArrayOf(day.minusDays(1).toEpochDay())
        val m5 = listOf(bar("09:15", 100.0), bar("09:20", 101.0))
        assertTrue(Frames.lines("ABC", "NSE", days, emptyList(), m5, emptyList()).isEmpty())
    }
}
