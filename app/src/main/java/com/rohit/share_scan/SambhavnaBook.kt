package com.rohit.share_scan

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

/**
 * 🎯 संभावना: the evening's file (learner/sambhavna.py, published by .github/workflows/sambhavna.yml): for each
 * target, its check (the rule judged on four three-month windows the learning never saw), its live track record, and
 * the shares named for the next session. Every target whose check ran has a tab ([tabs]); those whose check met the
 * bar, and whose record has not fallen below it, are [shown], and only their names reach the list, the detail and the
 * evening's notice. The others are [Target.held]: a tab marked ⚠ and nothing more. Free of Android types so it can be
 * unit tested.
 */
class SambhavnaBook(
    /** The close the names were learned from; the names are for the session after it. */
    val session: LocalDate?,
    /** When the check was last run. */
    val checked: LocalDate?,
    /** "19:42": when the job wrote the file, India time. */
    val madeTime: String?,
    /** In the file's order, only the targets the app knows. */
    val targets: List<Target>,
    /** 🔍 उछाल की जाँच: the session's 8%+ risers and what the evening before knew of them; null in an older file. */
    val jumps: Jumps? = null,
    /** 🚀 उछाल शुरू's morning table; null when the job had none. */
    val early: EarlyBook? = null,
    /** When the candles were last compared (Saturday's check); null before the first comparison. */
    val candlesMade: LocalDate? = null,
    /** Sessions each candle covers so far (learner/frames.py); a candle is compared once it covers [candlesNeeded]. */
    val candleDays: Map<String, Int> = emptyMap(),
    val candlesNeeded: Int = 189,
) {
    /** A candle's place in its target's comparison. */
    enum class CandleStatus(val id: String) {
        /** Helped the most: the target learns from it until the next comparison. */
        KEPT("kept"),

        /** Helped, but another helped more. */
        BETTER("better"),

        /** Did not help enough to keep. */
        NO_GAIN("no_gain"),

        /** Not enough sessions yet to judge it. */
        WAITING("waiting");

        companion object {
            fun of(id: String): CandleStatus? = entries.firstOrNull { it.id == id }
        }
    }

    /**
     * A candle against the daily learning on the windows it covers: its names' share that reached the target ([hit]) and
     * that lost ([lost]) beside the daily learning's on the same windows ([baseHit], [baseLost]).
     */
    data class CandleRow(
        val frame: String,
        val status: CandleStatus,
        val sessions: Int,
        val needed: Int,
        val named: Int?,
        val hit: Double?,
        val lost: Double?,
        val baseHit: Double?,
        val baseLost: Double?,
    )

    /** A target's comparison: the candles it kept and a row for each. */
    data class Candles(val kept: List<String>, val rows: List<CandleRow>)

    /**
     * The targets, in the order the screen shows them (jumps first, as the approved screen has them), then the falls
     * (गिरावट): shares likely to fall, sold at the next open, their "gain" the fall from that sale.
     */
    enum class Kind(val id: String, val fall: Boolean = false) {
        SPIKE1("spike1"),
        JUMP5("jump5"),

        /** उछाल से पहले: shares quiet today (the red mark on a chart, before a run), named before they move. */
        QUIET5("quiet5"),
        SPIKE5("spike5"),
        DAY("day"),
        SWING("swing"),
        MONTH("month"),
        FALL1("fall1", fall = true),
        FALL5("fall5", fall = true),
        FALL20("fall20", fall = true),
        ;

        companion object {
            fun of(id: String): Kind? = entries.firstOrNull { it.id == id }
        }
    }

    /** Of the names: how many could be bought, and of those, the share that reached the target and so on. */
    data class Figures(
        val named: Int,
        val hit: Double?,
        val restUp: Double?,
        val lost: Double?,
        /** Of all names, the share locked at the upper limit all the next session: could not be bought. */
        val locked: Double?,
        /** The mean result of a name: the target when reached, else the close at the end. */
        val mean: Double?,
        /** The check's evenings, and how a share picked at random did. */
        val evenings: Int? = null,
        val random: Double? = null,
        /** The record's names still waiting for their sessions to pass, and the sessions it covers. */
        val pending: Int? = null,
        val sessions: Int? = null,
    )

    /** One reason a card gives: a code the learner wrote and its value. */
    data class Reason(val code: String, val value: Double)

    data class Pick(
        val symbol: String,
        val market: String,
        /** The close the share was named at; the target is counted from the next open, so a price from it is about. */
        val close: Double,
        /** The learning's own chance that it can be bought and reaches the target. */
        val chance: Double,
        /** Of the checked closes with a like chance: how many, and the share that reached the target. */
        val pastNamed: Int,
        val pastHit: Double,
        val why: List<Reason>,
    )

    /** A sign the jump target's names carry: [code] at least, or at most, [value]; [since] the learning added it. */
    data class Sign(val code: String, val atLeast: Boolean, val value: Double, val since: LocalDate?)

    /**
     * Of the closes followed by a rise: [code]'s middle value among them, and among the rest; with [share], the share of
     * each that had one or more (a filing count, mostly nothing either way).
     */
    data class Common(val code: String, val risers: Double, val rest: Double, val share: Boolean = false)

    data class Signs(
        /** The four signs every name carries. */
        val base: List<Sign>,
        /** The signs the weekly learning added, each judged on sessions it had not seen. */
        val added: List<Sign>,
        /** The learning's best sign that did not hold on those sessions; null when none was tried. */
        val tried: Sign?,
        /** By the rise ("2" for 2%+), what the risers had in common, most telling first. */
        val common: Map<Int, List<Common>>,
        /** Signs this app cannot say: they still narrow the names. */
        val unknown: Int,
    )

    /** A share that closed 8%+ over the close before, and the evening before it ([Jumps]). */
    data class Riser(
        val symbol: String,
        val market: String,
        val sector: String,
        val rise: Double,
        /** The opening gap over the close before. */
        val gap: Double?,
        /** The day's volume ÷ the 50-session mean. */
        val vol: Double?,
        /** Closed at the day's high. */
        val atHigh: Boolean,
        /** Locked at its upper limit all day: high = low. */
        val locked: Boolean,
        /** Its industry's median move that day. */
        val secChg1: Double?,
        /** The evening before: its कल 8% chance and rank among all shares, as computed then; null when not kept. */
        val chance: Double?,
        val rank: Int?,
        /** Of the four jump signs, how many it carried; null without that evening's row. */
        val signs: Int?,
        /** The tabs that named it that evening, in the screen's order. */
        val named: List<Kind>,
        val deliv: Double?,
        val dealNet5: Double?,
        /** Filings that evening, and on the day itself. */
        val filings: Int?,
        val filingsDay: Int?,
    )

    data class JumpLog(val sessions: Int, val risers: Int, val caught: Int, val top50: Int)

    data class Jumps(
        val session: LocalDate?,
        val count: Int,
        /** Named in any tab the evening before. */
        val caught: Int,
        /** In the top 50 by that evening's कल 8% chance. */
        val top50: Int,
        /** Whether the evening before's chances were kept (blank chances otherwise). */
        val kept: Boolean,
        val risers: List<Riser>,
        val log30: JumpLog?,
        /** What the risers of the last 60 sessions had in common the evening before, most telling first. */
        val common: List<Common>,
    )

    data class Target(
        val kind: Kind,
        /** The gain over the next open, e.g. 0.05. */
        val gain: Double,
        /** Sessions the target has to be reached in. */
        val sessions: Int,
        /** "check" or "record" when not shown; null when it is. */
        val hidden: String?,
        val check: Figures?,
        val record: Figures?,
        val picks: List<Pick>,
        /**
         * The jump target's: how every share with the base signs did in the check, and the learning's top 10 a day; the
         * quiet target's pool is every quiet share.
         */
        val pool: Figures? = null,
        val top10: Figures? = null,
        val signs: Signs? = null,
        /** Its candles' comparison; null before the first. */
        val candles: Candles? = null,
    ) {
        val shown: Boolean get() = hidden == null && check != null

        /** Has a tab but failed its check or its record: its names stay on that tab, marked ⚠. */
        val held: Boolean get() = check != null && !shown
    }

    /** The targets with a tab, in the screen's order: every one whose check ran. */
    val tabs: List<Target> = targets.filter { it.check != null }.sortedBy { it.kind.ordinal }

    /** The tabs whose names count: they reach the list, the detail and the evening's notice. */
    val shown: List<Target> = tabs.filter { it.shown }

    /** Targets the app knows whose check did not run: no tab; the screen names them. */
    val unchecked: List<Target> = targets.filter { it.check == null }.sortedBy { it.kind.ordinal }

    /** The tab the sheet opens on: the first that passed, else the first. */
    val opening: Kind? get() = (shown.firstOrNull() ?: tabs.firstOrNull())?.kind

    /** Names across the shown targets. */
    val count: Int get() = shown.sumOf { it.picks.size }

    /** The named shares, each once, in the shown targets' order. */
    val symbols: List<String> get() = shown.flatMap { t -> t.picks.map { it.symbol } }.distinct()

    /** The shown targets naming [symbol], with its name in each. */
    fun of(symbol: String): List<Pair<Target, Pick>> =
        shown.mapNotNull { t -> t.picks.firstOrNull { it.symbol == symbol }?.let { t to it } }

    /** The rise a list card marks with 🎯: the one whose like closes did best. */
    fun best(symbol: String): Pair<Target, Pick>? = of(symbol).filter { !it.first.kind.fall }.maxByOrNull { it.second.pastHit }

    /** The fall a list card warns of with 📉: the one whose like closes did best; null when no fall names the share. */
    fun fall(symbol: String): Pair<Target, Pick>? = of(symbol).filter { it.first.kind.fall }.maxByOrNull { it.second.pastHit }

    companion object {
        val EMPTY = SambhavnaBook(null, null, null, emptyList())

        /** Reason codes the app can say. */
        val REASONS = setOf("spikes60", "since_spike", "range", "vol5_50", "chg5", "chg20", "trend")

        fun parse(text: String?): SambhavnaBook = text?.let { raw ->
            runCatching {
                val root = JSONObject(raw)
                if (root.optInt("version") != 1) return EMPTY
                val targets = root.getJSONArray("targets").objects().mapNotNull { target(it) }
                SambhavnaBook(
                    session = LocalDate.parse(root.getString("session")),
                    checked = root.text("checked")?.let(LocalDate::parse),
                    madeTime = root.text("made")?.let { made -> runCatching { ZonedDateTime.parse(made).toLocalTime() }.getOrNull() }
                        ?.let { String.format(java.util.Locale.US, "%02d:%02d", it.hour, it.minute) },
                    targets = targets,
                    jumps = root.optJSONObject("jumps")?.let { runCatching { jumps(it) }.getOrNull() },
                    early = EarlyBook.parse(root.optJSONObject("early")),
                    candlesMade = root.optJSONObject("frames")?.text("made")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                    candleDays = root.optJSONObject("frames")?.optJSONObject("coverage")?.let { c ->
                        c.keys().asSequence().associateWith { c.optInt(it) }
                    }.orEmpty(),
                    candlesNeeded = root.optJSONObject("frames")?.optInt("needed", 189) ?: 189,
                )
            }.getOrNull()
        } ?: EMPTY

        private fun jumps(o: JSONObject) = Jumps(
            session = o.text("session")?.let(LocalDate::parse),
            count = o.optInt("count"),
            caught = o.optInt("caught"),
            top50 = o.optInt("top50"),
            kept = o.optBoolean("kept"),
            risers = o.optJSONArray("risers")?.objects()?.mapNotNull { runCatching { riser(it) }.getOrNull() }.orEmpty(),
            log30 = o.optJSONObject("log30")?.let { JumpLog(it.optInt("sessions"), it.optInt("risers"), it.optInt("caught"), it.optInt("top50")) },
            common = o.optJSONObject("common")?.optJSONArray("8")?.let(::commonRows).orEmpty(),
        )

        private fun riser(o: JSONObject): Riser {
            val named = o.optJSONArray("named")?.let { a -> (0 until a.length()).mapNotNull { Kind.of(a.optString(it)) } }.orEmpty()
            return Riser(
                symbol = o.getString("symbol"),
                market = o.optString("market", "NSE"),
                sector = o.optString("sector"),
                rise = o.getDouble("rise"),
                gap = o.number("gap"),
                vol = o.number("vol"),
                atHigh = o.optBoolean("at_high"),
                locked = o.optBoolean("locked"),
                secChg1 = o.number("sec_chg1"),
                chance = o.number("chance"),
                rank = o.number("rank")?.toInt(),
                signs = o.number("signs")?.toInt(),
                named = named.distinct().sortedBy { it.ordinal },
                deliv = o.number("deliv"),
                dealNet5 = o.number("deal_net5"),
                filings = o.number("filings")?.toInt(),
                filingsDay = o.number("filings_day")?.toInt(),
            )
        }

        /** Common rows [code, risers' middle, rest's middle, gap, "share"?] the app can say. */
        private fun commonRows(rows: JSONArray): List<Common> = rows.arrays().mapNotNull { r ->
            val code = r.optString(0)
            val risers = r.optDouble(1)
            val rest = r.optDouble(2)
            // A filing count comes as the share with one or more ("share" fifth).
            val share = r.optString(4) == "share"
            if (code in SambhavnaSigns.KNOWN && risers.isFinite() && rest.isFinite()) Common(code, risers, rest, share) else null
        }

        private fun target(o: JSONObject): Target? {
            val kind = Kind.of(o.optString("id")) ?: return null
            return Target(
                kind = kind,
                gain = o.getDouble("target"),
                sessions = o.getInt("sessions"),
                hidden = o.text("hidden"),
                check = o.optJSONObject("check")?.let(::figures),
                record = o.optJSONObject("record")?.let(::figures),
                picks = o.optJSONArray("picks")?.objects()?.map(::pick).orEmpty(),
                pool = o.optJSONObject("pool")?.let(::figures),
                top10 = o.optJSONObject("top10")?.let(::figures),
                signs = o.optJSONObject("signs")?.let { runCatching { signs(it) }.getOrNull() },
                candles = o.optJSONObject("frames")?.let { runCatching { candles(it) }.getOrNull() },
            )
        }

        /** The candles' comparison of a target; null when it has no row yet. */
        private fun candles(o: JSONObject): Candles? {
            val known = SambhavnaSigns.CANDLES + "all"
            val rows = o.optJSONArray("table")?.objects()?.mapNotNull { r ->
                val frame = r.optString("frame").takeIf { it in known } ?: return@mapNotNull null
                val status = CandleStatus.of(r.optString("status")) ?: return@mapNotNull null
                CandleRow(
                    frame = frame,
                    status = status,
                    sessions = r.optInt("sessions"),
                    needed = r.optInt("needed", 189),
                    named = if (r.has("named") && !r.isNull("named")) r.optInt("named") else null,
                    hit = r.number("hit"),
                    lost = r.number("lost"),
                    baseHit = r.number("base_hit"),
                    baseLost = r.number("base_lost"),
                )
            }.orEmpty()
            if (rows.isEmpty()) return null
            val kept = o.optJSONArray("kept")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            return Candles(kept, rows)
        }

        private fun signs(o: JSONObject): Signs {
            val base = o.optJSONArray("base")?.arrays().orEmpty()
            val added = o.optJSONArray("added")?.arrays().orEmpty()
            val known = (base + added).map(::sign)
            val common = o.optJSONObject("common")?.let { c ->
                c.keys().asSequence().mapNotNull { key -> key.toIntOrNull()?.let { it to c.getJSONArray(key) } }.sortedBy { it.first }
                    .associate { (rise, rows) -> rise to commonRows(rows) }
            }.orEmpty()
            return Signs(
                base = base.mapNotNull(::sign),
                added = added.mapNotNull(::sign),
                tried = o.optJSONArray("tried")?.let(::sign),
                common = common,
                unknown = known.count { it == null },
            )
        }

        /** [code, ">=" or "<=", value, the day it came in]; null for a code or comparison the app does not know. */
        private fun sign(a: JSONArray): Sign? {
            val code = a.optString(0)
            val atLeast = when (a.optString(1)) {
                ">=" -> true
                "<=" -> false
                else -> return null
            }
            val value = a.optDouble(2)
            if (code !in SambhavnaSigns.KNOWN || !value.isFinite()) return null
            val since = if (a.length() > 3) runCatching { LocalDate.parse(a.getString(3)) }.getOrNull() else null
            return Sign(code, atLeast, value, since)
        }

        private fun figures(o: JSONObject) = Figures(
            named = o.optInt("named"),
            hit = o.number("hit"),
            restUp = o.number("rest_up"),
            lost = o.number("lost"),
            locked = o.number("locked"),
            mean = o.number("mean"),
            evenings = o.number("evenings")?.toInt(),
            random = o.number("random"),
            pending = o.number("pending")?.toInt(),
            sessions = o.number("sessions")?.toInt(),
        )

        private fun pick(o: JSONObject): Pick {
            val past = o.getJSONObject("past")
            val why = o.optJSONArray("why")?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    val pair = a.optJSONArray(i) ?: return@mapNotNull null
                    val code = pair.optString(0)
                    val value = pair.optDouble(1)
                    if (code in REASONS && value.isFinite()) Reason(code, value) else null
                }
            }.orEmpty()
            return Pick(
                symbol = o.getString("symbol"),
                market = o.optString("market", "NSE"),
                close = o.getDouble("close"),
                chance = o.getDouble("chance"),
                pastNamed = past.getInt("named"),
                pastHit = past.getDouble("hit"),
                why = why,
            )
        }

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

        private fun JSONArray.arrays(): List<JSONArray> = (0 until length()).mapNotNull { optJSONArray(it) }

        private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

        private fun JSONObject.number(key: String): Double? = if (!has(key) || isNull(key)) null else optDouble(key).takeIf { it.isFinite() }
    }
}

/** The numbers the screen prints, from shares 0..1. */
object SambhavnaNumbers {
    /** "68%"; "—" when unknown. */
    fun pct(value: Double?): String = value?.let { String.format(Locale.US, "%.0f%%", it * 100) } ?: "—"

    /** "+7.2%" / "−3.1%"; "0.0%" when it rounds to nothing; "—" when unknown. */
    fun signed(value: Double?): String = value?.let {
        val shown = String.format(Locale.US, "%.1f", kotlin.math.abs(it) * 100)
        when {
            shown == "0.0" -> "0.0%"
            it > 0 -> "+$shown%"
            else -> "−$shown%"
        }
    } ?: "—"
}

/** When the app fetches the evening's file, and when its names are worth a notice. */
object SambhavnaSchedule {
    /** The job starts at 18:41 and takes about 40 minutes. */
    val EVENING: LocalTime = LocalTime.of(19, 30)
    const val REFRESH_MS = 3L * 60 * 60 * 1000
    const val RETRY_MS = 30L * 60 * 1000
    private val OPEN: LocalTime = LocalTime.of(9, 15)

    /**
     * Whether to fetch: with no file, with a file [REFRESH_MS] old, or on a weekday evening when the kept file
     * ([session]) is of an earlier session and the last try was [RETRY_MS] ago.
     */
    fun due(session: LocalDate?, fileAgeMs: Long, now: ZonedDateTime): Boolean {
        if (session == null || fileAgeMs >= REFRESH_MS) return true
        val today = now.toLocalDate()
        return MarketClock.isWeekday(today) && now.toLocalTime() >= EVENING && session < today && fileAgeMs >= RETRY_MS
    }

    /** Whether to tell of [book]'s names: something is named, not told before ([told]), and the next session has not opened. */
    fun notify(book: SambhavnaBook, told: LocalDate?, now: ZonedDateTime): Boolean {
        val session = book.session ?: return false
        if (book.count == 0 || (told != null && told >= session)) return false
        return now.toLocalDateTime() < nextOpen(session).atTime(OPEN)
    }

    /** The weekday after [session] (exchange holidays aside). */
    private fun nextOpen(session: LocalDate): LocalDate {
        var day = session.plusDays(1)
        while (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) day = day.plusDays(1)
        return day
    }
}
