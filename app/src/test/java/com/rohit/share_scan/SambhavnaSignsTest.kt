package com.rohit.share_scan

import com.rohit.share_scan.SambhavnaSigns.Unit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SambhavnaSignsTest {
    /** The learner's own list (learner/signs.py): every code its search may add, and the base signs. */
    private val learner = listOf("../learner/signs.py", "learner/signs.py").map(::File).first { it.exists() }.readText()

    private fun codes(name: String): Set<String> {
        val list = Regex("""(?m)^$name\s*=\s*\[(.*?)\]\s*$""", RegexOption.DOT_MATCHES_ALL).find(learner)!!.groupValues[1]
        return Regex("\"([a-z0-9_]+)\"").findAll(list).map { it.groupValues[1] }.toSet()
    }

    /** The news numbers (learner/events.py), the keys of signs.py's EVENT_CODES. */
    private fun events(): Set<String> {
        val dict = Regex("""(?m)^EVENT_CODES\s*=\s*\{(.*?)\}""", RegexOption.DOT_MATCHES_ALL).find(learner)!!.groupValues[1]
        return Regex("\"([a-z0-9_]+)\":").findAll(dict).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun everyCodeTheLearnerSearchesCanBeSaid() {
        val searched = codes("CODES")
        val base = codes("BASE")
        assertEquals(25, searched.size)
        assertEquals(setOf("spikes60", "since_spike", "vol1_50", "range"), base)
        assertEquals(emptySet<String>(), (searched + base) - SambhavnaSigns.KNOWN)
        val news = events()
        assertEquals(setOf("fil_any1", "fil_results1", "fil_any5", "fil_order5", "deliv", "deliv_20", "deal_net5"), news)
        assertEquals(emptySet<String>(), news - SambhavnaSigns.KNOWN)
    }

    @Test
    fun theNewsNumbersAreWrittenAsTheScreenSaysThem() {
        // Filings are counted; in what the risers had in common, as the share with one or more.
        assertEquals("1", SambhavnaSigns.number("fil_any1", 1.0))
        assertEquals("2", SambhavnaSigns.number("fil_order5", 2.0))
        assertEquals("40%", SambhavnaSigns.share(0.4))
        assertEquals("5%", SambhavnaSigns.share(0.049))
        // The previous session's delivery, and that against its 20-session average.
        assertEquals("62%", SambhavnaSigns.number("deliv", 0.62))
        assertEquals("1.8", SambhavnaSigns.number("deliv_20", 1.8))
        // Net bulk/block buying in crore; a net sale is written without its minus, its words say it.
        assertEquals("3.2", SambhavnaSigns.number("deal_net5", 3.24))
        assertEquals("1.5", SambhavnaSigns.number("deal_net5", -1.5))
        assertTrue(SambhavnaSigns.netSell("deal_net5", -1.5))
        assertFalse(SambhavnaSigns.netSell("deal_net5", 0.5))
        assertFalse(SambhavnaSigns.netSell("chg5", -0.5))
        // No deal, or one too small to show as ₹0.1 crore, is "none", not "₹0.0 crore net buying".
        assertTrue(SambhavnaSigns.noDeal("deal_net5", 0.0))
        assertTrue(SambhavnaSigns.noDeal("deal_net5", -0.04))
        assertFalse(SambhavnaSigns.noDeal("deal_net5", 0.05))
        assertFalse(SambhavnaSigns.noDeal("deal_net5", -1.5))
        assertFalse(SambhavnaSigns.noDeal("chg5", 0.0))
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
        assertEquals(Unit.NONE, SambhavnaSigns.unit("fil_any1"))
        assertEquals(Unit.NONE, SambhavnaSigns.unit("deliv"))
        assertEquals(Unit.FOLD, SambhavnaSigns.unit("deliv_20"))
        assertEquals(Unit.NET_CRORE, SambhavnaSigns.unit("deal_net5"))
    }

    @Test
    fun theIndustryAndLastHourNumbersAreWrittenAsTheScreenSaysThem() {
        // The jump check's common list (learner/sambhavna.py jump_common) may name them.
        assertEquals("+1.2%", SambhavnaSigns.number("sec_chg1", 0.012))
        assertEquals("−3.0%", SambhavnaSigns.number("vs_sec", -0.03))
        assertEquals("+0.8%", SambhavnaSigns.number("lh_chg", 0.008))
        assertEquals("40%", SambhavnaSigns.number("sec_up5", 0.4))
        assertEquals("25%", SambhavnaSigns.number("lh_vol", 0.25))
    }

    @Test
    fun everyCandlesMeasuresAreKnownAndWritten() {
        for (f in listOf("m1", "m3", "m5", "m10", "m15", "m30", "h1", "h4", "w1")) {
            for (m in listOf("trend", "span", "vol", "pos", "last")) assertTrue("${f}_$m" in SambhavnaSigns.KNOWN)
        }
        assertEquals("+2.5%", SambhavnaSigns.number("h1_trend", 0.025))
        assertEquals("4.0%", SambhavnaSigns.number("w1_span", 0.04))
        assertEquals("1.8", SambhavnaSigns.number("m5_vol", 1.8))
        assertEquals(Unit.FOLD, SambhavnaSigns.unit("m5_vol"))
        assertEquals("75%", SambhavnaSigns.number("h4_pos", 0.75))
        assertEquals("−1.2%", SambhavnaSigns.number("m15_last", -0.012))
        assertEquals("w1" to "trend", SambhavnaSigns.candle("w1_trend"))
        assertNull(SambhavnaSigns.candle("x9_trend"))
        assertNull(SambhavnaSigns.candle("chg5"))
    }
}
