package com.rohit.share_scan

/**
 * The shares Menu → Footprint और Order Flow offers, each opening its share page on the Order Flow tab, whose footprint
 * comes live from Angel One in market hours (StockDetailSheet.startFeed): the starred ones from A to Z, then the
 * scan's first [TOP] that are not starred, in the scan's order. NSE shares only, as the live footprint is for NSE
 * shares; each once. Free of Android types so it can be unit tested.
 */
internal object FootprintPicks {
    const val TOP = 20

    data class Groups<T>(val starred: List<T>, val top: List<T>)

    fun <T> of(shares: List<T>, starred: Set<String>, symbol: (T) -> String, nse: (T) -> Boolean, top: Int = TOP): Groups<T> {
        val live = shares.filter(nse).distinctBy(symbol)
        val (stars, rest) = live.partition { symbol(it) in starred }
        return Groups(stars.sortedBy(symbol), rest.take(top))
    }
}
