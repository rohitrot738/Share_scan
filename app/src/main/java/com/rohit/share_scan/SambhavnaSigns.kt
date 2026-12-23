package com.rohit.share_scan

import java.util.Locale

/**
 * 🎯 संभावना's कल 5% उछाल tab names every share carrying its signs (learner/signs.py): the four base signs and those
 * the weekly learning added, and lists what the risers had in common, the news numbers (learner/events.py) among them.
 * This says which codes the app can show, the unit each is counted in and how its number is written; the words are in
 * SambhavnaText. Free of Android types so it can be unit tested.
 */
object SambhavnaSigns {
    enum class Unit { NONE, TIMES, DAYS, FOLD, CRORE, NET_CRORE }

    /** Counted in sessions or jumps; [NO_SPIKE] when there was none. Filings are counted too. */
    private val COUNTS = setOf("spikes60", "since_spike", "up_streak", "fil_any1", "fil_results1", "fil_any5", "fil_order5")

    /** Changes, written with their sign. */
    private val SIGNED = setOf("chg1", "chg5", "chg20", "chg60", "gap", "body", "high_close_20", "vs_sma20", "vs_sma50", "mkt_chg1",
        "sec_chg1", "vs_sec", "lh_chg")

    /** Spreads and rises from a low, never below nothing. */
    private val SPREADS = setOf("upper_wick", "range", "atr_pct", "max_up20", "vs_low10")

    /** Shares of a whole: where the close sat in the day, the share of the market that rose. */
    private val SHARES = setOf("day_pos", "mkt_up", "deliv", "sec_up5", "lh_vol")

    private val ONE_DECIMAL = setOf("vol1_50", "vol5_50", "rsi", "turnover_cr", "deliv_20")

    /** Net bulk/block buying, crore: written without its sign, the words say buying or selling ([netSell]). */
    private val NET = setOf("deal_net5")

    private val WHOLE = setOf("score")

    /** since_spike when no 8% jump fell in the 60 sessions. */
    private const val NO_SPIKE = 999.0

    /** The candles the evening learns from besides the daily one (learner/frames.py), in the order the screen lists them. */
    val CANDLES = listOf("w1", "h4", "h1", "m30", "m15", "m10", "m5", "m3", "m1")

    /** Each candle's five measures (learner/Frames.kt), and how each is written: as a change, a spread, a fold, a share. */
    private val CANDLE_MEASURES = mapOf("trend" to "signed", "span" to "spread", "vol" to "fold", "pos" to "share", "last" to "signed")

    /** "h1_trend" → ("h1", "trend"); null for any other code. */
    fun candle(code: String): Pair<String, String>? {
        val at = code.indexOf('_')
        if (at < 0) return null
        val frame = code.substring(0, at)
        val measure = code.substring(at + 1)
        return if (frame in CANDLES && measure in CANDLE_MEASURES) frame to measure else null
    }

    /** Every code the screen can say; a sign of any other is counted, not shown. */
    val KNOWN: Set<String> = COUNTS + SIGNED + SPREADS + SHARES + ONE_DECIMAL + WHOLE + NET +
        CANDLES.flatMap { f -> CANDLE_MEASURES.keys.map { "${f}_$it" } }

    fun unit(code: String): Unit = if (candle(code)?.second == "vol") Unit.FOLD else when (code) {
        "spikes60" -> Unit.TIMES
        "since_spike", "up_streak" -> Unit.DAYS
        "vol1_50", "vol5_50", "deliv_20" -> Unit.FOLD
        "turnover_cr" -> Unit.CRORE
        in NET -> Unit.NET_CRORE
        else -> Unit.NONE
    }

    /** [value] of [code] as the screen writes it, without its unit; null for a code it cannot say or no value. */
    fun number(code: String, value: Double): String? {
        if (!value.isFinite()) return null
        candle(code)?.let { (_, measure) ->
            return when (CANDLE_MEASURES[measure]) {
                "signed" -> SambhavnaNumbers.signed(value)
                "spread" -> String.format(Locale.US, "%.1f%%", value * 100)
                "fold" -> String.format(Locale.US, "%.1f", value)
                else -> String.format(Locale.US, "%.0f%%", value * 100)
            }
        }
        return when (code) {
            in COUNTS -> when {
                code == "since_spike" && value >= NO_SPIKE -> null
                value == Math.rint(value) -> String.format(Locale.US, "%.0f", value)
                else -> String.format(Locale.US, "%.1f", value)
            }
            in SIGNED -> SambhavnaNumbers.signed(value)
            in SPREADS -> String.format(Locale.US, "%.1f%%", value * 100)
            in SHARES -> String.format(Locale.US, "%.0f%%", value * 100)
            in ONE_DECIMAL -> String.format(Locale.US, "%.1f", value)
            in WHOLE -> String.format(Locale.US, "%.0f", value)
            in NET -> String.format(Locale.US, "%.1f", Math.abs(value))
            else -> null
        }
    }

    /** Whether [value] of [code] is a net sale, which the screen says in words. */
    fun netSell(code: String, value: Double): Boolean = code in NET && value < 0

    /** Whether [value] of [code] is no deal at all, or one that would be written as "0.0" crore. */
    fun noDeal(code: String, value: Double): Boolean = code in NET && Math.abs(value) < 0.05

    /** A share of the risers (or the rest) with a filing: "40%". */
    fun share(value: Double): String = String.format(Locale.US, "%.0f%%", value * 100)
}
