package com.rohit.share_scan

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One snapshot of a share from Angel One's live feed: [price] and the best bid and ask in rupees, [dayVolume] the
 * shares traded today so far (null in LTP mode), [exchangeMillis] the exchange's time of the snapshot.
 */
internal data class AngelTick(
    val token: String,
    val mode: Int,
    val exchangeMillis: Long,
    val price: BigDecimal,
    val dayVolume: Long?,
    val bestBid: BigDecimal?,
    val bestAsk: BigDecimal?,
)

/**
 * Angel One's WebSocket 2.0 frames, little-endian, read the way its own SDK reads them: mode, exchange, token,
 * sequence, exchange time and last price for every mode; volume and the day's candle from QUOTE on; the best five
 * bids and asks in SNAP_QUOTE. Prices come in paise.
 */
internal object AngelPacket {
    const val LTP = 1
    const val QUOTE = 2
    const val SNAP_QUOTE = 3

    /** NSE's cash market. */
    const val NSE_CM = 1

    private val SIZES = mapOf(LTP to 51, QUOTE to 123, SNAP_QUOTE to 379)
    private const val BOOK_AT = 147
    private const val BOOK_LEVELS = 10
    private const val LEVEL_BYTES = 20

    /** [bytes] as a tick; null for a frame of another mode, a short one, or anything else. */
    fun parse(bytes: ByteArray): AngelTick? {
        if (bytes.isEmpty()) return null
        val mode = bytes[0].toInt()
        val size = SIZES[mode] ?: return null
        if (bytes.size < size) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val token = String(bytes, 2, 25, Charsets.US_ASCII).substringBefore('\u0000')
        val book = if (mode == SNAP_QUOTE) book(buffer) else null
        return AngelTick(
            token = token,
            mode = mode,
            exchangeMillis = millis(buffer.getLong(35)),
            price = rupees(buffer.getLong(43)),
            dayVolume = if (mode >= QUOTE) buffer.getLong(67) else null,
            bestBid = book?.first,
            bestAsk = book?.second,
        )
    }

    /**
     * The best bid and ask from the five levels each side. The levels are split by their flag, then told apart by
     * price, the lower side being the bids, so a flag read the other way round cannot swap them.
     */
    private fun book(buffer: ByteBuffer): Pair<BigDecimal?, BigDecimal?> {
        val sides = (0 until BOOK_LEVELS).map { index ->
            val at = BOOK_AT + index * LEVEL_BYTES
            buffer.getShort(at).toInt() to buffer.getLong(at + 10)
        }.filter { it.second > 0 }.groupBy({ it.first != 0 }, { it.second })
        // A non-zero flag marks a bid in Angel One's SDK; that decides only a book with one side empty.
        val one = sides[true].orEmpty()
        val other = sides[false].orEmpty()
        val (bids, asks) = if (one.isEmpty() || other.isEmpty() || one.max() <= other.min()) one to other else other to one
        return bids.maxOrNull()?.let(::rupees) to asks.minOrNull()?.let(::rupees)
    }

    private fun rupees(paise: Long): BigDecimal = BigDecimal.valueOf(paise, 2)

    /** The exchange time in milliseconds; a time below 10^11 (1973 in milliseconds) can only be seconds, so is scaled. */
    private fun millis(raw: Long): Long = if (raw in 1 until 100_000_000_000L) raw * 1000 else raw

    /** The message that subscribes [token] on NSE's cash market in SNAP_QUOTE mode. */
    fun subscribe(token: String, correlationId: String): String = JSONObject()
        .put("correlationID", correlationId)
        .put("action", 1)
        .put(
            "params",
            JSONObject()
                .put("mode", SNAP_QUOTE)
                .put("tokenList", JSONArray().put(JSONObject().put("exchangeType", NSE_CM).put("tokens", JSONArray().put(token)))),
        )
        .toString()
}
