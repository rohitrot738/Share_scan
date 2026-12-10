package com.rohit.share_scan

import com.rohit.share_scan.SambhavnaBook.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class SambhavnaBookTest {
    private val sample = """
        {"version":1,"session":"2026-12-09","checked":"2026-12-05","made":"2026-12-09T19:42+05:30","targets":[
         {"id":"day","target":0.01,"sessions":1,"top":3,"floor":0.0,"hidden":null,
          "check":{"named":422,"hit":0.9,"rest_up":0.048,"lost":0.095,"locked":0.44,"mean":0.005,"evenings":252,"random":0.6,"windows":[],"passes":true},
          "record":{"named":0,"hit":null,"rest_up":null,"lost":null,"locked":null,"mean":null,"pending":3,"sessions":30},
          "picks":[{"symbol":"ABCD","market":"NSE","close":412.3,"chance":0.71,"past":{"named":40,"hit":0.675},"why":[["spikes60",3],["range",0.061],["mystery",1]]},
                   {"symbol":"EFGH","market":"NSE","close":99.5,"chance":0.66,"past":{"named":422,"hit":0.9},"why":[]}]},
         {"id":"swing","target":0.05,"sessions":20,"top":3,"floor":0.0,"hidden":null,
          "check":{"named":498,"hit":0.825,"rest_up":0.08,"lost":0.161,"locked":0.338,"mean":0.014,"evenings":252,"random":0.644,"windows":[],"passes":true},
          "record":{"named":52,"hit":0.67,"rest_up":0.4,"lost":0.2,"locked":0.1,"mean":0.01,"pending":12,"sessions":30},
          "picks":[{"symbol":"ABCD","market":"NSE","close":412.3,"chance":0.6,"past":{"named":120,"hit":0.8},"why":[["trend",1]]}]},
         {"id":"month","target":0.2,"sessions":125,"top":1,"floor":0.0,"hidden":"check",
          "check":{"named":217,"hit":0.571,"rest_up":0.043,"lost":0.41,"locked":0.139,"mean":0.013,"evenings":252,"random":0.504,"windows":[],"passes":false},
          "record":{"named":0,"hit":null,"rest_up":null,"lost":null,"locked":null,"mean":null,"pending":0,"sessions":30},"picks":[]},
         {"id":"someday","target":0.5,"sessions":500,"top":1,"floor":0.0,"hidden":null,"check":null,"record":null,"picks":[]}
        ]}
    """.trimIndent()

    @Test
    fun parsesTheEvening() {
        val book = SambhavnaBook.parse(sample)
        assertEquals(LocalDate.of(2026, 12, 9), book.session)
        assertEquals(LocalDate.of(2026, 12, 5), book.checked)
        assertEquals("19:42", book.madeTime)
        // An id the app does not know is left out.
        assertEquals(listOf(Kind.DAY, Kind.SWING, Kind.MONTH), book.targets.map { it.kind })
        val day = book.targets[0]
        assertEquals(0.01, day.gain, 0.0)
        assertEquals(1, day.sessions)
        assertEquals(422, day.check!!.named)
        assertEquals(0.048, day.check!!.restUp!!, 1e-9)
        assertEquals(0.6, day.check!!.random!!, 1e-9)
        assertNull(day.record!!.hit)
        assertEquals(3, day.record!!.pending)
        val pick = day.picks[0]
        assertEquals("ABCD", pick.symbol)
        assertEquals(412.3, pick.close, 0.0)
        assertEquals(40, pick.pastNamed)
        assertEquals(0.675, pick.pastHit, 1e-9)
        // A reason the app cannot say is left out.
        assertEquals(listOf(SambhavnaBook.Reason("spikes60", 3.0), SambhavnaBook.Reason("range", 0.061)), pick.why)
    }

    @Test
    fun onlyTargetsThatPassAreShownInTheScreensOrder() {
        val book = SambhavnaBook.parse(sample)
        // The screen's order: the jumps first, then आज, 4 हफ़्ते, 6 महीने; 6 महीने failed its check.
        assertEquals(listOf(Kind.DAY, Kind.SWING), book.shown.map { it.kind })
        assertFalse(book.targets.first { it.kind == Kind.MONTH }.shown)
        assertTrue(book.targets.first { it.kind == Kind.MONTH }.held)
    }

    /** 4 हफ़्ते 5% passed; कल 8% उछाल failed its check but named a share; 6 महीने 20%'s check did not run. */
    private val heldSample = """
        {"version":1,"session":"2026-12-09","targets":[
         {"id":"swing","target":0.05,"sessions":20,"top":3,"floor":0.8,"hidden":null,
          "check":{"named":523,"hit":0.79,"lost":0.195},"record":null,
          "picks":[{"symbol":"PASS","market":"NSE","close":10.0,"chance":0.82,"past":{"named":523,"hit":0.79},"why":[]}]},
         {"id":"spike1","target":0.08,"sessions":1,"top":1,"floor":0.0,"hidden":"check",
          "check":{"named":252,"hit":0.262,"lost":0.544},"record":null,
          "picks":[{"symbol":"JUMP","market":"NSE","close":20.0,"chance":0.31,"past":{"named":252,"hit":0.262},"why":[]}]},
         {"id":"month","target":0.2,"sessions":125,"top":1,"floor":0.0,"hidden":"check","check":null,"record":null,"picks":[]}
        ]}
    """.trimIndent()

    @Test
    fun everyCheckedTargetHasATabInTheScreensOrder() {
        val book = SambhavnaBook.parse(heldSample)
        // The jumps first: कल 8% उछाल's tab comes before 4 हफ़्ते 5% though it failed; 6 महीने 20% had no check.
        assertEquals(listOf(Kind.SPIKE1, Kind.SWING), book.tabs.map { it.kind })
        assertTrue(book.tabs[0].held)
        assertFalse(book.tabs[1].held)
        assertEquals(listOf(Kind.MONTH), book.unchecked.map { it.kind })
        assertFalse(book.unchecked[0].held)
    }

    @Test
    fun theSheetOpensOnATargetThatPassed() {
        assertEquals(Kind.SWING, SambhavnaBook.parse(heldSample).opening)
        // None passed: the first tab.
        assertEquals(Kind.DAY, SambhavnaBook.parse(sample.replace("\"hidden\":null", "\"hidden\":\"check\"")).opening)
        assertNull(SambhavnaBook.EMPTY.opening)
    }

    @Test
    fun aHeldTargetsNamesStayOffTheListTheDetailAndTheNotice() {
        val book = SambhavnaBook.parse(heldSample)
        assertTrue(book.of("JUMP").isEmpty())
        assertNull(book.best("JUMP"))
        assertEquals(listOf("PASS"), book.symbols)
        assertEquals(1, book.count)
    }

    @Test
    fun aSharesNamesAcrossTheShownTargets() {
        val book = SambhavnaBook.parse(sample)
        assertEquals(listOf(Kind.DAY, Kind.SWING), book.of("ABCD").map { it.first.kind })
        assertEquals(listOf(Kind.DAY), book.of("EFGH").map { it.first.kind })
        assertTrue(book.of("ZZZZ").isEmpty())
        // The card's mark: the name with the best past figure.
        assertEquals(Kind.SWING, book.best("ABCD")!!.first.kind)
        assertNull(book.best("ZZZZ"))
        assertEquals(3, book.count)
        assertEquals(listOf("ABCD", "EFGH"), book.symbols)
    }

    @Test
    fun brokenOrUnknownFilesAreEmpty() {
        for (text in listOf(null, "", "{", "[]", """{"version":2,"session":"2026-12-09","targets":[]}""")) {
            val book = SambhavnaBook.parse(text)
            assertNull(book.session)
            assertTrue(book.shown.isEmpty())
        }
    }

    @Test
    fun aTargetWithoutCheckIsNeverShown() {
        val text = """{"version":1,"session":"2026-12-09","targets":[{"id":"day","target":0.01,"sessions":1,"hidden":null,
            "check":null,"record":null,"picks":[{"symbol":"A","market":"NSE","close":1.0,"chance":0.9,"past":{"named":1,"hit":1.0},"why":[]}]}]}"""
        assertTrue(SambhavnaBook.parse(text).shown.isEmpty())
    }

    private val ist = ZoneId.of("Asia/Kolkata")

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = ZonedDateTime.of(y, m, d, h, min, 0, 0, ist)

    @Test
    fun fetchesOnAWeekdayEveningOnceTheJobIsLikelyDone() {
        val dec9 = LocalDate.of(2026, 12, 9)
        val dec8 = LocalDate.of(2026, 12, 8)
        val hour = 60 * 60 * 1000L
        // No file: always.
        assertTrue(SambhavnaSchedule.due(null, Long.MAX_VALUE, at(2026, 12, 9, 10, 0)))
        // Yesterday's file at 19:00: not yet; at 19:35: yes; again only after the retry wait.
        assertFalse(SambhavnaSchedule.due(dec8, hour, at(2026, 12, 9, 19, 0)))
        assertTrue(SambhavnaSchedule.due(dec8, hour, at(2026, 12, 9, 19, 35)))
        assertFalse(SambhavnaSchedule.due(dec8, 10 * 60 * 1000L, at(2026, 12, 9, 19, 45)))
        // Today's file: not again that evening.
        assertFalse(SambhavnaSchedule.due(dec9, hour, at(2026, 12, 9, 21, 0)))
        // A file three hours old is read again whatever the day.
        assertTrue(SambhavnaSchedule.due(dec9, 3 * hour, at(2026, 12, 12, 11, 0)))
        // Saturday: no new session.
        assertFalse(SambhavnaSchedule.due(LocalDate.of(2026, 12, 11), hour, at(2026, 12, 12, 20, 0)))
    }

    @Test
    fun theEveningsNoticeIsDueOnceAndOnlyBeforeTheNextOpen() {
        val book = SambhavnaBook.parse(sample)
        val dec9 = LocalDate.of(2026, 12, 9)
        // A new session's names, that evening: due.
        assertTrue(SambhavnaSchedule.notify(book, null, at(2026, 12, 9, 20, 5)))
        assertTrue(SambhavnaSchedule.notify(book, LocalDate.of(2026, 12, 8), at(2026, 12, 10, 8, 0)))
        // Told already.
        assertFalse(SambhavnaSchedule.notify(book, dec9, at(2026, 12, 9, 20, 5)))
        // The next session has opened: too late to be of use.
        assertFalse(SambhavnaSchedule.notify(book, LocalDate.of(2026, 12, 8), at(2026, 12, 10, 9, 15)))
        // A Friday's names hold over the weekend until Monday's open.
        val friday = SambhavnaBook.parse(sample.replace("2026-12-09", "2026-12-11"))
        assertTrue(SambhavnaSchedule.notify(friday, null, at(2026, 12, 13, 18, 0)))
        assertFalse(SambhavnaSchedule.notify(friday, null, at(2026, 12, 14, 9, 30)))
        // Nothing named, or no file: nothing to tell.
        val none = SambhavnaBook.parse(
            """{"version":1,"session":"2026-12-09","targets":[{"id":"day","target":0.01,"sessions":1,"hidden":null,
            "check":{"named":422,"hit":0.9,"lost":0.095,"passes":true},"record":null,"picks":[]}]}""",
        )
        assertEquals(1, none.shown.size)
        assertFalse(SambhavnaSchedule.notify(none, null, at(2026, 12, 9, 20, 5)))
        assertFalse(SambhavnaSchedule.notify(SambhavnaBook.EMPTY, null, at(2026, 12, 9, 20, 5)))
    }
}
