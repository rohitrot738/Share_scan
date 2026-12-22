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
