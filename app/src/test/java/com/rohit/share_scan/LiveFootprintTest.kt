package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** [LiveFootprint] and [LiveFlow]: Angel One's snapshots counted as buying or selling, minute by minute. */
class LiveFootprintTest {
    /** 9 Dec 2026, 09:42:00 IST. */
    private val t0: Instant = Instant.parse("2026-12-09T04:12:00Z")

    private fun tick(second: Long, price: String, volume: Long, bid: String? = null, ask: String? = null) = AngelTick(
        token = "3045",
        mode = AngelPacket.SNAP_QUOTE,
        exchangeMillis = t0.plusSeconds(second).toEpochMilli(),
        price = BigDecimal(price),
        dayVolume = volume,
        bestBid = bid?.let(::BigDecimal),
        bestAsk = ask?.let(::BigDecimal),
    )

    private fun level(bar: OrderFlowBar, price: String) = bar.levels.getValue(BigDecimal(price))

    private fun hhmm(instant: Instant) = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Asia/Kolkata")).format(instant)

    @Test
    fun `first tick only sets the baseline`() {
        val live = LiveFootprint("SBIN")
        assertFalse(live.add(tick(0, "100.00", 1000, "100.00", "100.05")))
        assertTrue(live.bars().isEmpty())
        assertEquals(t0, live.liveSince)
    }

    @Test
    fun `a trade at the ask counts as buying`() {
        val live = LiveFootprint("SBIN")
        live.add(tick(0, "100.00", 1000, "100.00", "100.05"))
        assertTrue(live.add(tick(1, "100.05", 1300, "100.00", "100.05")))
        val at = level(live.bars().single(), "100.05")
        assertEquals(300L, at.askVolume)
        assertEquals(0L, at.bidVolume)
    }

    @Test
    fun `a trade at the bid counts as selling`() {
        val live = LiveFootprint("SBIN")
        live.add(tick(0, "100.05", 1000, "100.00", "100.05"))
        live.add(tick(1, "100.00", 1200, "99.95", "100.05"))
        val at = level(live.bars().single(), "100.00")
        assertEquals(200L, at.bidVolume)
        assertEquals(0L, at.askVolume)
    }

    @Test
    fun `inside the spread the tick rule decides`() {
        val live = LiveFootprint("SBIN")
        live.add(tick(0, "100.00", 1000, "99.90", "100.20"))
        live.add(tick(1, "100.10", 1100, "99.90", "100.20"))
        live.add(tick(2, "100.05", 1150, "99.90", "100.20"))
        val bar = live.bars().single()
        assertEquals(100L, level(bar, "100.10").askVolume)
        assertEquals(50L, level(bar, "100.05").bidVolume)
    }

    @Test
    fun `an unchanged price keeps the last side`() {
        val live = LiveFootprint("SBIN")
        live.add(tick(0, "100.00", 1000, "99.90", "100.20"))
        live.add(tick(1, "100.10", 1100, "99.90", "100.20"))
        live.add(tick(2, "100.10", 1130, "99.90", "100.20"))
        assertEquals(130L, level(live.bars().single(), "100.10").askVolume)
    }

    @Test
    fun `with no side yet the volume is split`() {
        val live = LiveFootprint("SBIN")
        live.add(tick(0, "100.00", 1000))
        live.add(tick(1, "100.00", 1101))
        val at = level(live.bars().single(), "100.00")
        assertEquals(50L, at.bidVolume)
        assertEquals(51L, at.askVolume)
    }

    @Test
    fun `ticks go into one-minute bars with their candle`() {
        val live = LiveFootprint("SBIN")
        live.add(tick(0, "100.00", 1000, "100.00", "100.05"))
        live.add(tick(10, "100.05", 1100, "100.00", "100.05"))
        live.add(tick(20, "100.20", 1200, "100.15", "100.20"))
        live.add(tick(30, "99.95", 1300, "99.95", "100.00"))
        live.add(tick(65, "100.10", 1400, "100.05", "100.10"))
        val bars = live.bars()
        assertEquals(listOf("09:42", "09:43"), bars.map { hhmm(it.start) })
        val first = bars.first()
        assertEquals("SBIN", first.symbol)
        assertEquals(BigDecimal("100.05"), first.open)
        assertEquals(BigDecimal("100.20"), first.high)
        assertEquals(BigDecimal("99.95"), first.low)
        assertEquals(BigDecimal("99.95"), first.close)
        assertEquals(300L, first.totalVolume)
        assertEquals(100L, bars.last().totalVolume)
    }

    @Test
    fun `smaller day volume resets the baseline`() {
        val live = LiveFootprint("SBIN")
        live.add(tick(0, "100.00", 5000, "100.00", "100.05"))
        assertFalse(live.add(tick(1, "100.05", 100, "100.00", "100.05")))
        assertTrue(live.bars().isEmpty())
        assertTrue(live.add(tick(2, "100.05", 160, "100.00", "100.05")))
        assertEquals(60L, live.bars().single().totalVolume)
    }

    @Test
    fun `reset baseline skips the gap`() {
        val live = LiveFootprint("SBIN")
        live.add(tick(0, "100.00", 1000, "100.00", "100.05"))
        live.resetBaseline()
        assertFalse(live.add(tick(30, "100.05", 10_999, "100.00", "100.05")))
        assertTrue(live.bars().isEmpty())
        assertEquals(t0, live.liveSince)
    }

    @Test
    fun `no volume change adds nothing but updates the book`() {
        val live = LiveFootprint("SBIN")
        live.add(tick(0, "100.00", 1000, "99.90", "100.20"))
        assertFalse(live.add(tick(1, "100.00", 1000, "100.10", "100.15")))
        // At the new book's bid: selling. Against the old book it would be an up-tick inside the spread: buying.
        live.add(tick(2, "100.10", 1040, "100.10", "100.15"))
        assertEquals(40L, level(live.bars().single(), "100.10").bidVolume)
    }

    /** A one-minute or longer bar at [hhmm] IST on 9 Dec with [ask] bought and [bid] sold at 100. */
    private fun bar(hhmm: String, ask: Long, bid: Long): OrderFlowBar {
        val start = java.time.OffsetDateTime.parse("2026-12-09T$hhmm:00+05:30").toInstant()
        val price = BigDecimal("100.00")
        return OrderFlowBar("SBIN", start, mapOf(price to OrderFlowLevel(price, bid, ask)), price, price, price, price)
    }

    @Test
    fun `combine keeps estimate bars before the live bucket and live bars after`() {
        val estimate = listOf(bar("09:30", 5, 1), bar("09:35", 7, 2), bar("09:40", 9, 3))
        val live = listOf(bar("09:42", 40, 10), bar("09:43", 5, 25), bar("09:45", 70, 20))
        val since = Instant.parse("2026-12-09T04:12:10Z")
        val drawn = LiveFlow.combine(estimate, live, since, 5, 12)
        assertEquals(listOf("09:30", "09:35", "09:40", "09:45"), drawn.bars.map { hhmm(it.start) })
        assertEquals(2, drawn.estimateCount)
        assertEquals(10L, drawn.bars[2].delta)
        assertEquals(listOf(0L, 0L, 10L, 60L), drawn.cumulative)
    }

    @Test
    fun `combine shows only the last bars`() {
        val estimate = listOf(bar("09:30", 5, 1), bar("09:35", 7, 2), bar("09:40", 9, 3))
        val live = listOf(bar("09:42", 40, 10), bar("09:45", 70, 20))
        val drawn = LiveFlow.combine(estimate, live, Instant.parse("2026-12-09T04:12:10Z"), 5, 3)
        assertEquals(listOf("09:35", "09:40", "09:45"), drawn.bars.map { hhmm(it.start) })
        assertEquals(1, drawn.estimateCount)
        assertEquals(listOf(0L, 30L, 80L), drawn.cumulative)
    }
}
