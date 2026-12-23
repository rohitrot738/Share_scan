package com.rohit.share_scan

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * 🎯 संभावना's 🚀 उछाल शुरू table ("early" in the evening's file, learner/early.py): for shares already 2–8% up at a
 * checkpoint after 09:15, cells by checkpoint, rise, pace, distance from the day's high and recent jumps, each with
 * how its past candidates went on that day. Only cells with 40 candidates or more are listed, finest level first, so
 * the finest listed cell is the one the learner used. The band edges come with the table, and [EarlyMove.band] bands
 * by them as the learner did. The phone notifies only when the table's check on its latest third [passes], and never
 * from a table older than [STALE_DAYS]. Free of Android types so it can be unit tested.
 */
class EarlyBook(
    /** The latest session the table learned from. */
    val to: LocalDate?,
    val sessions: Int,
    private val rise: List<Double>,
    private val pace: List<Double>,
    private val off: List<Double>,
    /** Every candidate's figures together: how often a share 2–8% up went on to 8%. */
    val base: Base?,
    val check: Check?,
    private val cells: Map<String, Cell>,
    /** How each checkpoint of the morning did, earliest first; empty in a table from before 23 Dec 2026. */
    val times: List<Time> = emptyList(),
) {
    /**
     * Checkpoint [k] minutes after 09:15: its [n] past candidates and the share of them that reached 8% ([hit]), and the
     * check's [alerts] raised at it with the share of those that reached ([alertHit]).
     */
    data class Time(val k: Int, val n: Int, val hit: Double?, val mean: Double?, val alerts: Int, val alertHit: Double?)

    data class Base(val n: Int, val hit: Double, val mean: Double?)

    data class Check(val alerts: Int, val hit: Double?, val mean: Double?, val lost: Double?, val sessions: Int, val passes: Boolean)

    /** A cell: [n] past candidates, the share that reached 8% ([hit]), the mean result from the checkpoint's price. */
    data class Cell(val k: Int, val level: Int, val bands: List<Int>, val n: Int, val hit: Double, val mean: Double, val lost: Double, val alert: Boolean)

    val passes: Boolean get() = check?.passes == true

    /** Whether the table is recent enough to act on [today]. */
    fun fresh(today: LocalDate): Boolean = to != null && !today.isAfter(to.plusDays(STALE_DAYS))

    /** The finest listed cell of a candidate at checkpoint [k]; null for a share that is not one, or with none. */
    fun cell(k: Int, inputs: EarlyMove.Inputs): Cell? {
        if (!inputs.candidate) return null
        val bands = listOf(
            EarlyMove.band(inputs.rise, rise),
            EarlyMove.band(inputs.pace, pace),
            EarlyMove.band(inputs.offHigh, off),
            if (inputs.jumper) 1 else 0,
        )
        for (level in 0 until LEVELS) cells[key(level, k, bands.take(LEVELS - level))]?.let { return it }
        return null
    }

    companion object {
        const val STALE_DAYS = 4L

        /** Cell levels: all four bands, then without the jump, without the distance from the high, rise alone. */
        private const val LEVELS = 4

        private fun key(level: Int, k: Int, bands: List<Int>) = "$level|$k|" + bands.joinToString("|")

        fun parse(o: JSONObject?): EarlyBook? = o?.let {
            runCatching {
                if (it.optInt("version") != 1) return null
                val bands = it.getJSONObject("bands")
                val cells = it.optJSONArray("cells")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::cell) } }.orEmpty()
                EarlyBook(
                    to = it.optString("to").takeIf { s -> s.isNotEmpty() }?.let(LocalDate::parse),
                    sessions = it.optInt("sessions"),
                    rise = bands.getJSONArray("rise").doubles(),
                    pace = bands.getJSONArray("pace").doubles(),
                    off = bands.getJSONArray("off").doubles(),
                    base = it.optJSONObject("base")?.let { b -> Base(b.getInt("n"), b.getDouble("hit"), b.number("mean")) },
                    check = it.optJSONObject("check")?.let { c ->
                        Check(c.optInt("alerts"), c.number("hit"), c.number("mean"), c.number("lost"), c.optInt("sessions"), c.optBoolean("passes"))
                    },
                    cells = cells.associateBy { c -> key(c.level, c.k, c.bands) },
                    times = it.optJSONArray("times")?.let { a ->
                        (0 until a.length()).mapNotNull { i ->
                            a.optJSONObject(i)?.takeIf { t -> t.has("k") }?.let { t ->
                                Time(t.getInt("k"), t.optInt("n"), t.number("hit"), t.number("mean"), t.optInt("alerts"), t.number("alert_hit"))
                            }
                        }
                    }.orEmpty(),
                )
            }.getOrNull()
        }

        private fun cell(o: JSONObject): Cell? {
            val key = o.optJSONArray("key") ?: return null
            val level = o.optInt("level", -1)
            if (level !in 0 until LEVELS || key.length() != LEVELS - level) return null
            return Cell(
                k = o.getInt("k"),
                level = level,
                bands = (0 until key.length()).map { key.getInt(it) },
                n = o.getInt("n"),
                hit = o.getDouble("hit"),
                mean = o.getDouble("mean"),
                lost = o.optDouble("lost", 0.0),
                alert = o.optBoolean("alert"),
            )
        }

        private fun JSONArray.doubles(): List<Double> = (0 until length()).map { getDouble(it) }

        private fun JSONObject.number(key: String): Double? = if (!has(key) || isNull(key)) null else optDouble(key).takeIf { it.isFinite() }
    }
}
