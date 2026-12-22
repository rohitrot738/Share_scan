package com.rohit.share_scan

/*
 * Horizon, the third look (🎨 रूप-रंग → Background): what can be worked out without Android, so it is unit tested.
 */

/** Horizon's colours (रूप-रंग → दिन या रात): the phone's own light or dark, always day, or always night. */
enum class DayNight(val key: String) {
    PHONE("phone"),
    DAY("day"),
    NIGHT("night");

    companion object {
        fun fromKey(key: String?): DayNight = entries.firstOrNull { it.key == key } ?: PHONE
    }
}

/** The app's night mode: the phone's, light, or dark (ShareScanApp maps it to AppCompat's). */
enum class NightMode { FOLLOW, DAY, NIGHT }

/** The Milky Way and Space Glass are always dark; Horizon follows [dayNight]. */
fun nightMode(background: BackgroundChoice, dayNight: DayNight): NightMode = when {
    !background.plain -> NightMode.NIGHT
    dayNight == DayNight.DAY -> NightMode.DAY
    dayNight == DayNight.NIGHT -> NightMode.NIGHT
    else -> NightMode.FOLLOW
}

/** The Nifty 50's last close and its move from the close before, in percent ([niftyMove]). */
data class NiftyMove(val close: Double, val percent: Double)

/**
 * Horizon's Nifty line from the series every scan fetches ([ScanOutput.benchmark]): the last close and its move from
 * the one before. Null without two closes, or when the one before is not above zero, so the line hides rather than
 * showing a made-up 0.00%.
 */
fun niftyMove(closes: List<Double>): NiftyMove? {
    if (closes.size < 2) return null
    val before = closes[closes.size - 2]
    val last = closes.last()
    if (before <= 0.0 || last <= 0.0) return null
    return NiftyMove(last, (last - before) / before * 100.0)
}

/**
 * The day's change on Horizon's thin row: "+2.40%", "−1.20%" (a real minus sign), "0.00%" for no move (a change that
 * rounds to nothing is not signed), and "—" when the scan has no day's change for the share.
 */
fun cleanChangeText(change: Double?): String {
    if (change == null) return "—"
    val text = String.format(java.util.Locale.US, "%.2f", kotlin.math.abs(change))
    return when {
        text == "0.00" -> "0.00%"
        change > 0 -> "+$text%"
        else -> "\u2212$text%"
    }
}

/**
 * Where [price] sits between [low] and [high] on the share page's range bar, from 0 (at or below the low) to 1 (at or
 * above the high); null for a flat or upside-down range, or a value that is not a number.
 */
fun rangeFraction(low: Double, high: Double, price: Double): Float? {
    if (!low.isFinite() || !high.isFinite() || !price.isFinite() || high <= low) return null
    return ((price - low) / (high - low)).coerceIn(0.0, 1.0).toFloat()
}
