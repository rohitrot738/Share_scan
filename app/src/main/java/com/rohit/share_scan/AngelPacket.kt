package com.rohit.share_scan

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One snapshot of a share from Angel One's live feed: [exchange] (1 NSE cash, 3 BSE cash), [price] and the best bid
 * and ask in rupees, [dayVolume] the shares traded today so far (null in LTP mode), [exchangeMillis] the exchange's
 * time of the snapshot, and in SNAP_QUOTE mode the order book's [depth].
 */
internal data class AngelTick(
    val token: String,
    val mode: Int,
    val exchangeMillis: Long,
    val price: BigDecimal,
    val dayVolume: Long?,
    val bestBid: BigDecimal?,
    val bestAsk: BigDecimal?,
    val exchange: Int = AngelPacket.NSE_CM,
    val depth: MarketDepth? = null,
)

/** One price in the order book: the shares waiting at [price] and how many [orders] they are. */
internal data class DepthLevel(val price: BigDecimal, val quantity: Long, val orders: Int)

/**
 * The order book's best five prices each side, [bids] highest first and [asks] lowest first (an empty level is left
 * out), and the shares waiting to be bought ([totalBuy]) and sold ([totalSell]) at every price.
 */
internal data class MarketDepth(val bids: List<DepthLevel>, val asks: List<DepthLevel>, val totalBuy: Long, val totalSell: Long)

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
    /** BSE's cash market. */
    const val BSE_CM = 3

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
        val depth = if (mode == SNAP_QUOTE) depth(buffer) else null
        return AngelTick(
            token = token,
            mode = mode,
            exchangeMillis = millis(buffer.getLong(35)),
            price = rupees(buffer.getLong(43)),
            dayVolume = if (mode >= QUOTE) buffer.getLong(67) else null,
            bestBid = depth?.bids?.firstOrNull()?.price,
            bestAsk = depth?.asks?.firstOrNull()?.price,
            exchange = bytes[1].toInt(),
            depth = depth,
        )
    }

    /**
     * The book: the five levels each side and the day's totals. The levels are split by their flag, then told apart by
     * price, the lower side being the bids, so a flag read the other way round cannot swap them.
     */
    private fun depth(buffer: ByteBuffer): MarketDepth {
        val sides = (0 until BOOK_LEVELS).map { index ->
            val at = BOOK_AT + index * LEVEL_BYTES
            buffer.getShort(at).toInt() to DepthLevel(
                price = rupees(buffer.getLong(at + 10)),
                quantity = buffer.getLong(at + 2),
                orders = buffer.getShort(at + 18).toInt(),
            )
        }.filter { it.second.price.signum() > 0 }.groupBy({ it.first != 0 }, { it.second })
        // A non-zero flag marks a bid in Angel One's SDK; that decides only a book with one side empty.
        val one = sides[true].orEmpty()
        val other = sides[false].orEmpty()
        val (bids, asks) = if (one.isEmpty() || other.isEmpty() || one.maxOf { it.price } <= other.minOf { it.price }) one to other else other to one
        return MarketDepth(
            bids = bids.sortedByDescending { it.price },
            asks = asks.sortedBy { it.price },
            totalBuy = quantity(buffer.getDouble(75)),
            totalSell = quantity(buffer.getDouble(83)),
        )
    }

    /** A total sent as a double, as whole shares; anything not a sensible count is 0. */
    private fun quantity(value: Double): Long = if (value.isFinite() && value > 0.0) Math.round(value) else 0L

    private fun rupees(paise: Long): BigDecimal = BigDecimal.valueOf(paise, 2)

    /** The exchange time in milliseconds; a time below 10^11 (1973 in milliseconds) can only be seconds, so is scaled. */
    private fun millis(raw: Long): Long = if (raw in 1 until 100_000_000_000L) raw * 1000 else raw

    /** The message that subscribes [token] on [exchange] ([NSE_CM] or [BSE_CM]) in SNAP_QUOTE mode. */
    fun subscribe(token: String, exchange: Int, correlationId: String): String = JSONObject()
        .put("correlationID", correlationId)
        .put("action", 1)
        .put(
            "params",
            JSONObject()
                .put("mode", SNAP_QUOTE)
                .put("tokenList", JSONArray().put(JSONObject().put("exchangeType", exchange).put("tokens", JSONArray().put(token)))),
        )
        .toString()
}
