// 🚀 उछाल शुरू's history: from each share's 5-minute bars (Yahoo, the last 60 days), one line per session with the
// previous official close, the day's high and close, and at each checkpoint after 09:15 (EarlyMove.CHECKPOINTS) the
// price, how far it had risen, how fast its volume was coming and how far under its high it stood, worked out with the
// phone's own code (EarlyMove); and the last hour's move and share of the day's volume, for the evening learning.
// learner/SambhavnaRows.kt writes the lines to intraday.csv.gz; learner/early.py keeps them and learns the morning table.
// A session whose first bar is not 09:15 (Muhurat trading, a feed's half day) is skipped, and a checkpoint with a
// missing bar before it is left blank, so no snapshot is ever taken at the wrong time.
package com.rohit.share_scan.sambhavna

import com.rohit.share_scan.EarlyMove
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

object Intraday {
    private val INDIA: ZoneId = ZoneId.of("Asia/Kolkata")
    private const val OPEN_MINUTE = 9 * 60 + 15

    /** The last hour starts at 14:30, this many minutes after the open. */
    private const val LAST_HOUR = 315

    /** One bar; [start] in epoch seconds. */
    class Bar(val start: Long, val high: Double, val low: Double, val close: Double, val volume: Double)

    val HEADER: List<String> = listOf("symbol", "market", "day", "prev_close", "high", "close", "vol50", "jumper", "lh_chg", "lh_vol") +
        EarlyMove.CHECKPOINTS.flatMap { k -> listOf("p$k", "rise$k", "pace$k", "off$k", "cand$k") }

    private fun f(v: Double?): String = if (v == null || !v.isFinite()) "" else String.format(Locale.US, "%.5g", v)

    /** Minutes after 09:15 at which [bar] starts. */
    private fun offset(bar: Bar): Int {
        val t = Instant.ofEpochSecond(bar.start).atZone(INDIA).toLocalTime()
        return t.hour * 60 + t.minute - OPEN_MINUTE
    }

    /**
     * The lines of [bars] ([barMinutes] each) for the sessions the daily chart ([days] as epoch days, with its
     * [close], [high] and [volume]) has, each after a session it also has; in [HEADER]'s order, without a line break.
     * A checkpoint the bars do not end on (10 minutes of 15-minute bars) is left blank.
     */
    fun lines(symbol: String, market: String, days: LongArray, close: DoubleArray, high: DoubleArray, volume: DoubleArray, bars: List<Bar>, barMinutes: Int = 15): List<String> {
        val index = HashMap<Long, Int>(days.size * 2)
        days.forEachIndexed { i, d -> index[d] = i }
        val out = ArrayList<String>()
        val byDay = bars.groupBy { Instant.ofEpochSecond(it.start).atZone(INDIA).toLocalDate().toEpochDay() }
        for ((day, all) in byDay.toSortedMap()) {
            val t = index[day] ?: continue
            if (t < 1) continue
            val session = all.sortedBy { it.start }
            if (offset(session.first()) != 0) continue
            val prev = close[t - 1]
            val vol50 = EarlyMove.vol50(volume, t - 1)
            val spikes = EarlyMove.spikes60(close, high, t - 1)
            val cells = ArrayList<String>()
            cells += listOf(symbol, market, day.toString(), f(prev), f(high[t]), f(close[t]), f(vol50), if (spikes > 0) "1" else "0")
            val beforeLast = session.firstOrNull { offset(it) == LAST_HOUR - barMinutes }
            val total = session.sumOf { it.volume }
            val late = session.filter { offset(it) >= LAST_HOUR }
            cells += f(beforeLast?.let { close[t] / it.close - 1.0 })
            cells += f(if (late.isNotEmpty() && total > 0.0) late.sumOf { it.volume } / total else null)
            for (k in EarlyMove.CHECKPOINTS) {
                val sofar = session.filter { offset(it) <= k - barMinutes }
                val whole = k % barMinutes == 0 && sofar.size == k / barMinutes && sofar.map(::offset) == (0 until k step barMinutes).toList()
                val inputs = if (whole) {
                    EarlyMove.inputs(prev, sofar.last().close, sofar.maxOf { it.high }, sofar.minOf { it.low }, sofar.sumOf { it.volume }, vol50, spikes)
                } else {
                    null
                }
                if (inputs == null) {
                    cells += listOf("", "", "", "", "")
                } else {
                    cells += listOf(f(sofar.last().close), f(inputs.rise), f(inputs.pace), f(inputs.offHigh), if (inputs.candidate) "1" else "0")
                }
            }
            out += cells.joinToString(",")
        }
        return out
    }

    /** Yahoo's chart answer as bars, skipping any with a missing or broken number. */
    fun parse(body: String): List<Bar> {
        val result = JSONObject(body).getJSONObject("chart").optJSONArray("result")?.optJSONObject(0) ?: return emptyList()
        val stamps = result.optJSONArray("timestamp") ?: return emptyList()
        val quote = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0) ?: return emptyList()
        val h = quote.optJSONArray("high") ?: return emptyList()
        val l = quote.optJSONArray("low") ?: return emptyList()
        val c = quote.optJSONArray("close") ?: return emptyList()
        val v = quote.optJSONArray("volume") ?: return emptyList()
        val out = ArrayList<Bar>()
        for (i in 0 until minOf(stamps.length(), h.length(), l.length(), c.length(), v.length())) {
            if (h.isNull(i) || l.isNull(i) || c.isNull(i) || v.isNull(i)) continue
            val hi = h.optDouble(i)
            val lo = l.optDouble(i)
            val cl = c.optDouble(i)
            val vo = v.optDouble(i)
            if (!hi.isFinite() || !lo.isFinite() || !cl.isFinite() || !vo.isFinite() || cl <= 0 || lo <= 0 || vo < 0) continue
            out += Bar(stamps.optLong(i), maxOf(hi, lo, cl), minOf(hi, lo, cl), cl, vo)
        }
        return out
    }
}
