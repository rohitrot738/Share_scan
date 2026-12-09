package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [AngelSubscriptions]: what one shared Angel One connection asks for, and what it sends when that changes. */
class AngelSubscriptionsTest {
    private val sbin = AngelInstrument(AngelPacket.NSE_CM, "3045")
    private val hdfc = AngelInstrument(AngelPacket.NSE_CM, "1333")
    private val reliance = AngelInstrument(AngelPacket.BSE_CM, "500325")

    private fun watch(mode: Int, vararg shares: AngelInstrument) = AngelSubscriptions.Watch(shares.toSet(), mode)

    @Test
    fun `the highest mode any watch asks for wins`() {
        val merged = AngelSubscriptions.merge(listOf(watch(AngelPacket.QUOTE, sbin, hdfc), watch(AngelPacket.SNAP_QUOTE, sbin)))
        assertEquals(mapOf(sbin to AngelPacket.SNAP_QUOTE, hdfc to AngelPacket.QUOTE), merged)
    }

    @Test
    fun `closing a watch releases only the shares no other watch holds`() {
        val before = AngelSubscriptions.merge(listOf(watch(AngelPacket.QUOTE, sbin, hdfc), watch(AngelPacket.QUOTE, sbin)))
        val after = AngelSubscriptions.merge(listOf(watch(AngelPacket.QUOTE, sbin)))
        val change = AngelSubscriptions.diff(before, after)
        assertEquals(mapOf(AngelPacket.QUOTE to listOf(hdfc)), change.unsubscribe)
        assertEquals(emptyMap<Int, List<AngelInstrument>>(), change.subscribe)
    }

    @Test
    fun `new shares are subscribed in their mode`() {
        val change = AngelSubscriptions.diff(
            mapOf(sbin to AngelPacket.QUOTE),
            mapOf(sbin to AngelPacket.QUOTE, hdfc to AngelPacket.QUOTE, reliance to AngelPacket.SNAP_QUOTE),
        )
        assertEquals(mapOf(AngelPacket.QUOTE to listOf(hdfc), AngelPacket.SNAP_QUOTE to listOf(reliance)), change.subscribe)
        assertEquals(emptyMap<Int, List<AngelInstrument>>(), change.unsubscribe)
    }

    @Test
    fun `a mode change unsubscribes the old mode and subscribes the new`() {
        val change = AngelSubscriptions.diff(mapOf(sbin to AngelPacket.QUOTE), mapOf(sbin to AngelPacket.SNAP_QUOTE))
        assertEquals(mapOf(AngelPacket.QUOTE to listOf(sbin)), change.unsubscribe)
        assertEquals(mapOf(AngelPacket.SNAP_QUOTE to listOf(sbin)), change.subscribe)
    }

    @Test
    fun `no change gives nothing to send`() {
        val same = mapOf(sbin to AngelPacket.QUOTE, reliance to AngelPacket.SNAP_QUOTE)
        assertTrue(AngelSubscriptions.diff(same, same.toMap()).isEmpty)
        assertTrue(AngelSubscriptions.diff(emptyMap(), emptyMap()).isEmpty)
    }
}
