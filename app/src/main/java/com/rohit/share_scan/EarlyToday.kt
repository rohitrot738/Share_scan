package com.rohit.share_scan

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

/**
 * 🚀 उछाल शुरू on the phone: after each scan between [START] and [END] on a weekday, every share of the scan still
 * trading today that is 2–8% up ([EarlyMove.Inputs.candidate]) is looked up in the evening's morning table
 * ([EarlyBook]) at the latest checkpoint reached, and listed for the 🚀 tab. A share whose cell alerts is told of once
 * that day, and only when the table's check passed and the table is fresh. Kept in a small file between scans
 * (ScanEngine). Free of Android types so it can be unit tested.
 */
class EarlyToday(
    /** The day of the list; null before the first scan in the window. */
    val date: LocalDate?,
    /** "10:07": when the scan behind [items] ended. */
    val time: String?,
    /** Alerting cells first, then the likeliest. */
    val items: List<Item>,
    /** Shares told of on [date]. */
    val told: Set<String>,
) {
    data class Item(
        val symbol: String,
        /** The checkpoint, minutes after 09:15. */
        val k: Int,
        val rise: Double,
        val pace: Double,
        val offHigh: Double,
        val jumper: Boolean,
        /** Its cell alerts; false without a cell. */
        val alert: Boolean,
        /** The cell's past candidates (0 without a cell), the share that reached 8%, and the mean result. */
        val n: Int,
        val hit: Double,
        val mean: Double,
    )

    fun encode(): String = JSONObject()
        .put("date", date?.toString())
        .put("time", time)
        .put("told", JSONArray(told.sorted()))
        .put("items", JSONArray(items.map { i ->
            JSONObject().put("s", i.symbol).put("k", i.k).put("r", i.rise).put("p", i.pace).put("o", i.offHigh)
                .put("j", i.jumper).put("a", i.alert).put("n", i.n).put("h", i.hit).put("m", i.mean)
        }))
        .toString()

    companion object {
        val EMPTY = EarlyToday(null, null, emptyList(), emptySet())
        val START: LocalTime = LocalTime.of(9, 20)
        val END: LocalTime = LocalTime.of(12, 45)
        private val OPEN: LocalTime = LocalTime.of(9, 15)

        /**
         * [previous] after a scan whose [results] ended at [now], and the items to tell of now. Outside the window, on
         * a weekend or without a table the list stays as it was and nothing is told.
         */
        fun scan(previous: EarlyToday, results: List<ScanResult>, book: EarlyBook?, now: ZonedDateTime): Pair<EarlyToday, List<Item>> {
            val day = now.toLocalDate()
            val time = now.toLocalTime()
            val weekend = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY
            if (book == null || weekend || time < START || time > END) return previous to emptyList()
            val k = EarlyMove.checkpoint(Duration.between(OPEN, time).toMinutes().toDouble()) ?: return previous to emptyList()
            val items = results.mapNotNull { r ->
                val inputs = r.early?.takeIf { r.live && it.candidate } ?: return@mapNotNull null
                val cell = book.cell(k, inputs)
                Item(r.symbol, k, inputs.rise, inputs.pace, inputs.offHigh, inputs.jumper, cell?.alert == true, cell?.n ?: 0, cell?.hit ?: 0.0, cell?.mean ?: 0.0)
            }.sortedWith(compareByDescending<Item> { it.alert }.thenByDescending { it.hit }.thenByDescending { it.rise })
            val told = if (previous.date == day) previous.told else emptySet()
            val tell = if (book.passes && book.fresh(day)) items.filter { it.alert && it.symbol !in told } else emptyList()
            val clock = String.format(Locale.US, "%02d:%02d", time.hour, time.minute)
            return EarlyToday(day, clock, items, told + tell.map { it.symbol }) to tell
        }

        fun decode(text: String?): EarlyToday = text?.let { raw ->
            runCatching {
                val o = JSONObject(raw)
                val told = o.optJSONArray("told")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()
                val items = o.optJSONArray("items")?.let { a ->
                    (0 until a.length()).map { i ->
                        val x = a.getJSONObject(i)
                        Item(x.getString("s"), x.getInt("k"), x.getDouble("r"), x.optDouble("p"), x.getDouble("o"), x.optBoolean("j"),
                            x.optBoolean("a"), x.optInt("n"), x.optDouble("h", 0.0), x.optDouble("m", 0.0))
                    }
                }.orEmpty()
                EarlyToday(o.optString("date").takeIf { it.isNotEmpty() && it != "null" }?.let(LocalDate::parse), o.optString("time").takeIf { it.isNotEmpty() && it != "null" }, items, told)
            }.getOrNull()
        } ?: EMPTY
    }
}
