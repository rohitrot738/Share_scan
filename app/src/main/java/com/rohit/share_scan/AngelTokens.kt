package com.rohit.share_scan

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The Angel One token list in use ([AngelTokenBook]): the copy downloaded from the repository's main branch when it
 * is newer, otherwise the copy built into the app. The download is tried at most once a week; a failed or broken
 * one leaves the copy in use. Shaped like [SectorRepository].
 */
object AngelTokens {
    private const val SOURCE = "https://raw.githubusercontent.com/rohitrot738/Share_scan/main/app/src/main/assets/angel-tokens.json"
    private const val ASSET = "angel-tokens.json"
    private const val FILE = "angel-tokens.json"
    private const val REFRESH_MS = 7L * 24 * 60 * 60 * 1000
    /** A real list holds a couple of thousand NSE shares; anything much smaller is an error page. */
    private const val MIN_SYMBOLS = 1_000

    @Volatile private var book: AngelTokenBook? = null

    /** The list in use, read once and then kept; call off the main thread the first time. */
    internal fun book(context: Context): AngelTokenBook {
        book?.let { return it }
        synchronized(this) {
            book?.let { return it }
            val app = context.applicationContext
            val downloaded = File(app.filesDir, FILE).takeIf { it.isFile }?.let { AngelTokenBook.parse(it.readText()) }
            val built = runCatching { app.assets.open(ASSET).bufferedReader().use { it.readText() } }.getOrNull()
                ?.let(AngelTokenBook::parse) ?: AngelTokenBook.EMPTY
            // ISO dates compare as text; an app update can bring a fresher list than an old download.
            val pick = if (downloaded != null && downloaded.size >= MIN_SYMBOLS && downloaded.updated >= built.updated) downloaded else built
            book = pick
            return pick
        }
    }

    /** Downloads a fresh list when the one kept is a week old or missing; call off the main thread. */
    fun refreshIfStale(context: Context) {
        val app = context.applicationContext
        val file = File(app.filesDir, FILE)
        if (file.isFile && System.currentTimeMillis() - file.lastModified() < REFRESH_MS) return
        val text = runCatching { download() }.getOrNull()
        val fresh = AngelTokenBook.parse(text)
        if (text == null || fresh == null || fresh.size < MIN_SYMBOLS) {
            // Try again next week rather than every time the tab opens.
            if (file.isFile) file.setLastModified(System.currentTimeMillis())
            return
        }
        val temp = File(app.filesDir, "$FILE.tmp")
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
        synchronized(this) { book = null }
    }

    private fun download(): String {
        val connection = (URL(SOURCE).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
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
