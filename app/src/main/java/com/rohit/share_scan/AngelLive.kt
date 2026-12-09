package com.rohit.share_scan

/** Angel One's ticks as the app's [LiveQuote]s. Free of Android types so it can be unit tested. */
internal object AngelLive {
    /**
     * [tick] as a live quote stamped [now] (the time it is read from an open connection, which Angel One keeps up to
     * date: a share's last trade can be older than its price is stale); null without a price or a previous close.
     */
    fun quoteOf(tick: AngelTick, now: Long): LiveQuote? {
        val price = tick.price.toDouble().takeIf { it > 0.0 } ?: return null
        val previous = tick.previousClose?.toDouble()?.takeIf { it > 0.0 } ?: return null
        return LiveQuote(price, previous, now, tick.dayHigh?.toDouble(), tick.dayLow?.toDouble(), tick.dayVolume)
    }

    /** The later of [a] and [b] by time, either when the other is null. */
    fun newer(a: LiveQuote?, b: LiveQuote?): LiveQuote? = when {
        a == null -> b
        b == null -> a
        b.at > a.at -> b
        else -> a
    }
}
