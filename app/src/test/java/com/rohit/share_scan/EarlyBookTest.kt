package com.rohit.share_scan

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EarlyBookTest {
    private fun book(passes: Boolean = true, to: String = "2026-12-18") = EarlyBook.parse(JSONObject("""
        {"version":1,"from":"2026-09-24","to":"$to","sessions":60,"checkpoints":[30,45,60,90,120,180],
         "bands":{"rise":[0.03,0.04,0.05,0.06],"pace":[0.25,0.5,1.0],"off":[-0.03,-0.01]},"min_cell":40,
         "base":{"n":5000,"hit":0.11,"mean":-0.002},
         "check":{"alerts":41,"hit":0.56,"mean":0.013,"lost":0.2,"sessions":20,"from":"2026-11-11","to":"2026-12-18","passes":$passes},
         "times":[{"k":5,"n":300,"hit":0.08,"mean":-0.004,"lost":0.6,"alerts":0,"alert_hit":null},
                  {"k":10,"n":0,"hit":null,"mean":null,"lost":null,"alerts":0,"alert_hit":null},
                  {"k":30,"n":900,"hit":0.12,"mean":0.001,"lost":0.5,"alerts":12,"alert_hit":0.58}],
         "cells":[
          {"k":30,"level":0,"key":[1,2,2,0],"n":45,"hit":0.4,"mean":0.004,"lost":0.3,"alert":false},
          {"k":30,"level":1,"key":[1,2,2],"n":90,"hit":0.6,"mean":0.02,"lost":0.1,"alert":true},
          {"k":30,"level":3,"key":[4],"n":200,"hit":0.3,"mean":-0.01,"lost":0.5,"alert":false}]}
    """.trimIndent()))!!

    // rise 3% (band 1), pace 0.6 (band 2), 0.5% under the high (band 2).
    private fun inputs(jumper: Boolean, price: Double = 103.0) =
        EarlyMove.inputs(100.0, price, maxOf(price, 103.5), 99.0, 6e5, 1e6, if (jumper) 1 else 0)!!

    @Test
    fun parsesTheTable() {
        val b = book()
        assertEquals(LocalDate.of(2026, 12, 18), b.to)
        assertEquals(60, b.sessions)
        assertEquals(41, b.check!!.alerts)
        assertEquals(0.11, b.base!!.hit, 1e-9)
        assertTrue(b.passes)
    }

    @Test
    fun lookupFallsBackLikeTheLearner() {
        val b = book()
        // Not a jumper: its level-0 cell is listed (40+ candidates), and does not alert.
        val plain = b.cell(30, inputs(jumper = false))!!
        assertEquals(0, plain.level)
        assertFalse(plain.alert)
        // A jumper's level-0 cell had under 40: the level-1 cell (without the jump) stands in.
        val jumper = b.cell(30, inputs(jumper = true))!!
        assertEquals(1, jumper.level)
        assertTrue(jumper.alert)
        // 7% up: only the checkpoint-and-rise cell is listed.
        assertEquals(3, b.cell(30, inputs(jumper = false, price = 107.0))!!.level)
        // Another checkpoint has no cell at all.
        assertNull(b.cell(45, inputs(jumper = false)))
    }

    @Test
    fun aShareThatIsNotACandidateHasNoCell() {
        assertNull(book().cell(30, EarlyMove.inputs(100.0, 105.0, 105.0, 105.0, 6e5, 1e6, 0)!!))
    }

    @Test
    fun staleAfterFourDays() {
        val b = book(to = "2026-12-18")
        assertTrue(b.fresh(LocalDate.of(2026, 12, 21)))
        assertTrue(b.fresh(LocalDate.of(2026, 12, 22)))
        assertFalse(b.fresh(LocalDate.of(2026, 12, 23)))
    }

    @Test
    fun checkFailingDoesNotPass() {
        assertFalse(book(passes = false).passes)
    }

    @Test
    fun brokenTableIsNull() {
        assertNull(EarlyBook.parse(JSONObject("""{"version":2}""")))
        assertNull(EarlyBook.parse(null))
    }

    @Test
    fun eachTimeOfTheMorningHasItsFigures() {
        val t = book().times
        assertEquals(listOf(5, 10, 30), t.map { it.k })
        assertEquals(300, t[0].n)
        assertEquals(0.08, t[0].hit!!, 1e-9)
        assertNull(t[1].hit)
        assertEquals(12, t[2].alerts)
        assertEquals(0.58, t[2].alertHit!!, 1e-9)
        assertNull(t[0].alertHit)
    }

    @Test
    fun anOlderTableHasNoTimes() {
        val old = EarlyBook.parse(JSONObject("""{"version":1,"to":"2026-12-18","sessions":60,
            "bands":{"rise":[0.03],"pace":[0.5],"off":[-0.01]},"cells":[]}"""))!!
        assertTrue(old.times.isEmpty())
    }
}
