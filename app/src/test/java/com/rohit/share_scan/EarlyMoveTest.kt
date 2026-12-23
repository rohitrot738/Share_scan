package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarlyMoveTest {
    @Test
    fun candidateBetweenTwoAndEightPercent() {
        val i = EarlyMove.inputs(prevClose = 100.0, price = 103.0, high = 104.0, low = 99.0, volume = 5e5, vol50 = 1e6, spikes60 = 0)!!
        assertEquals(0.03, i.rise, 1e-9)
        assertEquals(0.5, i.pace, 1e-9)
        assertEquals(103.0 / 104.0 - 1, i.offHigh, 1e-9)
        assertFalse(i.jumper)
        assertTrue(i.candidate)
    }

    @Test
    fun belowTwoPercentIsNotACandidate() {
        assertFalse(EarlyMove.inputs(100.0, 101.9, 102.0, 99.0, 5e5, 1e6, 0)!!.candidate)
    }

    @Test
    fun eightPercentHighIsNotACandidate() {
        // Opened 8%+ up, or touched 8% before now: the move the table is about has already happened.
        assertFalse(EarlyMove.inputs(100.0, 105.0, 108.0, 104.0, 5e5, 1e6, 0)!!.candidate)
        assertFalse(EarlyMove.inputs(100.0, 108.5, 109.0, 108.0, 5e5, 1e6, 0)!!.candidate)
    }

    @Test
    fun lockedAtLimitIsNotACandidate() {
        // A 5% band share stuck at its upper limit since the open: nobody could buy it.
        assertFalse(EarlyMove.inputs(100.0, 105.0, 105.0, 105.0, 5e5, 1e6, 0)!!.candidate)
    }

    @Test
    fun unknownVol50IsNotACandidate() {
        assertFalse(EarlyMove.inputs(100.0, 103.0, 104.0, 99.0, 5e5, Double.NaN, 0)!!.candidate)
        assertFalse(EarlyMove.inputs(100.0, 103.0, 104.0, 99.0, 5e5, 0.0, 0)!!.candidate)
    }

    @Test
    fun noPreviousCloseHasNoInputs() {
        assertNull(EarlyMove.inputs(0.0, 103.0, 104.0, 99.0, 5e5, 1e6, 0))
        assertNull(EarlyMove.inputs(100.0, Double.NaN, 104.0, 99.0, 5e5, 1e6, 0))
    }

    @Test
    fun jumperFromSpikes() {
        assertTrue(EarlyMove.inputs(100.0, 103.0, 104.0, 99.0, 5e5, 1e6, 1)!!.jumper)
        assertFalse(EarlyMove.inputs(100.0, 103.0, 104.0, 99.0, 5e5, 1e6, 0)!!.jumper)
    }

    @Test
    fun spikesAndVolumeLikeTheRowsBuilder() {
        val close = doubleArrayOf(100.0, 101.0, 100.0, 102.0, 103.0)
        // Session 2's high is 9% over session 1's close; session 4's 7.8% over session 3's.
        val high = doubleArrayOf(100.0, 101.0, 110.09, 102.0, 109.956)
        assertEquals(1, EarlyMove.spikes60(close, high, 4))
        assertEquals(1, EarlyMove.spikes60(close, high, 2))
        assertEquals(0, EarlyMove.spikes60(close, high, 1))
        val volume = DoubleArray(60) { (it + 1).toDouble() }
        // The 50 sessions to session 59: volumes 11..60.
        assertEquals((11..60).sum().toDouble() / 50, EarlyMove.vol50(volume, 59), 1e-9)
        assertEquals((1..3).sum().toDouble() / 3, EarlyMove.vol50(volume, 2), 1e-9)
    }

    @Test
    fun checkpointIsTheLatestNotAfter() {
        // From 09:20, as the 5-minute bars allow.
        assertNull(EarlyMove.checkpoint(4.9))
        assertEquals(5, EarlyMove.checkpoint(5.0))
        assertEquals(20, EarlyMove.checkpoint(29.9))
        assertEquals(30, EarlyMove.checkpoint(30.0))
        assertEquals(45, EarlyMove.checkpoint(52.0))
        assertEquals(180, EarlyMove.checkpoint(210.0))
    }

    @Test
    fun bandCountsEdgesAtOrBelow() {
        val rise = listOf(0.03, 0.04, 0.05, 0.06)
        assertEquals(1, EarlyMove.band(0.03, rise))
        assertEquals(0, EarlyMove.band(0.0299, rise))
        assertEquals(4, EarlyMove.band(0.07, rise))
        val off = listOf(-0.03, -0.01)
        assertEquals(2, EarlyMove.band(-0.005, off))
        assertEquals(1, EarlyMove.band(-0.02, off))
        assertEquals(0, EarlyMove.band(-0.031, off))
    }
}
