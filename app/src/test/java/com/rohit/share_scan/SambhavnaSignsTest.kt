package com.rohit.share_scan

import com.rohit.share_scan.SambhavnaSigns.Unit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class SambhavnaSignsTest {
    /** The learner's own list (learner/signs.py): every code its search may add, and the base signs. */
    private val learner = listOf("../learner/signs.py", "learner/signs.py").map(::File).first { it.exists() }.readText()

    private fun codes(name: String): Set<String> {
        val list = Regex("""(?m)^$name\s*=\s*\[(.*?)\]\s*$""", RegexOption.DOT_MATCHES_ALL).find(learner)!!.groupValues[1]
        return Regex("\"([a-z0-9_]+)\"").findAll(list).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun everyCodeTheLearnerSearchesCanBeSaid() {
        val searched = codes("CODES")
        val base = codes("BASE")
        assertEquals(25, searched.size)
        assertEquals(setOf("spikes60", "since_spike", "vol1_50", "range"), base)
        assertEquals(emptySet<String>(), (searched + base) - SambhavnaSigns.KNOWN)
    }

    @Test
    fun numbersAreWrittenAsTheScreenSaysThem() {
        // Counts: whole, or a half when a median falls between two.
        assertEquals("3", SambhavnaSigns.number("spikes60", 3.0))
        assertEquals("2.5", SambhavnaSigns.number("spikes60", 2.5))
        assertEquals("10", SambhavnaSigns.number("since_spike", 10.0))
        // No 8% jump in 60 days: nothing to count.
        assertNull(SambhavnaSigns.number("since_spike", 999.0))
        // Changes are signed; spreads are not.
        assertEquals("+4.1%", SambhavnaSigns.number("chg5", 0.041))
        assertEquals("−2.0%", SambhavnaSigns.number("high_close_20", -0.02))
        assertEquals("0.0%", SambhavnaSigns.number("gap", 0.0))
        assertEquals("5.0%", SambhavnaSigns.number("range", 0.05))
        assertEquals("3.2%", SambhavnaSigns.number("atr_pct", 0.0321))
        // Shares of a whole.
        assertEquals("70%", SambhavnaSigns.number("day_pos", 0.7))
        assertEquals("55%", SambhavnaSigns.number("mkt_up", 0.551))
        // Plain numbers.
        assertEquals("1.0", SambhavnaSigns.number("vol1_50", 1.0))
        assertEquals("61.8", SambhavnaSigns.number("rsi", 61.84))
        assertEquals("12.3", SambhavnaSigns.number("turnover_cr", 12.345))
        assertEquals("71", SambhavnaSigns.number("score", 71.4))
        assertNull(SambhavnaSigns.number("mystery", 1.0))
        assertNull(SambhavnaSigns.number("chg5", Double.NaN))
    }

    @Test
    fun eachCodeHasItsUnit() {
        assertEquals(Unit.TIMES, SambhavnaSigns.unit("spikes60"))
        assertEquals(Unit.DAYS, SambhavnaSigns.unit("since_spike"))
        assertEquals(Unit.DAYS, SambhavnaSigns.unit("up_streak"))
        assertEquals(Unit.FOLD, SambhavnaSigns.unit("vol1_50"))
        assertEquals(Unit.FOLD, SambhavnaSigns.unit("vol5_50"))
        assertEquals(Unit.CRORE, SambhavnaSigns.unit("turnover_cr"))
        assertEquals(Unit.NONE, SambhavnaSigns.unit("chg5"))
        assertEquals(Unit.NONE, SambhavnaSigns.unit("rsi"))
    }
}
