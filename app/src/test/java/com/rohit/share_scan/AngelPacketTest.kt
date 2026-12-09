package com.rohit.share_scan

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** [AngelPacket]: Angel One's binary feed frames, read the way its own SDK reads them. */
class AngelPacketTest {
    /**
     * A frame as Angel One sends it: [bids] and [asks] are (price in paise, quantity), written with flag 1 for bids
     * and 0 for asks unless [swapFlags]; each level's order count is its place in the frame, from 1.
     */
    private fun frame(
        mode: Int,
        token: String,
        time: Long,
        ltpPaise: Long,
        volume: Long,
        bids: List<Pair<Long, Long>> = emptyList(),
        asks: List<Pair<Long, Long>> = emptyList(),
        swapFlags: Boolean = false,
        exchange: Int = 1,
        highPaise: Long = 0,
        lowPaise: Long = 0,
        closePaise: Long = 0,
    ): ByteArray {
        val size = when (mode) {
            1 -> 51
            2 -> 123
            else -> 379
        }
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(0, mode.toByte())
        buffer.put(1, exchange.toByte())
        token.toByteArray().forEachIndexed { index, byte -> buffer.put(2 + index, byte) }
        buffer.putLong(27, 42)
        buffer.putLong(35, time)
        buffer.putLong(43, ltpPaise)
        if (mode >= 2) {
            buffer.putLong(51, 10)
            buffer.putLong(59, ltpPaise)
            buffer.putLong(67, volume)
            buffer.putDouble(75, 1000.0)
            buffer.putDouble(83, 900.0)
            buffer.putLong(91, ltpPaise)
            buffer.putLong(99, highPaise)
            buffer.putLong(107, lowPaise)
            buffer.putLong(115, closePaise)
        }
        if (mode == 3) {
            val levels = bids.map { Triple(if (swapFlags) 0 else 1, it.first, it.second) } +
                asks.map { Triple(if (swapFlags) 1 else 0, it.first, it.second) }
            levels.forEachIndexed { index, (flag, price, quantity) ->
                val at = 147 + index * 20
                buffer.putShort(at, flag.toShort())
                buffer.putLong(at + 2, quantity)
                buffer.putLong(at + 10, price)
                buffer.putShort(at + 18, (index + 1).toShort())
            }
        }
        return buffer.array()
    }

    private val bids = listOf(81_230L to 50L, 81_225L to 10L)
    private val asks = listOf(81_240L to 70L, 81_245L to 5L)

    @Test
    fun `snap quote gives price volume and the best bid and ask`() {
        val tick = AngelPacket.parse(frame(3, "3045", 1_765_000_000_000, 81_235, 1_200_000, bids, asks))!!
        assertEquals("3045", tick.token)
        assertEquals(3, tick.mode)
        assertEquals(1_765_000_000_000, tick.exchangeMillis)
        assertEquals(BigDecimal("812.35"), tick.price)
        assertEquals(1_200_000L, tick.dayVolume)
        assertEquals(BigDecimal("812.30"), tick.bestBid)
        assertEquals(BigDecimal("812.40"), tick.bestAsk)
    }

    @Test
    fun `bids and asks are told apart by price whatever the flag`() {
        val tick = AngelPacket.parse(frame(3, "3045", 1, 81_235, 1, bids, asks, swapFlags = true))!!
        assertEquals(BigDecimal("812.30"), tick.bestBid)
        assertEquals(BigDecimal("812.40"), tick.bestAsk)
    }

    @Test
    fun `quote mode has volume but no book`() {
        val tick = AngelPacket.parse(frame(2, "3045", 1, 81_235, 777))!!
        assertEquals(777L, tick.dayVolume)
        assertNull(tick.depth)
        assertNull(tick.bestBid)
        assertNull(tick.bestAsk)
    }

    @Test
    fun `ltp mode has only the price`() {
        val tick = AngelPacket.parse(frame(1, "3045", 1, 81_235, 0))!!
        assertEquals(BigDecimal("812.35"), tick.price)
        assertNull(tick.dayVolume)
    }

    @Test
    fun `an exchange time in seconds is read as milliseconds`() {
        assertEquals(1_765_000_000_000, AngelPacket.parse(frame(3, "3045", 1_765_000_000, 81_235, 1, bids, asks))!!.exchangeMillis)
    }

    @Test
    fun `short and unknown frames are ignored`() {
        assertNull(AngelPacket.parse(ByteArray(0)))
        assertNull(AngelPacket.parse("pong".toByteArray()))
        assertNull(AngelPacket.parse(frame(3, "3045", 1, 1, 1).copyOf(200)))
        assertNull(AngelPacket.parse(frame(3, "3045", 1, 1, 1).also { it[0] = 9 }))
    }

    @Test
    fun `subscribe asks for one nse token in snap quote mode`() {
        val json = JSONObject(AngelPacket.subscribe("3045", AngelPacket.NSE_CM, "ss1"))
        assertEquals(1, json.getInt("action"))
        assertEquals("ss1", json.getString("correlationID"))
        val params = json.getJSONObject("params")
        assertEquals(3, params.getInt("mode"))
        val list = params.getJSONArray("tokenList").getJSONObject(0)
        assertEquals(1, list.getInt("exchangeType"))
        assertEquals("3045", list.getJSONArray("tokens").getString(0))
    }

    @Test
    fun `snap quote carries every level of the book best first`() {
        val depth = AngelPacket.parse(
            frame(3, "3045", 1, 81_235, 1, bids = listOf(81_225L to 10L, 81_230L to 50L), asks = listOf(81_245L to 5L, 81_240L to 70L)),
        )!!.depth!!
        assertEquals(listOf(DepthLevel(BigDecimal("812.30"), 50, 2), DepthLevel(BigDecimal("812.25"), 10, 1)), depth.bids)
        assertEquals(listOf(DepthLevel(BigDecimal("812.40"), 70, 4), DepthLevel(BigDecimal("812.45"), 5, 3)), depth.asks)
    }

    @Test
    fun `snap quote carries the day's total buy and sell quantity`() {
        val depth = AngelPacket.parse(frame(3, "3045", 1, 81_235, 1, bids, asks))!!.depth!!
        assertEquals(1000L, depth.totalBuy)
        assertEquals(900L, depth.totalSell)
    }

    @Test
    fun `a one sided book keeps the other side empty`() {
        val tick = AngelPacket.parse(frame(3, "3045", 1, 81_235, 1, asks = asks))!!
        assertEquals(emptyList<DepthLevel>(), tick.depth!!.bids)
        assertEquals(2, tick.depth!!.asks.size)
        assertNull(tick.bestBid)
        assertEquals(BigDecimal("812.40"), tick.bestAsk)
    }

    @Test
    fun `the exchange comes from the second byte`() {
        assertEquals(1, AngelPacket.parse(frame(3, "3045", 1, 81_235, 1, bids, asks))!!.exchange)
        assertEquals(3, AngelPacket.parse(frame(3, "500325", 1, 81_235, 1, bids, asks, exchange = 3))!!.exchange)
    }

    @Test
    fun `subscribe names the exchange`() {
        val json = JSONObject(AngelPacket.subscribe("500325", AngelPacket.BSE_CM, "ss1"))
        val list = json.getJSONObject("params").getJSONArray("tokenList").getJSONObject(0)
        assertEquals(3, list.getInt("exchangeType"))
        assertEquals("500325", list.getJSONArray("tokens").getString(0))
    }

    @Test
    fun `quote mode carries the day's high and low and the previous close`() {
        val tick = AngelPacket.parse(frame(2, "3045", 1, 81_235, 777, highPaise = 82_000, lowPaise = 80_510, closePaise = 80_000))!!
        assertEquals(BigDecimal("820.00"), tick.dayHigh)
        assertEquals(BigDecimal("805.10"), tick.dayLow)
        assertEquals(BigDecimal("800.00"), tick.previousClose)
    }

    @Test
    fun `ltp mode and a zero close carry no previous close`() {
        assertNull(AngelPacket.parse(frame(1, "3045", 1, 81_235, 0))!!.previousClose)
        val zero = AngelPacket.parse(frame(2, "3045", 1, 81_235, 777))!!
        assertNull(zero.previousClose)
        assertNull(zero.dayHigh)
        assertNull(zero.dayLow)
    }

    @Test
    fun `subscribe groups many shares by exchange in the asked mode`() {
        val shares = listOf(AngelInstrument(1, "3045"), AngelInstrument(3, "500325"), AngelInstrument(1, "2885"))
        val json = JSONObject(AngelPacket.subscribe(shares, AngelPacket.QUOTE, "ss2"))
        assertEquals(1, json.getInt("action"))
        assertEquals("ss2", json.getString("correlationID"))
        val params = json.getJSONObject("params")
        assertEquals(2, params.getInt("mode"))
        val lists = params.getJSONArray("tokenList")
        assertEquals(2, lists.length())
        val nse = lists.getJSONObject(0)
        assertEquals(1, nse.getInt("exchangeType"))
        assertEquals(listOf("3045", "2885"), List(nse.getJSONArray("tokens").length()) { nse.getJSONArray("tokens").getString(it) })
        val bse = lists.getJSONObject(1)
        assertEquals(3, bse.getInt("exchangeType"))
        assertEquals("500325", bse.getJSONArray("tokens").getString(0))
    }

    @Test
    fun `unsubscribe is the same message with action 0`() {
        val json = JSONObject(AngelPacket.unsubscribe(listOf(AngelInstrument(1, "3045")), AngelPacket.SNAP_QUOTE, "ss3"))
        assertEquals(0, json.getInt("action"))
        assertEquals(3, json.getJSONObject("params").getInt("mode"))
        assertEquals("3045", json.getJSONObject("params").getJSONArray("tokenList").getJSONObject(0).getJSONArray("tokens").getString(0))
    }
}
