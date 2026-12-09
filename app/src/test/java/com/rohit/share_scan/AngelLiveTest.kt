package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.math.BigDecimal

/** [AngelLive]: Angel One's ticks as the app's live quotes. */
class AngelLiveTest {
    private fun tick(previousClose: String?, mode: Int = AngelPacket.QUOTE, price: String = "812.35") = AngelTick(
        token = "3045",
        mode = mode,
        exchangeMillis = 1L,
        price = BigDecimal(price),
        dayVolume = if (mode >= AngelPacket.QUOTE) 1_200_000L else null,
        bestBid = null,
        bestAsk = null,
        previousClose = previousClose?.let(::BigDecimal),
        dayHigh = BigDecimal("820.00"),
        dayLow = BigDecimal("805.10"),
    )

    @Test
    fun `a quote tick becomes a live quote stamped now`() {
        val quote = AngelLive.quoteOf(tick("800.00"), now = 1_765_000_000_000)!!
        assertEquals(812.35, quote.price, 1e-9)
        assertEquals(800.0, quote.previousClose, 1e-9)
        assertEquals(1_765_000_000_000, quote.at)
        assertEquals(820.0, quote.dayHigh!!, 1e-9)
        assertEquals(805.1, quote.dayLow!!, 1e-9)
        assertEquals(1_200_000L, quote.volume)
        assertEquals(1.54375, quote.change, 1e-9)
    }

    @Test
    fun `a tick without a previous close or price gives no quote`() {
        assertNull(AngelLive.quoteOf(tick(null, mode = AngelPacket.LTP), now = 1))
        assertNull(AngelLive.quoteOf(tick("800.00", price = "0.00"), now = 1))
    }

    @Test
    fun `the newer of two quotes is shown`() {
        val yahoo = LiveQuote(810.0, 800.0, at = 1_000)
        val angel = LiveQuote(812.35, 800.0, at = 2_000)
        assertSame(angel, AngelLive.newer(angel, yahoo))
        assertSame(angel, AngelLive.newer(yahoo, angel))
        assertSame(yahoo, AngelLive.newer(null, yahoo))
        assertSame(angel, AngelLive.newer(angel, null))
        assertNull(AngelLive.newer(null, null))
    }
}
