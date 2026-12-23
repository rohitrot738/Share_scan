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
            Kind.JUMP5 -> R.string.sambhavna_tab_jump5
            Kind.QUIET5 -> R.string.sambhavna_tab_quiet5
            Kind.SPIKE5 -> R.string.sambhavna_tab_spike5
            Kind.DAY -> R.string.sambhavna_tab_day
            Kind.SWING -> R.string.sambhavna_tab_swing
            Kind.MONTH -> R.string.sambhavna_tab_month
            Kind.FALL1 -> R.string.sambhavna_tab_fall1
            Kind.FALL5 -> R.string.sambhavna_tab_fall5
            Kind.FALL20 -> R.string.sambhavna_tab_fall20
        },
    )

    fun within(context: Context, kind: Kind): String = context.getString(
        when (kind) {
            Kind.SPIKE1 -> R.string.sambhavna_in_spike1
            Kind.JUMP5 -> R.string.sambhavna_in_jump5
            Kind.QUIET5 -> R.string.sambhavna_in_quiet5
            Kind.SPIKE5 -> R.string.sambhavna_in_spike5
            Kind.DAY -> R.string.sambhavna_in_day
            Kind.SWING -> R.string.sambhavna_in_swing
            Kind.MONTH -> R.string.sambhavna_in_month
            Kind.FALL1 -> R.string.sambhavna_in_fall1
            Kind.FALL5 -> R.string.sambhavna_in_fall5
            Kind.FALL20 -> R.string.sambhavna_in_fall20
        },
    )

    fun body(context: Context, kind: Kind): String = context.getString(
        when (kind) {
            Kind.SPIKE1 -> R.string.sambhavna_body_spike1
            Kind.JUMP5 -> R.string.sambhavna_body_jump5
            Kind.QUIET5 -> R.string.sambhavna_body_quiet5
            Kind.SPIKE5 -> R.string.sambhavna_body_spike5
            Kind.DAY -> R.string.sambhavna_body_day
            Kind.SWING -> R.string.sambhavna_body_swing
            Kind.MONTH -> R.string.sambhavna_body_month
            Kind.FALL1 -> R.string.sambhavna_body_fall1
            Kind.FALL5 -> R.string.sambhavna_body_fall5
            Kind.FALL20 -> R.string.sambhavna_body_fall20
        },
    )

    fun pct(value: Double?): String = SambhavnaNumbers.pct(value)

    private fun signed(value: Double): String = SambhavnaNumbers.signed(value)

    /**
     * The target's price from the close the share was named at: about, since it is counted from the next open; a fall's
     * is under the close by its target.
     */
    fun targetPrice(pick: SambhavnaBook.Pick, target: SambhavnaBook.Target): String =
        StockFormat.price(pick.close * (1 + if (target.kind.fall) -target.gain else target.gain))

    fun reason(context: Context, reason: SambhavnaBook.Reason): String? = when (reason.code) {
        "spikes60" -> context.getString(R.string.sambhavna_why_spikes60, reason.value.toInt())
        "since_spike" -> if (reason.value.toInt() == 0) {
            context.getString(R.string.sambhavna_why_spike_today)
        } else {
            context.getString(R.string.sambhavna_why_since_spike, reason.value.toInt())
        }
        "range" -> context.getString(R.string.sambhavna_why_range, String.format(Locale.US, "%.1f%%", reason.value * 100))
        "vol5_50" -> context.getString(R.string.sambhavna_why_vol5_50, String.format(Locale.US, "%.1f", reason.value))
        "chg5" -> context.getString(R.string.sambhavna_why_chg5, signed(reason.value))
        "chg20" -> context.getString(R.string.sambhavna_why_chg20, signed(reason.value))
        "trend" -> context.getString(R.string.sambhavna_why_trend)
        // उछाल से पहले's blue: the stretch before the quiet day.
        "blue_days" -> context.getString(R.string.sambhavna_why_blue_days, reason.value.toInt())
        "blue_w20" -> context.getString(R.string.sambhavna_why_blue_w20, String.format(Locale.US, "%.1f%%", reason.value * 100))
        "blue_pos" -> context.getString(R.string.sambhavna_why_blue_pos, String.format(Locale.US, "%.0f%%", reason.value * 100))
        else -> null
    }

    /** Each sign code's name on the कल 5% उछाल tab. */
    private val LABELS = mapOf(
        "chg1" to R.string.sambhavna_sign_chg1,
        "chg5" to R.string.sambhavna_sign_chg5,
        "chg20" to R.string.sambhavna_sign_chg20,
        "chg60" to R.string.sambhavna_sign_chg60,
        "gap" to R.string.sambhavna_sign_gap,
        "body" to R.string.sambhavna_sign_body,
        "upper_wick" to R.string.sambhavna_sign_upper_wick,
        "day_pos" to R.string.sambhavna_sign_day_pos,
        "range" to R.string.sambhavna_sign_range,
        "vol1_50" to R.string.sambhavna_sign_vol1_50,
        "vol5_50" to R.string.sambhavna_sign_vol5_50,
        "spikes60" to R.string.sambhavna_sign_spikes60,
        "since_spike" to R.string.sambhavna_sign_since_spike,
        "max_up20" to R.string.sambhavna_sign_max_up20,
        "up_streak" to R.string.sambhavna_sign_up_streak,
        "vs_low10" to R.string.sambhavna_sign_vs_low10,
        "high_close_20" to R.string.sambhavna_sign_high_close_20,
        "vs_sma20" to R.string.sambhavna_sign_vs_sma20,
        "vs_sma50" to R.string.sambhavna_sign_vs_sma50,
        "rsi" to R.string.sambhavna_sign_rsi,
        "atr_pct" to R.string.sambhavna_sign_atr_pct,
        "turnover_cr" to R.string.sambhavna_sign_turnover_cr,
        "score" to R.string.sambhavna_sign_score,
        "mkt_chg1" to R.string.sambhavna_sign_mkt_chg1,
        "mkt_up" to R.string.sambhavna_sign_mkt_up,
        "sec_chg1" to R.string.sambhavna_sign_sec_chg1,
        "vs_sec" to R.string.sambhavna_sign_vs_sec,
        "sec_up5" to R.string.sambhavna_sign_sec_up5,
        "lh_chg" to R.string.sambhavna_sign_lh_chg,
        "lh_vol" to R.string.sambhavna_sign_lh_vol,
        "fil_any1" to R.string.sambhavna_sign_fil_any1,
        "fil_results1" to R.string.sambhavna_sign_fil_results1,
        "fil_any5" to R.string.sambhavna_sign_fil_any5,
        "fil_order5" to R.string.sambhavna_sign_fil_order5,
        "deliv" to R.string.sambhavna_sign_deliv,
        "deliv_20" to R.string.sambhavna_sign_deliv_20,
        "deal_net5" to R.string.sambhavna_sign_deal_net5,
    )

    /** A candle's name: "1 घंटा", "1 हफ़्ता", "सब candle साथ"; [frame] as given for one the app does not know. */
    fun candle(context: Context, frame: String): String = CANDLE_NAMES[frame]?.let(context::getString) ?: frame

    private val CANDLE_NAMES = mapOf(
        "m1" to R.string.candle_m1, "m3" to R.string.candle_m3, "m5" to R.string.candle_m5, "m10" to R.string.candle_m10,
        "m15" to R.string.candle_m15, "m30" to R.string.candle_m30, "h1" to R.string.candle_h1, "h4" to R.string.candle_h4,
        "w1" to R.string.candle_w1, "all" to R.string.candle_all,
    )

    private val CANDLE_MEASURES = mapOf(
        "trend" to R.string.candle_trend, "span" to R.string.candle_span, "vol" to R.string.candle_vol,
        "pos" to R.string.candle_pos, "last" to R.string.candle_last,
    )

    /** What [code] is called: its own words, or a candle's measure ("1 घंटा candle: 20 candle के औसत से भाव"). */
    private fun label(context: Context, code: String): String? = LABELS[code]?.let(context::getString)
        ?: SambhavnaSigns.candle(code)?.let { (frame, measure) ->
            context.getString(R.string.candle_measure, candle(context, frame), context.getString(CANDLE_MEASURES.getValue(measure)))
        }

    /**
     * [value] of [code] with its unit: "3 बार", "1.5 गुना", "+4.1%", "₹2.5 करोड़ की शुद्ध ख़रीद"; "कोई नहीं" when no 8% jump
     * fell in 60 days.
     */
    private fun amount(context: Context, code: String, value: Double): String? {
        val n = SambhavnaSigns.number(code, value)
            ?: return if (code == "since_spike" && value.isFinite()) context.getString(R.string.sambhavna_sign_no_spike) else null
        return when (SambhavnaSigns.unit(code)) {
            SambhavnaSigns.Unit.TIMES -> context.getString(R.string.sambhavna_unit_times, n)
            SambhavnaSigns.Unit.DAYS -> context.getString(R.string.sambhavna_unit_days, n)
            SambhavnaSigns.Unit.FOLD -> context.getString(R.string.sambhavna_unit_fold, n)
            SambhavnaSigns.Unit.CRORE -> context.getString(R.string.sambhavna_unit_crore, n)
            SambhavnaSigns.Unit.NET_CRORE -> context.getString(
                if (SambhavnaSigns.netSell(code, value)) R.string.sambhavna_unit_net_sell else R.string.sambhavna_unit_net_buy, n,
            )
            SambhavnaSigns.Unit.NONE -> n
        }
    }

    /** "60 दिन में 8% से ज़्यादा उछाल: कम से कम 3 बार"; an added sign also says the day it came in. */
    fun sign(context: Context, sign: SambhavnaBook.Sign, withDay: Boolean = true): String? {
        val label = label(context, sign.code) ?: return null
        val value = amount(context, sign.code, sign.value) ?: return null
        // "At most a net buying of −₹1 crore" is said "at least a net sale of ₹1 crore".
        val atLeast = sign.atLeast != SambhavnaSigns.netSell(sign.code, sign.value)
        val bound = context.getString(if (atLeast) R.string.sambhavna_op_at_least else R.string.sambhavna_op_at_most, value)
        val since = sign.since
        return if (withDay && since != null) {
            context.getString(R.string.sambhavna_sign_added, label, bound, BigMoneyText.day(since))
        } else {
            context.getString(R.string.sambhavna_sign_line, label, bound)
        }
    }

    /** "5 दिन का बदलाव: इनमें +4.1%, बाक़ी में +0.3%"; a filing count as the share with one or more. */
    fun common(context: Context, common: SambhavnaBook.Common): String? {
        val label = label(context, common.code) ?: return null
        if (common.share) {
            return context.getString(
                R.string.sambhavna_common_share_line, label, SambhavnaSigns.share(common.risers), SambhavnaSigns.share(common.rest),
            )
        }
        val risers = amount(context, common.code, common.risers) ?: return null
        val rest = amount(context, common.code, common.rest) ?: return null
        return context.getString(R.string.sambhavna_common_line, label, risers, rest)
    }

    fun why(context: Context, pick: SambhavnaBook.Pick): String =
        pick.why.mapNotNull { reason(context, it) }.ifEmpty { listOf(context.getString(R.string.sambhavna_why_none)) }.joinToString(", ")

    /**
     * The list card's mark: "📉 कल 5% गिरावट · 72%" when a fall names the share (first, as a holder would sell), and
     * "🎯 4 हफ़्ते 5% · 68%", its best rise; null when it has neither.
     */
    fun mark(context: Context, book: SambhavnaBook, symbol: String): String? = listOfNotNull(
        book.fall(symbol)?.let { (target, pick) -> context.getString(R.string.sambhavna_mark_fall, tab(context, target.kind), pct(pick.pastHit)) },
        book.best(symbol)?.let { (target, pick) -> context.getString(R.string.sambhavna_mark, tab(context, target.kind), pct(pick.pastHit)) },
    ).takeIf { it.isNotEmpty() }?.joinToString("  ")

    /** The detail's lines, one per shown target naming the share; null when none does. */
    fun detail(context: Context, book: SambhavnaBook, symbol: String): String? =
        book.of(symbol).takeIf { it.isNotEmpty() }?.joinToString("\n") { (target, pick) ->
            context.getString(
                if (target.kind.fall) R.string.sambhavna_detail_fall else R.string.sambhavna_detail,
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
