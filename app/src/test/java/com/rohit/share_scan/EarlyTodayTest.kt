package com.rohit.share_scan

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class EarlyTodayTest {
    private val ist = ZoneId.of("Asia/Kolkata")

    /** Monday 21 Dec 2026 at [h]:[m]. */
    private fun at(h: Int, m: Int, day: Int = 21) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, ist)

    private fun book(passes: Boolean = true, to: String = "2026-12-18") = EarlyBook.parse(JSONObject("""
        {"version":1,"from":"2026-09-24","to":"$to","sessions":60,"checkpoints":[30,45,60,90,120,180],
         "bands":{"rise":[0.03,0.04,0.05,0.06],"pace":[0.25,0.5,1.0],"off":[-0.03,-0.01]},"min_cell":40,
         "base":{"n":5000,"hit":0.11,"mean":-0.002},
         "check":{"alerts":41,"hit":0.56,"mean":0.013,"lost":0.2,"sessions":20,"passes":$passes},
         "cells":[{"k":5,"level":3,"key":[1],"n":90,"hit":0.6,"mean":0.02,"lost":0.1,"alert":true},
                  {"k":30,"level":3,"key":[1],"n":90,"hit":0.6,"mean":0.02,"lost":0.1,"alert":true},
                  {"k":60,"level":3,"key":[1],"n":90,"hit":0.6,"mean":0.02,"lost":0.1,"alert":true},
                  {"k":180,"level":3,"key":[1],"n":90,"hit":0.6,"mean":0.02,"lost":0.1,"alert":true},
                  {"k":30,"level":3,"key":[2],"n":90,"hit":0.2,"mean":-0.01,"lost":0.5,"alert":false}]}
    """.trimIndent()))

    /** A live share [rise] up, its volume at half its usual. */
    private fun share(symbol: String, rise: Double, live: Boolean = true) = ScanResult(
        symbol = symbol, price = 100 * (1 + rise), score = 0.0, rvol = 1.0, change5d = 0.0, live = live,
        early = EarlyMove.inputs(100.0, 100 * (1 + rise), 100 * (1 + rise) + 0.2, 99.0, 5e5, 1e6, 0),
    )

    private val shares = listOf(share("UP3", 0.032), share("UP4", 0.045), share("FLAT", 0.005), share("OLD", 0.033, live = false))

    @Test
    fun listsTodaysCandidatesAlertsFirstAndTellsOfTheAlerts() {
        val (today, tell) = EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(9, 50))
        assertEquals(LocalDate.of(2026, 12, 21), today.date)
        assertEquals("09:50", today.time)
        assertEquals(listOf("UP3", "UP4"), today.items.map { it.symbol })
        assertTrue(today.items[0].alert)
        assertEquals(30, today.items[0].k)
        assertEquals(90, today.items[0].n)
        assertFalse(today.items[1].alert)
        assertEquals(listOf("UP3"), tell.map { it.symbol })
        assertEquals(setOf("UP3"), today.told)
    }

    @Test
    fun noNoticeBefore0920OrAfter1245() {
        assertTrue(EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(9, 19)).second.isEmpty())
        // From 09:20 the 5-minute checkpoint counts.
        val (first, told) = EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(9, 22))
        assertEquals(5, first.items[0].k)
        assertEquals(listOf("UP3"), told.map { it.symbol })
        assertTrue(EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(12, 46)).second.isEmpty())
        assertEquals(1, EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(12, 45)).second.size)
    }

    @Test
    fun outsideTheWindowTheListStays() {
        val (morning, _) = EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(10, 20))
        val (afternoon, tell) = EarlyToday.scan(morning, shares, book(), at(14, 0))
        assertTrue(tell.isEmpty())
        assertEquals(morning.items, afternoon.items)
        assertEquals("10:20", afternoon.time)
    }

    @Test
    fun noNoticeOnSaturday() {
        assertTrue(EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(10, 0, day = 19)).second.isEmpty())
    }

    @Test
    fun oneNoticePerShareADay() {
        val (first, tell1) = EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(9, 50))
        assertEquals(1, tell1.size)
        // An hour later at the 60-minute checkpoint it alerts again: told already.
        val (_, tell2) = EarlyToday.scan(first, shares, book(), at(10, 20))
        assertTrue(tell2.isEmpty())
    }

    @Test
    fun newDayForgetsYesterday() {
        val (monday, _) = EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(9, 50))
        val (_, tell) = EarlyToday.scan(monday, shares, book(), at(9, 50, day = 22))
        assertEquals(listOf("UP3"), tell.map { it.symbol })
    }

    @Test
    fun staleTableNotifiesNothing() {
        val (today, tell) = EarlyToday.scan(EarlyToday.EMPTY, shares, book(to = "2026-12-16"), at(9, 50))
        assertTrue(tell.isEmpty())
        assertEquals(2, today.items.size)
    }

    @Test
    fun failedCheckListsButNotifiesNothing() {
        val (today, tell) = EarlyToday.scan(EarlyToday.EMPTY, shares, book(passes = false), at(9, 50))
        assertTrue(tell.isEmpty())
        assertTrue(today.items[0].alert)
    }

    @Test
    fun noTableListsNothing() {
        val (today, tell) = EarlyToday.scan(EarlyToday.EMPTY, shares, null, at(9, 50))
        assertTrue(tell.isEmpty())
        assertTrue(today.items.isEmpty())
    }

    @Test
    fun encodeRoundTrips() {
        val (today, _) = EarlyToday.scan(EarlyToday.EMPTY, shares, book(), at(9, 50))
        val back = EarlyToday.decode(today.encode())
        assertEquals(today.date, back.date)
        assertEquals(today.time, back.time)
        assertEquals(today.items, back.items)
        assertEquals(today.told, back.told)
        assertEquals(EarlyToday.EMPTY.items, EarlyToday.decode("not json").items)
    }

    /** 80 sessions at 100 (an 8%+ high on session 50), today's forming bar 103 with 40,000 shares so far. */
    private fun chart(live: Boolean, volume: Double = 1e5) = BreakoutSignals.analyse(
        closes = List(79) { 100.0 } + 103.0,
        highs = List(79) { if (it == 50) 110.0 else 100.5 } + 104.0,
        lows = List(79) { 99.5 } + 101.0,
        volumes = List(79) { volume } + 4e4,
        days = List(80) { 20_000L + it },
        liveDay = if (live) 20_079L else null,
        liveShare = 0.3,
    )!!

    @Test
    fun phoneTakesTheInputsFromTodaysFormingBarAsTheTableDid() {
        // The same numbers the rows builder's snapshot gives for a 09:15-to-now high of 104, low of 101 and volume.
        assertEquals(EarlyMove.inputs(100.0, 103.0, 104.0, 101.0, 4e4, 1e5, 1), chart(live = true).early)
    }

    @Test
    fun aClosedSessionOrAThinShareHasNoInputs() {
        assertEquals(null, chart(live = false).early)
        // ₹100 × 1,000 shares a day is ₹0.01 crore: under the learning's floor.
        assertEquals(null, chart(live = true, volume = 1e3).early)
    }
}
