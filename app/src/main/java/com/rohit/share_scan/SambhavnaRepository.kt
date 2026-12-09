package com.rohit.share_scan

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The 🎯 संभावना file ([SambhavnaBook]): the repository's evening job publishes it to the cr360-data release, and
 * the app keeps one copy, fetched again as [SambhavnaSchedule.due] says (each weekday evening once the new session's
 * names are out). A failed or broken download leaves the copy in use.
 */
object SambhavnaRepository {
    private const val SOURCE = "https://github.com/rohitrot738/Share_scan/releases/download/cr360-data/sambhavna.json"
    private const val FILE = "sambhavna.json"

    @Volatile private var book: SambhavnaBook? = null

    private val refreshing = Any()

    /** The book already in memory, without reading the file; empty before [book] or a download. */
    fun current(): SambhavnaBook = book ?: SambhavnaBook.EMPTY

    /** The book in use, read once from the kept file; empty before the first download. */
    fun book(context: Context): SambhavnaBook {
        book?.let { return it }
        synchronized(this) {
            book?.let { return it }
            val file = File(context.applicationContext.filesDir, FILE)
            val read = if (file.isFile) SambhavnaBook.parse(runCatching { file.readText() }.getOrNull()) else SambhavnaBook.EMPTY
            return read.also { book = it }
        }
    }

    /** Fetches the file when [SambhavnaSchedule.due]; true when a new book is in use. Call off the main thread. */
    fun refreshIfStale(context: Context, now: java.time.ZonedDateTime = MarketClock.now()): Boolean = synchronized(refreshing) {
        val dir = context.applicationContext.filesDir
        val file = File(dir, FILE)
        val age = if (file.isFile) System.currentTimeMillis() - file.lastModified() else Long.MAX_VALUE
        if (!SambhavnaSchedule.due(book(context).session, age, now)) return false
        val text = runCatching { download() }.getOrNull()
        val fresh = SambhavnaBook.parse(text)
        if (text == null || fresh.session == null) {
            // Try again after the usual wait rather than on every start.
            if (file.isFile) file.setLastModified(System.currentTimeMillis())
            return false
        }
        val temp = File(dir, "$FILE.tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
        // The same session again (a Saturday's check, say) may still change a target's figures: the new one is used.
        val changed = fresh.session != book?.session || fresh.madeTime != book?.madeTime
        synchronized(this) { book = fresh }
        return changed
    }

    private fun download(): String {
        val connection = (URL(SOURCE).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ShareScan/1.0 (Android)")
        }
        try {
            if (connection.responseCode !in 200..299) throw HttpStatusException(connection.responseCode)
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
