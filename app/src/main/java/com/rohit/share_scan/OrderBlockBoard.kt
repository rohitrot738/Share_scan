package com.rohit.share_scan

/**
 * The Order Block screen's two boards: how far each F&O share has gone one way from today's open, in its own average
 * day's range (ATR14 from the scan).
 *
 * A move counts only when it is one-sided: the distance travelled on one side of the open must be more than
 * [ONE_SIDED] times the distance on the other, and the price must still be on that side. Otherwise the share is
 * [Side.CHOPPY]. Free of Android types so it can be unit tested.
 */
object OrderBlockBoard {
    /** Rows on each board. */
    const val TOP = 20

    /** Rows at the top of each board marked as the day's shortlist. */
    const val HIGHLIGHT = 3

    /** How many times farther one side of the open must be than the other. */
    const val ONE_SIDED = 2.0

    enum class Side { BULLISH, BEARISH, CHOPPY }

    /** A share's day so far: [atr] null (or not positive) when the scan has none for it. */
    data class Row(
        val symbol: String,
        val open: Double,
        val high: Double,
        val low: Double,
        val price: Double,
        val previousClose: Double,
        val atr: Double?,
    )

    /** A share on a board: [strength] in ATRs, [change] today's move in percent of the previous close. */
    data class Entry(val symbol: String, val side: Side, val strength: Double, val change: Double, val price: Double)

    /** The strongest of each side, strongest first, with how many were choppy and how many had no ATR. */
    data class Board(val bullish: List<Entry>, val bearish: List<Entry>, val choppy: Int, val missing: Int)

    /** A share to chart: its [entry], and its [rank] on its board (1 first), null when it is on neither board. */
    data class Pick(val entry: Entry, val rank: Int?)

    /**
     * [symbol] at [price] and [change] today, for its chart opened from बाज़ार: on a board, that board's side and rank;
     * off both, the side of today's move and no rank.
     */
    fun pick(board: Board?, symbol: String, price: Double, change: Double): Pick {
        board?.bullish?.indexOfFirst { it.symbol == symbol }?.takeIf { it >= 0 }?.let { i ->
            return Pick(board.bullish[i].copy(price = price, change = change), i + 1)
        }
        board?.bearish?.indexOfFirst { it.symbol == symbol }?.takeIf { it >= 0 }?.let { i ->
            return Pick(board.bearish[i].copy(price = price, change = change), i + 1)
        }
        val side = when {
            change > 0.0 -> Side.BULLISH
            change < 0.0 -> Side.BEARISH
            else -> Side.CHOPPY
        }
        return Pick(Entry(symbol, side, 0.0, change, price), null)
    }

    fun side(open: Double, high: Double, low: Double, price: Double): Side {
        val up = high - open
        val down = open - low
        return when {
            up > ONE_SIDED * down && price > open -> Side.BULLISH
            down > ONE_SIDED * up && price < open -> Side.BEARISH
            else -> Side.CHOPPY
        }
    }

    /** How far [row] has gone one way from its open, in ATRs; 0 when choppy or without an ATR. */
    fun strength(row: Row): Double {
        val atr = row.atr?.takeIf { it > 0.0 } ?: return 0.0
        if (side(row.open, row.high, row.low, row.price) == Side.CHOPPY) return 0.0
        return kotlin.math.abs(row.price - row.open) / atr
    }

    fun rank(rows: List<Row>): Board {
        val (ranked, missing) = rows.partition { (it.atr ?: 0.0) > 0.0 }
        val entries = ranked.map { row ->
            Entry(row.symbol, side(row.open, row.high, row.low, row.price), strength(row), (row.price / row.previousClose - 1.0) * 100.0, row.price)
        }
        val order = compareByDescending<Entry> { it.strength }.thenBy { it.symbol }
        fun board(side: Side) = entries.filter { it.side == side }.sortedWith(order).take(TOP)
        return Board(board(Side.BULLISH), board(Side.BEARISH), entries.count { it.side == Side.CHOPPY }, missing.size)
    }
}
