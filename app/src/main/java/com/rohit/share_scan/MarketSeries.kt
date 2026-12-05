package com.rohit.share_scan

/**
 * Every F&O share's day for the बाज़ार screen's lines: the 5-minute closes Yahoo's spark gives at open
 * ([LiveQuotes.parseSparkLines]), then each minute's price added as it comes. Free of Android types so it can be unit
 * tested.
 */
object MarketSeries {
    /** A price at [at] (epoch seconds). */
    data class Point(val at: Long, val price: Double)

    /** A share's day: the previous session's close and its prices so far, oldest first. */
    data class Line(val previousClose: Double, val points: List<Point>)
}
