package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

/** [LineWatch] and [NseScanner.askThroughOutage]: what a scan does when the internet goes away under it. */
class LineWatchTest {
    private var clock = 1_000L
    private val sleeps = mutableListOf<Long>()
    private val gate = RateGate(burst = 100, perSecond = 1_000.0, now = { clock }, sleep = { sleeps += it; clock += it })
    private val line = LineWatch(strikes = 3, giveUpMs = 60_000, now = { clock })

    @Test
    fun aRequestThatFailsAloneIsNotADeadLine() {
        assertFalse(line.missed())
        assertFalse(line.missed())
        line.answered()
        assertFalse(line.missed())
        clock += 600_000

        assertFalse(line.lost)
    }

    @Test
    fun failuresInARowAreADeadLineAndItIsGivenUpOnAfterAMinute() {
        line.missed()
        line.missed()
        assertTrue(line.missed())
        clock += 59_999
        assertFalse(line.lost)
        clock += 1

        assertTrue(line.lost)
    }

    @Test
    fun aLineGivenUpOnStaysLostSoAScanNeverSkipsSharesAndGoesOn() {
        repeat(3) { line.missed() }
        clock += 60_000
        assertTrue(line.lost)
        line.answered()

        assertTrue(line.lost)
    }

    @Test
    fun aFailureOfItsOwnIsLeftToTheScansSecondTry() {
        var asked = 0
        assertNull(NseScanner.askThroughOutage(gate, line, { false }) { asked++; throw IOException("reset") })

        assertEquals(1, asked)
        assertEquals(emptyList<Long>(), sleeps)
    }

    @Test
    fun aShortOutageIsWaitedOutAndTheSameShareAskedAgain() {
        repeat(3) { line.missed() }
        var asked = 0
        val got = NseScanner.askThroughOutage(gate, line, { false }) { if (++asked <= 3) throw UnknownHostException("query1") else "chart" }

        assertEquals("chart", got)
        assertEquals(4, asked)
        assertTrue("waited ${sleeps.sum()} ms", sleeps.sum() in 15_000L..16_000L)
        assertFalse(line.lost)
    }

    @Test
    fun aLongOutageEndsWithoutAnAnswerWithinAboutAMinute() {
        val before = clock
        repeat(3) { NseScanner.askThroughOutage(gate, line, { false }) { throw IOException("no route") } }

        assertTrue(line.lost)
        assertTrue("took ${clock - before} ms", clock - before in 60_000L..70_000L)
    }

    @Test
    fun aServerDownCountsLikeADeadLineButAnUnknownShareDoesNot() {
        repeat(5) { NseScanner.askThroughOutage(gate, line, { false }) { throw HttpStatusException(404) } }
        clock += 600_000
        assertFalse(line.lost)

        repeat(3) { NseScanner.askThroughOutage(gate, line, { false }) { throw HttpStatusException(503) } }
        assertTrue(line.lost)
    }

    @Test
    fun aLimitIsWaitedOutAndIsNoOutage() {
        var asked = 0
        val got = NseScanner.askThroughOutage(gate, line, { false }) { if (++asked <= 4) throw HttpStatusException(429) else "chart" }

        assertEquals("chart", got)
        assertFalse(line.lost)
    }

    @Test
    fun aStopSendsNothingMore() {
        var asked = 0
        assertNull(NseScanner.askThroughOutage(gate, line, { true }) { asked++ })
        assertEquals(0, asked)
    }
}
