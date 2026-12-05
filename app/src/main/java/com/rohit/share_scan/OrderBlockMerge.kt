package com.rohit.share_scan

import java.time.LocalDate

/**
 * A share's day for the Order Block boards ([OrderBlockBoard.Row]): its opening read (today's daily candle, read once
 * per session) widened by the minute's spark (its day high and low when Yahoo gives them) and by the prices seen since.
 * A minute Yahoo did not answer for keeps the last read, so a share never drops off the board for it. Free of Android
 * types so it can be unit tested.
 */
object OrderBlockMerge {
    /** Today's daily candle and the previous session's close, read once per session [date] (IST). */
    data class Opening(val candle: IntradayPlan.Candle, val previousClose: Double, val date: LocalDate)

    /** The highest and lowest price seen on [date]. */
    data class DayRange(val high: Double, val low: Double, val date: LocalDate)

    fun row(symbol: String, atr: Double?, opening: Opening, quote: LiveQuote?, seen: DayRange?): OrderBlockBoard.Row {
        val candle = opening.candle
        val price = quote?.price ?: candle.close
        val today = seen?.takeIf { it.date == opening.date }
        val high = listOfNotNull(candle.high, price, quote?.dayHigh, today?.high).max()
        val low = listOfNotNull(candle.low, price, quote?.dayLow, today?.low).min()
        return OrderBlockBoard.Row(symbol, candle.open, high, low, price, quote?.previousClose ?: opening.previousClose, atr)
    }

    /** In market hours, an opening read on another day than [today] must be read again; out of them the last one stands. */
    fun stale(opening: Opening, today: LocalDate, open: Boolean): Boolean = open && opening.date != today

    /** [range] with [price] taken in; a new range when [range] is from another day. */
    fun seen(range: DayRange?, price: Double, date: LocalDate): DayRange =
        if (range == null || range.date != date) DayRange(price, price, date)
        else DayRange(maxOf(range.high, price), minOf(range.low, price), date)
}
