package com.rohit.share_scan

import android.content.Context
import com.rohit.share_scan.SambhavnaBook.Kind
import java.time.LocalDate
import java.util.Locale

/** 🎯 संभावना's words: the targets' names, a card's lines, the list's mark and the evening's notice. */
object SambhavnaText {
    fun tab(context: Context, kind: Kind): String = context.getString(
        when (kind) {
            Kind.SPIKE1 -> R.string.sambhavna_tab_spike1
            Kind.SPIKE5 -> R.string.sambhavna_tab_spike5
            Kind.DAY -> R.string.sambhavna_tab_day
            Kind.SWING -> R.string.sambhavna_tab_swing
            Kind.MONTH -> R.string.sambhavna_tab_month
        },
    )

    fun within(context: Context, kind: Kind): String = context.getString(
        when (kind) {
            Kind.SPIKE1 -> R.string.sambhavna_in_spike1
            Kind.SPIKE5 -> R.string.sambhavna_in_spike5
            Kind.DAY -> R.string.sambhavna_in_day
            Kind.SWING -> R.string.sambhavna_in_swing
            Kind.MONTH -> R.string.sambhavna_in_month
        },
    )

    fun body(context: Context, kind: Kind): String = context.getString(
        when (kind) {
            Kind.SPIKE1 -> R.string.sambhavna_body_spike1
            Kind.SPIKE5 -> R.string.sambhavna_body_spike5
            Kind.DAY -> R.string.sambhavna_body_day
            Kind.SWING -> R.string.sambhavna_body_swing
            Kind.MONTH -> R.string.sambhavna_body_month
        },
    )

    /** "68%" of a share 0..1; "—" when unknown. */
    fun pct(value: Double?): String = value?.let { String.format(Locale.US, "%.0f%%", it * 100) } ?: "—"

    /** "+7.2%" / "−3.1%" of a share 0..1. */
    private fun signed(value: Double): String =
        String.format(Locale.US, "%s%.1f%%", if (value >= 0) "+" else "−", kotlin.math.abs(value) * 100)

    /** The target's price from the close the share was named at: about, since it is counted from the next open. */
    fun targetPrice(pick: SambhavnaBook.Pick, target: SambhavnaBook.Target): String = StockFormat.price(pick.close * (1 + target.gain))

    fun reason(context: Context, reason: SambhavnaBook.Reason): String? = when (reason.code) {
        "spikes60" -> context.getString(R.string.sambhavna_why_spikes60, reason.value.toInt())
        "since_spike" -> context.getString(R.string.sambhavna_why_since_spike, reason.value.toInt())
        "range" -> context.getString(R.string.sambhavna_why_range, String.format(Locale.US, "%.1f%%", reason.value * 100))
        "vol5_50" -> context.getString(R.string.sambhavna_why_vol5_50, String.format(Locale.US, "%.1f", reason.value))
        "chg5" -> context.getString(R.string.sambhavna_why_chg5, signed(reason.value))
        "chg20" -> context.getString(R.string.sambhavna_why_chg20, signed(reason.value))
        "trend" -> context.getString(R.string.sambhavna_why_trend)
        else -> null
    }

    fun why(context: Context, pick: SambhavnaBook.Pick): String =
        pick.why.mapNotNull { reason(context, it) }.ifEmpty { listOf(context.getString(R.string.sambhavna_why_none)) }.joinToString(", ")

    /** The list card's mark: "🎯 4 हफ़्ते 5% · 68%", the share's best name today; null when it has none. */
    fun mark(context: Context, book: SambhavnaBook, symbol: String): String? =
        book.best(symbol)?.let { (target, pick) -> context.getString(R.string.sambhavna_mark, tab(context, target.kind), pct(pick.pastHit)) }

    /** The detail's lines, one per shown target naming the share; null when none does. */
    fun detail(context: Context, book: SambhavnaBook, symbol: String): String? =
        book.of(symbol).takeIf { it.isNotEmpty() }?.joinToString("\n") { (target, pick) ->
            context.getString(
                R.string.sambhavna_detail,
                tab(context, target.kind),
                pct(pick.pastHit),
                targetPrice(pick, target),
                within(context, target.kind),
            )
        }

    /** "कल के लिए · शाम 19:42 बने" when the names are of today's close, else the close's day. */
    fun subtitle(context: Context, book: SambhavnaBook, today: LocalDate): String {
        val made = book.madeTime ?: "—"
        return if (book.session == today) {
            context.getString(R.string.sambhavna_subtitle_tomorrow, made)
        } else {
            context.getString(R.string.sambhavna_subtitle, BigMoneyText.day(book.session), made)
        }
    }

    fun notifyTitle(context: Context, book: SambhavnaBook, today: LocalDate): String = if (book.session == today) {
        context.getString(R.string.sambhavna_notify_title_tomorrow, book.symbols.size)
    } else {
        context.getString(R.string.sambhavna_notify_title, BigMoneyText.day(book.session), book.symbols.size)
    }

    /** "आज 1%: A, B, C · 4 हफ़्ते 5%: D". */
    fun notifyBody(context: Context, book: SambhavnaBook): String =
        book.shown.filter { it.picks.isNotEmpty() }.joinToString(" · ") { t -> tab(context, t.kind) + ": " + t.picks.joinToString(", ") { it.symbol } }
}
