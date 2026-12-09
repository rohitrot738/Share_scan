package com.rohit.share_scan

import android.content.Context
import androidx.core.content.edit
import java.time.LocalDate

/**
 * Tells of 🎯 संभावना's evening names: run from the background check ([LiveScanWorker]) every 15 minutes, it fetches
 * the file when due and posts one notice per session, before that session's names are of no use (the next open), and
 * only when something is named ([SambhavnaSchedule.notify]).
 */
object SambhavnaNotices {
    fun check(context: Context, now: java.time.ZonedDateTime = MarketClock.now()) {
        if (!AppSettings(context).sambhavnaAlerts) return
        runCatching { SambhavnaRepository.refreshIfStale(context, now) }
        val book = SambhavnaRepository.book(context)
        val prefs = context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        val told = prefs.getString(Prefs.SAMBHAVNA_TOLD, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (!SambhavnaSchedule.notify(book, told, now)) return
        val local = Languages.localized(context)
        val today = now.toLocalDate()
        Notifier.sambhavna(context, SambhavnaText.notifyTitle(local, book, today), SambhavnaText.notifyBody(local, book))
        prefs.edit { putString(Prefs.SAMBHAVNA_TOLD, book.session.toString()) }
    }
}
