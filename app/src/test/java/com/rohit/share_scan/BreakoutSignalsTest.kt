package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BreakoutSignalsTest {
    /** Daily candles, oldest first; nulls stand in for Yahoo's JSON nulls. */
    private class Candles {
        val closes = ArrayList<Double?>()
        val highs = ArrayList<Double?>()
        val lows = ArrayList<Double?>()
        val volumes = ArrayList<Double?>()

        fun add(close: Double?, high: Double?, low: Double?, volume: Double?) {
            closes += close
            highs += high
            lows += low
            volumes += volume
        }

        fun analyse() = BreakoutSignals.analyse(closes, highs, lows, volumes)
    }

    /**
     * Forty sessions of steady advance into a 19-session base that holds within about 3% just under 141.6, on
     * drying volume, then a close a hair under that resistance on [lastVolume] shares.
     */
    private fun tightBase(lastVolume: Double = 1_600_000.0) = Candles().apply {
        for (i in 0 until 40) add(100.0 + i, 101.5 + i, 98.5 + i, 1_000_000.0)
        val base = listOf(139.0, 140.0, 140.5, 139.5, 140.8, 141.0, 139.8, 140.2, 140.9, 139.6)
        for (i in 0 until 19) {
            val close = base[i % base.size]
            add(close, close + 0.6, close - 0.6, 700_000.0 - i * 10_000.0)
        }
        add(141.2, 141.5, 140.4, lastVolume)
    }

    /** Sixty sessions sliding from 200 to about 141 with 8% daily ranges and erratic volume. */
    private fun sloppyDowntrend() = Candles().apply {
        for (i in 0 until 60) {
            val close = 200.0 - i + if (i % 2 == 0) 3.0 else -3.0
            add(close, close * 1.04, close * 0.96, if (i % 3 == 0) 1_500_000.0 else 600_000.0)
        }
    }

    private fun BreakoutSignals.Signals.part(key: String) = parts.first { it.key == key }.value

    @Test
    fun tightBaseUnderResistanceOutscoresSloppyDowntrend() {
        val setup = tightBase().analyse()!!
        val falling = sloppyDowntrend().analyse()!!
        assertTrue("setup ${setup.score} vs falling ${falling.score}", setup.score > falling.score + 30.0)
        for (key in listOf(ScoreKeys.BREAKOUT, ScoreKeys.TREND, ScoreKeys.VOLUME, ScoreKeys.MOMENTUM)) {
            assertTrue(key, setup.part(key) > falling.part(key))
        }
        assertEquals(StockFormat.Tier.STRONG, StockFormat.tier(setup.score))
        assertEquals(StockFormat.Tier.WEAK, StockFormat.tier(falling.score))
    }

    @Test
    fun scoreIsTheWeightedSumOfSpreadParts() {
        val signals = tightBase().analyse()!!
        assertEquals(BreakoutSignals.WEIGHTS.keys.toList() + ScoreKeys.SUPPORT, signals.parts.map { it.key })
        // The weighted parts add up to 1; the support bonus comes on top.
        val weighted = signals.parts.filter { it.key != ScoreKeys.SUPPORT }
        assertEquals(1.0, weighted.sumOf { it.weight }, 1e-9)
        for (part in weighted) assertTrue(part.key, part.value > 0.0 && part.value < 100.0)
        val bonus = signals.parts.single { it.key == ScoreKeys.SUPPORT }
        assertEquals(BreakoutSignals.SUPPORT_BONUS, bonus.weight, 1e-12)
        assertEquals((signals.support?.strength ?: 0.0), bonus.value, 1e-9)
        assertEquals(signals.parts.sumOf { it.value * it.weight }, signals.score, 1e-9)

        // Stronger confirmation still ranks higher instead of tying at a cap.
        val louder = tightBase(lastVolume = 6_000_000.0).analyse()!!
        val loudest = tightBase(lastVolume = 20_000_000.0).analyse()!!
        assertTrue(louder.score > signals.score)
        assertTrue(loudest.score > louder.score)
        assertTrue(loudest.score < 100.0)
        assertEquals(1_600_000.0 / 629_500.0, signals.rvol, 1e-9)
        assertEquals((141.2 / 140.8 - 1.0) * 100.0, signals.change5d, 1e-9)
    }

    @Test
    fun factorsRebuildEveryPartByItsFormula() {
        for (signals in listOf(tightBase().analyse()!!, sloppyDowntrend().analyse()!!)) {
            val f = signals.factors!!
            fun soft(points: Double) = BreakoutSignals.soft(points)
            assertEquals(soft(0.55 * f.proximity + 0.30 * f.tightness + 0.15 * f.position), signals.part(ScoreKeys.BREAKOUT), 1e-9)
            assertEquals(Math.min(110.0, (f.narrow + f.calmed) / 2.0), f.tightness, 1e-9)
            assertEquals(
                soft(50.0 + 6.0 * f.above20 + 8.0 * f.slope20 + 4.0 * f.above50!! + 5.0 * f.stacked!!),
                signals.part(ScoreKeys.TREND),
                1e-9,
            )
            assertEquals(50.0 + 25.0 * kotlin.math.log2(signals.rvol), f.expansion, 1e-9)
            assertEquals(soft(0.6 * f.expansion + 0.4 * f.dryUp), signals.part(ScoreKeys.VOLUME), 1e-9)
            assertEquals(soft(f.liquidityRaw), signals.part(ScoreKeys.LIQUIDITY), 1e-9)
            assertEquals(soft(50.0 + 4.0 * signals.change5d + 1.5 * f.change20), signals.part(ScoreKeys.MOMENTUM), 1e-9)
            assertEquals(signals.quietVolume, f.quiet, 1e-12)
            assertEquals(signals.medianTurnoverCr, f.medianTurnoverCr, 1e-12)
            assertEquals(signals.volume / f.average20, signals.rvol, 1e-9)
            // The latest ten sessions, the latest last.
            assertEquals(BreakoutSignals.RECENT_SESSIONS, f.volumes.size)
            assertEquals(signals.volume, f.volumes.last(), 0.0)
            assertEquals(BreakoutSignals.RECENT_SESSIONS, f.highs.size)
            assertTrue(f.highs.zip(f.lows).all { (high, low) -> high >= low })
        }
    }

    @Test
    fun structureFollowsItsDefinition() {
        val candles = Candles()
        for (i in 0 until 70) {
            val close = 100.0 + i
            // The latest high must not count towards the 20-day high, and an old low must not count towards low10.
            val high = if (i == 69) 500.0 else close + 2.0
            val low = if (i == 50) 1.0 else close - 2.0
            candles.add(close, high, low, 1_000.0)
        }
        val structure = candles.analyse()!!.structure
        assertEquals((10 until 70).map { 100.0 + it }, structure.closes)
        assertEquals(170.0, structure.high20, 1e-9)
        assertEquals(500.0, structure.high10!!, 1e-9)
        assertEquals(158.0, structure.low10, 1e-9)
        // Thirteen sessions with a true range of 4, then the latest: a 500 high over a 167 low.
        assertEquals((13 * 4.0 + 333.0) / 14.0, structure.atr14, 1e-9)
        assertEquals(159.5, structure.sma20, 1e-9)
        assertEquals(144.5, structure.sma50!!, 1e-9)

        val stock = ScanResult("LINEAR", 169.0, 50.0, 1.0, 0.0, structure = structure)
        assertEquals(1.0 / 170.0 * 100.0, stock.belowHigh20Pct!!, 1e-9)
        assertEquals((500.0 - 158.0) / 329.0 * 100.0, stock.baseRangePct!!, 1e-9)
        // 1–4 weeks back the lows are 163, 158, 153 and the old 1, under the latest 500 high.
        val weeks = listOf(163.0, 158.0, 153.0, 1.0).map { BreakoutSignals.rangePct(500.0, it) }
        assertEquals(weeks, structure.weekRanges)
        assertEquals(stock.baseRangePct!!, stock.rangePct(BreakoutSignals.BASE_WEEKS)!!, 1e-9)
        assertEquals((169.0 / 144.5 - 1.0) * 100.0, stock.vsSma50Pct!!, 1e-9)
    }

    @Test
    fun shortHistoryHasNoFiftyDayAverage() {
        val candles = Candles()
        for (i in 0 until 40) candles.add(100.0 + i, 101.0 + i, 99.0 + i, 5_000.0)
        val signals = candles.analyse()!!
        assertNull(signals.structure.sma50)
        assertEquals(40, signals.structure.closes.size)
        assertNull(ScanResult("NEW", 139.0, 50.0, 1.0, 0.0, structure = signals.structure).vsSma50Pct)
    }

    @Test
    fun sessionsWithMissingValuesAreDroppedFromEverySeries() {
        val clean = tightBase()
        val dirty = Candles()
        for (i in clean.closes.indices) {
            when (i) {
                10 -> dirty.add(null, null, null, null)
                25 -> dirty.add(130.0, null, 128.0, 900_000.0)
                41 -> dirty.add(140.0, 141.0, 139.0, null)
                50 -> dirty.add(Double.NaN, 141.0, 139.0, 800_000.0)
            }
            dirty.add(clean.closes[i], clean.highs[i], clean.lows[i], clean.volumes[i])
        }
        // A session still forming: no close yet, but Yahoo already reports some volume.
        dirty.add(null, 142.0, 140.0, 50_000.0)
        assertEquals(clean.analyse(), dirty.analyse())

        val short = Candles()
        for (i in 0 until 20) short.add(100.0, 101.0, 99.0, 1_000.0)
        short.add(null, 101.0, 99.0, 1_000.0)
        assertNull(short.analyse())
        short.add(100.0, 101.0, 99.0, 1_000.0)
        assertNotNull(short.analyse())
    }

    @Test
    fun badBarsAreRepairedOrSkipped() {
        val candles = Candles()
        for (i in 0 until 25) candles.add(100.0, 101.0, 99.0, 1_000.0)
        candles.add(-1.0, 101.0, 99.0, 1_000.0)
        candles.add(100.0, 101.0, 99.0, -5.0)
        // High and low swapped: still read as a 99–101 candle.
        candles.add(100.0, 99.0, 101.0, 1_000.0)
        val signals = candles.analyse()!!
        assertEquals(26, signals.structure.closes.size)
        assertEquals(101.0, signals.structure.high10!!, 1e-9)
        assertEquals(99.0, signals.structure.low10, 1e-9)
    }

    @Test
    fun softCapKeepsOrderWithoutReachingTheEdges() {
        assertEquals(50.0, BreakoutSignals.soft(50.0), 0.0)
        assertEquals(85.0, BreakoutSignals.soft(85.0), 1e-12)
        assertEquals(15.0, BreakoutSignals.soft(15.0), 1e-12)
        assertTrue(BreakoutSignals.soft(120.0) < BreakoutSignals.soft(160.0))
        assertTrue(BreakoutSignals.soft(160.0) < 100.0)
        assertTrue(BreakoutSignals.soft(-40.0) > 0.0)
        assertTrue(BreakoutSignals.soft(-40.0) < BreakoutSignals.soft(0.0))
        assertEquals(0.0, BreakoutSignals.soft(Double.NaN), 0.0)
    }

    @Test
    fun theWeeklyCandleIsFiveSessionsToTheClose() {
        // 100 sessions: each 5-session week a point higher than the week before, its last day closing at its top.
        val c = Candles()
        for (i in 0 until 100) {
            val week = i / 5
            val base = 100.0 + week
            val top = i % 5 == 4
            c.add(if (top) base + 1.9 else base + 0.5, base + 2.0, base - 0.5 + (i % 5) * 0.1, 1e6)
        }
        val s = c.analyse()!!
        assertEquals(100.0, s.weeklyRsi!!, 1e-9)  // every week up
        assertTrue(s.weeklyRisingLows)
        assertEquals((119 + 1.9 - (119 - 0.5)) / 2.5, s.weekClosePosition, 1e-9)
        val w = BreakoutSignals.weekly(doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(1.0, 2.0, 3.0))
        assertNull(w.rsi)  // under fifteen weeks
        assertTrue(!w.risingLows)  // under three weeks
    }

    @Test
    fun aLowerWeeklyLowBreaksTheRisingLows() {
        // Weeks' lows, oldest first: 99, 90 (a dip on the 8th session), 101.
        val close = DoubleArray(15) { 103.0 }
        val high = DoubleArray(15) { 105.0 }
        val low = DoubleArray(15) { i -> if (i == 7) 90.0 else 99.0 + i / 5 }
        val w = BreakoutSignals.weekly(close, high, low)
        assertTrue(!w.risingLows)
        assertEquals((103.0 - 101.0) / (105.0 - 101.0), w.closePosition, 1e-9)
    }
}
