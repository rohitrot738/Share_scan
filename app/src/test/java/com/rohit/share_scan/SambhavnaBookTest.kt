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

    private val fallSample = sample.replace(
        """{"id":"someday",""",
        """{"id":"fall1","target":0.05,"sessions":1,"top":3,"floor":0.0,"hidden":null,
          "check":{"named":120,"hit":0.7,"rest_up":0.5,"lost":0.15,"locked":0.01,"mean":0.03,"evenings":252,"random":0.1,"windows":[],"passes":true},
          "record":null,
          "picks":[{"symbol":"ABCD","market":"NSE","close":412.3,"chance":0.8,"past":{"named":60,"hit":0.95},"why":[]}]},
         {"id":"someday",""",
    )

    private val quietSample = sample.replace(
        """{"id":"someday",""",
        """{"id":"quiet5","target":0.08,"sessions":5,"top":5,"floor":0.0,"hidden":"check",
          "check":{"named":1260,"hit":0.21,"rest_up":0.4,"lost":0.45,"locked":0.0,"mean":0.01,"evenings":252,"random":0.05,"windows":[],"passes":false},
          "record":null,"pool":{"named":90000,"hit":0.04,"rest_up":0.3,"lost":0.6,"locked":0.0,"mean":-0.01},
          "quiet":[["chg1","<=",0.02]],
          "picks":[{"symbol":"SJVN","market":"NSE","close":55.0,"chance":0.31,"past":{"named":60,"hit":0.25},"why":[]}]},
         {"id":"someday",""",
    )

    @Test
    fun theQuietTabNamesSharesBeforeTheyMove() {
        val book = SambhavnaBook.parse(quietSample)
        // उछाल से पहले comes right after कल 5% उछाल: the red mark beside the yellow one.
        assertEquals(Kind.JUMP5.ordinal + 1, Kind.QUIET5.ordinal)
        assertEquals("quiet5", Kind.QUIET5.id)
        assertFalse(Kind.QUIET5.fall)
        val quiet = book.tabs.single { it.kind == Kind.QUIET5 }
        assertTrue(quiet.held)
        assertEquals(listOf("SJVN"), quiet.picks.map { it.symbol })
        assertEquals(90000, quiet.pool!!.named)
        assertEquals(0.04, quiet.pool!!.hit!!, 1e-9)
    }

    @Test
    fun aFallIsMarkedApartFromTheRises() {
        val book = SambhavnaBook.parse(fallSample)
        assertEquals(listOf(Kind.DAY, Kind.SWING, Kind.MONTH, Kind.FALL1), book.tabs.map { it.kind })
        assertEquals(listOf(Kind.FALL1, Kind.FALL5, Kind.FALL20), Kind.entries.filter { it.fall })
        assertEquals(listOf("fall1", "fall5", "fall20"), listOf(Kind.FALL1, Kind.FALL5, Kind.FALL20).map { it.id })
        // The list card's 🎯 is the best rise; a fall is told on its own, however well its like closes did.
        assertEquals(Kind.SWING, book.best("ABCD")!!.first.kind)
        assertEquals(Kind.FALL1, book.fall("ABCD")!!.first.kind)
        assertNull(book.fall("EFGH"))
        assertNull(SambhavnaBook.parse(sample).fall("ABCD"))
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

    /** कल 8% उछाल, कल 5% उछाल and 5 दिन में 8%, the jump target with its signs, pool and the learning's top 10. */
    private val jumpSample = """
        {"version":1,"session":"2026-12-10","targets":[
         {"id":"spike5","target":0.08,"sessions":5,"top":3,"floor":0.0,"hidden":"check","check":{"named":300,"hit":0.4,"lost":0.4},"record":null,"picks":[]},
         {"id":"jump5","target":0.05,"sessions":1,"top":0,"floor":0.0,"hidden":"check",
          "check":{"named":1800,"hit":0.24,"lost":0.55,"locked":0.02,"evenings":252,"random":0.08},"record":null,
          "picks":[{"symbol":"JMPA","market":"NSE","close":50.0,"chance":0.3,"past":{"named":1800,"hit":0.24},"why":[]},
                   {"symbol":"JMPB","market":"BSE","close":80.0,"chance":0.2,"past":{"named":1800,"hit":0.24},"why":[]}],
          "pool":{"named":15000,"hit":0.199,"lost":0.581,"locked":0.03},
          "top10":{"named":2500,"hit":0.31,"lost":0.5},
          "signs":{"base":[["spikes60",">=",3],["since_spike","<=",10],["vol1_50",">=",1.0],["range",">=",0.05]],
                   "added":[["chg5",">=",0.04,"2026-12-05"],["mystery","<=",2,"2026-12-10"],["rsi","==",50,"2026-12-10"]],
                   "tried":["gap","<=",0.0],
                   "common":{"2":[["spikes60",2,0,1.2],["since_spike",6,999,-0.9]],"3":[["vol1_50",1.8,0.9,0.8]],"5":[["fil_any1",0.4,0.05,0.9,"share"]],"x":[["range",0.06,0.03,1.0]]}}},
         {"id":"spike1","target":0.08,"sessions":1,"top":1,"floor":0.0,"hidden":"check","check":{"named":252,"hit":0.26,"lost":0.54},"record":null,"picks":[]}
        ]}
    """.trimIndent()

    @Test
    fun theFivePercentJumpTabSitsBetweenTheEightPercentJumps() {
        assertEquals(listOf(Kind.SPIKE1, Kind.JUMP5, Kind.SPIKE5), SambhavnaBook.parse(jumpSample).tabs.map { it.kind })
    }

    @Test
    fun theJumpTargetCarriesItsSignsItsPoolAndTheLearningsTopTen() {
        val jump = SambhavnaBook.parse(jumpSample).targets.first { it.kind == Kind.JUMP5 }
        assertEquals(2, jump.picks.size)
        assertEquals(15000, jump.pool!!.named)
        assertEquals(0.199, jump.pool!!.hit!!, 1e-9)
        assertEquals(0.581, jump.pool!!.lost!!, 1e-9)
        assertEquals(2500, jump.top10!!.named)
        val signs = jump.signs!!
        assertEquals(
            listOf(
                SambhavnaBook.Sign("spikes60", true, 3.0, null),
                SambhavnaBook.Sign("since_spike", false, 10.0, null),
                SambhavnaBook.Sign("vol1_50", true, 1.0, null),
                SambhavnaBook.Sign("range", true, 0.05, null),
            ),
            signs.base,
        )
        // A code the app cannot say, or a comparison it does not know, is counted, not shown.
        assertEquals(listOf(SambhavnaBook.Sign("chg5", true, 0.04, LocalDate.of(2026, 12, 5))), signs.added)
        assertEquals(2, signs.unknown)
        assertEquals(SambhavnaBook.Sign("gap", false, 0.0, null), signs.tried)
        // What the risers had in common, by how far they rose; a key that is not a rise is left out.
        assertEquals(listOf(2, 3, 5), signs.common.keys.toList())
        assertEquals(
            listOf(SambhavnaBook.Common("spikes60", 2.0, 0.0), SambhavnaBook.Common("since_spike", 6.0, 999.0)),
            signs.common[2],
        )
        assertEquals(listOf(SambhavnaBook.Common("vol1_50", 1.8, 0.9)), signs.common[3])
        // A filing count is compared as the share of risers with one or more.
        assertEquals(listOf(SambhavnaBook.Common("fil_any1", 0.4, 0.05, share = true)), signs.common[5])
    }

    @Test
    fun otherTargetsCarryNoSigns() {
        val day = SambhavnaBook.parse(sample).targets.first { it.kind == Kind.DAY }
        assertNull(day.signs)
        assertNull(day.pool)
        assertNull(day.top10)
        // A jump entry without its signs block (or with a broken one) still parses, without them.
        val bare = SambhavnaBook.parse(jumpSample.replace("\"signs\":{", "\"signs_old\":{"))
        assertNull(bare.targets.first { it.kind == Kind.JUMP5 }.signs)
        assertEquals(3, bare.tabs.size)
    }

    private val ist = ZoneId.of("Asia/Kolkata")

    private val withJumps = sample.dropLast(1) + """,
        "jumps":{"session":"2026-12-09","count":3,"caught":1,"top50":2,"kept":true,
         "log30":{"sessions":30,"risers":412,"caught":20,"top50":61},
         "common":{"8":[["vol1_50",2.1,0.9,0.8],["sec_chg1",0.012,0.001,0.4],["mystery",1,2,3]]},
         "risers":[
          {"symbol":"KRSNAA","market":"NSE","sector":"Healthcare","rise":0.1999,"gap":0.05,"vol":271.7,"at_high":true,"locked":false,
           "sec_chg1":0.004,"chance":0.31,"rank":4,"signs":4,"named":["spike1","day","mystery"],"deliv":0.42,"deal_net5":-1.5,"filings":0,"filings_day":2},
          {"symbol":"JARO","market":"NSE","sector":"","rise":0.0999,"gap":null,"vol":null,"at_high":false,"locked":true,
           "sec_chg1":null,"chance":null,"rank":null,"signs":null,"named":[],"deliv":null,"deal_net5":null,"filings":null,"filings_day":null}]},
        "early":{"version":1,"from":"2026-09-24","to":"2026-12-09","sessions":60,"checkpoints":[30,45,60,90,120,180],
         "bands":{"rise":[0.03,0.04,0.05,0.06],"pace":[0.25,0.5,1.0],"off":[-0.03,-0.01]},"min_cell":40,
         "base":{"n":5000,"hit":0.11,"mean":-0.002},
         "check":{"alerts":41,"hit":0.56,"mean":0.013,"lost":0.2,"sessions":20,"from":"2026-11-11","to":"2026-12-09","passes":true},
         "cells":[{"k":30,"level":1,"key":[1,2,2],"n":60,"hit":0.6,"mean":0.02,"lost":0.1,"alert":true}]}
        }
    """.trimIndent()

    @Test
    fun parsesTheJumpCheck() {
        val j = SambhavnaBook.parse(withJumps).jumps!!
        assertEquals(LocalDate.of(2026, 12, 9), j.session)
        assertEquals(3, j.count)
        assertEquals(1, j.caught)
        assertEquals(2, j.top50)
        assertTrue(j.kept)
        assertEquals(SambhavnaBook.JumpLog(30, 412, 20, 61), j.log30)
        assertEquals(listOf("vol1_50", "sec_chg1"), j.common.map { it.code })
        val k = j.risers[0]
        assertEquals("KRSNAA", k.symbol)
        assertEquals("Healthcare", k.sector)
        assertEquals(0.1999, k.rise, 1e-9)
        assertEquals(271.7, k.vol!!, 1e-9)
        assertTrue(k.atHigh)
        assertEquals(0.31, k.chance!!, 1e-9)
        assertEquals(4, k.rank)
        assertEquals(4, k.signs)
        // An id the app does not know is left out; the rest in the screen's order.
        assertEquals(listOf(Kind.SPIKE1, Kind.DAY), k.named)
        assertEquals(-1.5, k.dealNet5!!, 1e-9)
        assertEquals(2, k.filingsDay)
        val jaro = j.risers[1]
        assertTrue(jaro.locked)
        assertNull(jaro.chance)
        assertNull(jaro.rank)
        assertNull(jaro.gap)
        assertEquals(60, SambhavnaBook.parse(withJumps).early!!.sessions)
    }

    @Test
    fun missingJumpsAndEarlyAreNull() {
        val book = SambhavnaBook.parse(sample)
        assertNull(book.jumps)
        assertNull(book.early)
        // The targets read as before.
        assertEquals(listOf(Kind.DAY, Kind.SWING, Kind.MONTH), SambhavnaBook.parse(withJumps).targets.map { it.kind })
    }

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

    private val candleSample = sample.replace(
        """{"id":"swing",""",
        """{"id":"swing","frames":{"kept":["h1"],"table":[
            {"frame":"w1","sessions":1240,"needed":189,"windows":4,"named":480,"hit":0.83,"lost":0.16,"mean":0.014,
             "base_hit":0.825,"base_lost":0.161,"base_mean":0.014,"status":"no_gain"},
            {"frame":"h1","sessions":490,"needed":189,"windows":3,"named":360,"hit":0.86,"lost":0.15,"mean":0.016,
             "base_hit":0.82,"base_lost":0.16,"base_mean":0.013,"status":"kept"},
            {"frame":"m5","sessions":60,"needed":189,"status":"waiting"},
            {"frame":"x9","sessions":1,"needed":189,"status":"waiting"}]},""",
    ).replace(
        """{"version":1,"session":"2026-12-09",""",
        """{"version":1,"session":"2026-12-09","frames":{"made":"2026-12-05","needed":189,"coverage":{"m1":5,"m5":60,"h1":490,"w1":1240}},""",
    )

    @Test
    fun eachTargetCarriesItsCandlesComparison() {
        val book = SambhavnaBook.parse(candleSample)
        val swing = book.targets.first { it.kind == Kind.SWING }
        val c = swing.candles!!
        assertEquals(listOf("h1"), c.kept)
        // A candle the app does not know is left out.
        assertEquals(listOf("w1", "h1", "m5"), c.rows.map { it.frame })
        val h1 = c.rows[1]
        assertEquals(SambhavnaBook.CandleStatus.KEPT, h1.status)
        assertEquals(360, h1.named)
        assertEquals(0.86, h1.hit!!, 1e-9)
        assertEquals(0.82, h1.baseHit!!, 1e-9)
        val m5 = c.rows[2]
        assertEquals(SambhavnaBook.CandleStatus.WAITING, m5.status)
        assertEquals(60, m5.sessions)
        assertEquals(189, m5.needed)
        assertNull(m5.hit)
        // The day target ran no comparison yet: none.
        assertNull(book.targets.first { it.kind == Kind.DAY }.candles)
        assertEquals(LocalDate.of(2026, 12, 5), book.candlesMade)
        assertEquals(490, book.candleDays["h1"])
        assertEquals(189, book.candlesNeeded)
    }

    @Test
    fun anOlderFileHasNoCandles() {
        val book = SambhavnaBook.parse(sample)
        assertTrue(book.targets.all { it.candles == null })
        assertNull(book.candlesMade)
        assertTrue(book.candleDays.isEmpty())
    }
}
