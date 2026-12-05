package com.rohit.share_scan

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * The F&O shares ([FnoList]) for the day: NSE's lot-size file, read once a day with a plain request (no browser
 * headers, so no bot check is worked around) and kept in [CACHE]; when NSE does not answer, the day's kept list, else
 * the list shipped with the app ([BUNDLED]). IO: never on the main thread.
 */
object FnoRepository {
    private const val SOURCE = "https://nsearchives.nseindia.com/content/fo/fo_mktlots.csv"
    private const val USER_AGENT = "ShareScan/1.0 (Android)"
    const val BUNDLED = "fno.json"
    private const val CACHE = "fno.txt"

    /** A file with fewer shares than this is not a lot-size file (an error page, a cut-off answer). */
    private const val MIN_SHARES = 100

    @Volatile private var kept: Pair<LocalDate, Set<String>>? = null

    fun symbols(context: Context, now: Long = System.currentTimeMillis()): Set<String> {
        val today = MarketClock.now(now).toLocalDate()
        kept?.let { (day, list) -> if (day == today) return list }
        val file = File(context.filesDir, CACHE)
        val cached = runCatching { file.readLines() }.getOrNull()
        if (cached != null && cached.firstOrNull() == today.toString()) {
            return remember(today, cached.drop(1).toSet())
        }
        val fresh = runCatching { FnoList.parse(get(SOURCE)) }.getOrDefault(emptyList())
        if (fresh.size >= MIN_SHARES) {
            runCatching { file.writeText((listOf(today.toString()) + fresh).joinToString("\n")) }
            return remember(today, fresh.toSet())
        }
        val older = cached?.drop(1)?.takeIf { it.size >= MIN_SHARES }
        val fallback = older ?: FnoList.bundled(context.assets.open(BUNDLED).bufferedReader().use { it.readText() })
        return remember(today, fallback.toSet())
    }

    private fun remember(day: LocalDate, list: Set<String>): Set<String> = list.also { kept = day to it }

    private fun get(address: String): String {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/csv,text/plain,*/*")
        }
        try {
            if (connection.responseCode !in 200..299) error("NSE answered ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
