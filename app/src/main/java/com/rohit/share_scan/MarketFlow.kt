package com.rohit.share_scan

/**
 * Where buyers and sellers are going, for the बाज़ार screen: each minute's round gives a share's price and the shares
 * traded so far today; the growth in volume since the last round, times the price, counts to buyers when the price rose
 * and to sellers when it fell (an unchanged price keeps the share's last direction: the tick rule). A share's net is
 * the sum over the last [windowMs]. An estimate from minute prices and volumes, not real orders. Main-thread or
 * feed-lock use only; free of Android types so it can be unit tested.
 */
class MarketFlow(private val windowMs: Long = WINDOW_MS) {
    private class Seen(val at: Long, val price: Double, val volume: Long, val direction: Int)

    private class Event(val at: Long, val rupees: Double)

    private val seen = HashMap<String, Seen>()
    private val events = HashMap<String, ArrayDeque<Event>>()
    private val twice = HashSet<String>()

    /** Takes [symbol]'s quote at [atMs]; one not after the last is ignored, one without [volume] counts nothing. */
    fun take(symbol: String, atMs: Long, price: Double, volume: Long?) {
        if (volume == null || volume <= 0L || !price.isFinite() || price <= 0.0) return
        val last = seen[symbol]
        if (last != null && atMs <= last.at) return
        if (last == null || volume < last.volume) {
            seen[symbol] = Seen(atMs, price, volume, 0)
            if (last != null) events.remove(symbol)
            return
        }
        twice += symbol
        val direction = when {
            price > last.price -> 1
            price < last.price -> -1
            else -> last.direction
        }
        val traded = volume - last.volume
        if (traded > 0L && direction != 0) {
            events.getOrPut(symbol) { ArrayDeque() }.addLast(Event(atMs, traded * price * direction))
        }
        seen[symbol] = Seen(atMs, price, volume, direction)
    }

    /** [symbol]'s net rupees over the window ending [nowMs]: positive to buyers, negative to sellers. */
    fun net(symbol: String, nowMs: Long): Double {
        val list = events[symbol] ?: return 0.0
        while (list.isNotEmpty() && list.first().at < nowMs - windowMs) list.removeFirst()
        return list.sumOf { it.rupees }
    }

    /** True once some share has been seen in two rounds: before that nothing can be told. */
    fun ready(): Boolean = twice.isNotEmpty()

    fun clear() {
        seen.clear()
        events.clear()
        twice.clear()
    }

    companion object {
        /** The flow's window: the last 15 minutes. */
        const val WINDOW_MS = 15 * 60_000L
    }
}
