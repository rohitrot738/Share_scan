// The rows behind 🎯 संभावना (.github/workflows/sambhavna.yml). For every share the app scans it reads five years of
// daily candles and writes one row per close, the latest included: the app's own score and setup conditions at that
// close (compiled with the app's scoring code, as the app would have shown them), some raw numbers of the candles
// before it, and what the price did after it (next day, 5, 20 and 125 sessions; blank where those sessions have not
// come yet). learner/sambhavna.py learns from the rows and names the evening's shares. Only closes of shares that
// trade enough (the app's own floor, MIN_TURNOVER_CR) are written: thinly traded ones are never named. Each row also
// names the share's industry (data/sectors.json), for the industry numbers the learner works out.
//
// Given a third file name, it also reads the last 60 days of 5-minute bars of each share whose latest close was
// written and writes their snapshots there (learner/Intraday.kt), for 🚀 उछाल शुरू (learner/early.py). Given a fourth,
// it also reads the same shares' last 5 days of 1-minute bars and last 730 days of hourly ones, and writes there every
// intraday candle's measures at each session's close (learner/Frames.kt), which learner/frames.py keeps. Each row
// carries the weekly candle's measures itself (w1_...), from the daily chart.
//
//     kotlinc ... -d out && java -cp out:... com.rohit.share_scan.sambhavna.SambhavnaRowsKt rows.csv.gz 40 [intraday.csv.gz [frames.csv.gz]]
package com.rohit.share_scan.sambhavna

import com.rohit.share_scan.BreakoutSignals
import com.rohit.share_scan.Listing
import com.rohit.share_scan.Market
import com.rohit.share_scan.MarketClock
import com.rohit.share_scan.NseScanner
import com.rohit.share_scan.SectorBook
import com.rohit.share_scan.SetupCondition
import com.rohit.share_scan.TradePlan
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

private const val NSE_CSV = "https://archives.nseindia.com/content/equities/EQUITY_L.csv"
private val SME_CSVS = listOf(
    "https://nsearchives.nseindia.com/emerge/corporates/content/SME_EQUITY_L.csv",
    "https://archives.nseindia.com/emerge/corporates/content/SME_EQUITY_L.csv",
)
private const val BSE_BHAVCOPY = "https://www.bseindia.com/download/BhavCopy/Equity/BhavCopy_BSE_CM_0_0_0_%s_F_0000.CSV"
private const val BROWSER = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0 Mobile Safari/537.36"
private const val APP_AGENT = "ShareScan/1.0 (Android)"
private val INDIA: ZoneId = ZoneId.of("Asia/Kolkata")
private const val WINDOW = 125
private const val THREADS = 6
private const val FIRST_CHARTS = 150

/** The app's own floor (median turnover a session, in crore): below it a share is never named. */
private const val MIN_TURNOVER_CR = 0.5

private fun log(message: String) = println("${LocalDate.now(INDIA)} ${java.time.LocalTime.now(INDIA).withNano(0)} $message")

private fun get(url: String, referer: String? = null, timeoutMs: Int = 30_000, agent: String = BROWSER): Pair<Int, String> {
    val c = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        setRequestProperty("User-Agent", agent)
        setRequestProperty("Accept", if (agent == BROWSER) "*/*" else "application/json,text/plain,*/*")
        referer?.let { setRequestProperty("Referer", it) }
    }
    return try {
        val status = c.responseCode
        status to if (status in 200..299) c.inputStream.bufferedReader().use { it.readText() } else ""
    } catch (e: Exception) {
        -1 to ""
    } finally {
        c.disconnect()
    }
}

private fun listings(today: LocalDate): List<Listing> {
    val main = NseScanner.parseListings(get(NSE_CSV).second, Market.NSE)
    check(main.size >= 1000) { "NSE equity list unavailable (${main.size} rows)" }
    val sme = SME_CSVS.asSequence().map { NseScanner.parseListings(get(it).second, Market.NSE_SME) }.firstOrNull { it.isNotEmpty() }.orEmpty()
    val format = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)
    val bse = (0L until 8L).asSequence()
        .map { NseScanner.parseBseBhavcopy(get(BSE_BHAVCOPY.format(today.minusDays(it).format(format)), "https://www.bseindia.com/", 60_000).second) }
        .firstOrNull { it.size >= 500 }.orEmpty()
    log("lists: nse ${main.size}, sme ${sme.size}, bse ${bse.size}")
    return NseScanner.combine(main, sme, bse)
}

private class Chart(
    /** The Yahoo ticker the chart came from: the intraday bars are asked of the same one. */
    val ticker: String,
    val days: LongArray,
    val open: DoubleArray,
    val close: DoubleArray,
    val high: DoubleArray,
    val low: DoubleArray,
    val volume: DoubleArray,
)

private val statuses = ConcurrentHashMap<Int, AtomicInteger>()

private fun answers() = statuses.entries.sortedBy { it.key }.joinToString { "${it.key}×${it.value.get()}" }

private fun chart(listing: Listing): Chart? {
    for (ticker in NseScanner.yahooTickers(listing)) {
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$ticker?range=5y&interval=1d"
        var body = ""
        // Five tries: the minute and hour bars of the shares before ask Yahoo too, and a 429 on the daily chart
        // would leave the share out of the learning altogether.
        for (attempt in 1..5) {
            val (status, text) = get(url, agent = APP_AGENT)
            statuses.computeIfAbsent(status) { AtomicInteger() }.incrementAndGet()
            if (status == 200) {
                body = text
                break
            }
            if (status == 404) break
            Thread.sleep(if (status == 429) 5_000L * attempt else 2_000L)
        }
        if (body.isEmpty()) continue
        val parsed = runCatching { parse(ticker, body) }.getOrNull()
        if (parsed != null && parsed.close.size > WINDOW + 5) return parsed
    }
    return null
}

private fun parse(ticker: String, body: String): Chart? {
    val result = JSONObject(body).getJSONObject("chart").optJSONArray("result")?.optJSONObject(0) ?: return null
    val stamps = result.optJSONArray("timestamp") ?: return null
    val quote = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0) ?: return null
    val o = quote.optJSONArray("open") ?: return null
    val c = quote.optJSONArray("close") ?: return null
    val h = quote.optJSONArray("high") ?: return null
    val l = quote.optJSONArray("low") ?: return null
    val v = quote.optJSONArray("volume") ?: return null
    val days = ArrayList<Long>()
    val open = ArrayList<Double>()
    val close = ArrayList<Double>()
    val high = ArrayList<Double>()
    val low = ArrayList<Double>()
    val volume = ArrayList<Double>()
    for (i in 0 until minOf(stamps.length(), o.length(), c.length(), h.length(), l.length(), v.length())) {
        if (o.isNull(i) || c.isNull(i) || h.isNull(i) || l.isNull(i) || v.isNull(i)) continue
        val op = o.optDouble(i)
        val cl = c.optDouble(i)
        val hi = h.optDouble(i)
        val lo = l.optDouble(i)
        val vo = v.optDouble(i)
        if (!op.isFinite() || !cl.isFinite() || !hi.isFinite() || !lo.isFinite() || !vo.isFinite() || op <= 0 || cl <= 0 || hi <= 0 || lo <= 0 || vo < 0) continue
        val day = MarketClock.dayOf(stamps.optLong(i)).toEpochDay()
        if (days.isNotEmpty() && day <= days.last()) continue
        days += day
        open += op
        close += cl
        high += maxOf(hi, lo, cl, op)
        low += minOf(hi, lo, cl, op)
        volume += vo
    }
    return Chart(ticker, days.toLongArray(), open.toDoubleArray(), close.toDoubleArray(), high.toDoubleArray(), low.toDoubleArray(), volume.toDoubleArray())
}

/** The blue's band: the closes before a close count as one quiet stretch while they keep within this share of it. */
private const val BLUE_BAND = 0.15
private const val BLUE_MAX = 250

private val HEADER = listOf(
    "symbol", "market", "sector", "day",
    // The app's own numbers at the close.
    "score", "prev_score", "rvol", "chg1", "chg5", "chg20", "from_high", "day_pos", "calm", "quiet_vol", "turnover_cr", "mask",
    "atr_pct", "vs_sma20", "vs_sma50", "rsi", "macd_gap", "macd_age", "vs_high20", "vs_low10",
    "f_swing", "f_high_gap", "f_proximity", "f_base_width", "f_narrow", "f_calmed", "f_tightness", "f_position", "f_breakout",
    "f_above20", "f_slope20", "f_above50", "f_stacked", "f_trend",
    // Raw numbers of the candles up to the close.
    "log_price", "gap", "body", "upper_wick", "range", "chg60", "chg120", "vol5_50", "vol1_50", "spikes60", "max_up20",
    "since_spike", "up_streak", "high_close_20",
    // The blue: the stretch before the close (sessions in a 15% band, the 20 and 60 sessions' span, their volume, where
    // the close sits), which 🔴 उछाल से पहले learns from.
    "blue_days", "blue_w20", "blue_w60", "blue_vol", "blue_pos",
    // The weekly candle (five sessions to the close): trend, span, vol, pos, last (learner/Frames.kt).
    "w1_trend", "w1_span", "w1_vol", "w1_pos", "w1_last",
    // What came after: next day (from the close, and open to high/close), and the best high and the close later on.
    "n_open1", "n_high1", "n_low1", "n_close1", "n_o2h1", "n_o2c1",
    "n_high5", "n_spike5", "n_close5", "n_high20", "n_close20", "n_high125", "n_close125",
    // And the lowest low later on, for the falls (गिरावट).
    "n_low5", "n_low20",
)

private fun f(v: Double?): String = when {
    v == null || !v.isFinite() -> ""
    else -> String.format(Locale.US, "%.5g", v)
}

/** One row per past close of [chart], as CSV lines; and whether the latest close is among them. */
private fun rows(listing: Listing, sector: String, chart: Chart): Pair<String, Boolean> {
    val n = chart.close.size
    val close = chart.close.toList()
    val high = chart.high.toList()
    val low = chart.low.toList()
    val volume = chart.volume.toList()
    val out = StringBuilder()
    var previous: Double? = null
    var latest = false
    for (t in WINDOW - 1 until n) {
        val from = t - (WINDOW - 1)
        val s = BreakoutSignals.analyse(close.subList(from, t + 1), high.subList(from, t + 1), low.subList(from, t + 1), volume.subList(from, t + 1))
        val before = previous
        previous = s?.score
        if (s == null || s.medianTurnoverCr < MIN_TURNOVER_CR) continue
        val st = s.structure
        val plan = TradePlan.of(s.price, st)
        val mask = SetupCondition.mask(s, plan, before)
        val fa = s.factors
        val c = chart.close
        val price = c[t]
        fun chg(k: Int) = if (t - k >= 0) c[t] / c[t - k] - 1.0 else Double.NaN
        fun volAvg(k: Int): Double {
            var sum = 0.0
            var m = 0
            for (i in max(0, t - k + 1)..t) { sum += chart.volume[i]; m++ }
            return if (m > 0) sum / m else Double.NaN
        }
        var spikes60 = 0
        var maxUp20 = 0.0
        var sinceSpike = 999
        for (i in max(1, t - 59)..t) {
            val up = chart.high[i] / c[i - 1] - 1.0
            if (up >= 0.08) {
                spikes60++
                sinceSpike = min(sinceSpike, t - i)
            }
            if (i > t - 20) maxUp20 = max(maxUp20, c[i] / c[i - 1] - 1.0)
        }
        var streak = 0
        var i = t
        while (i >= 1 && c[i] > c[i - 1]) { streak++; i-- }
        var hi20 = 0.0
        for (k in max(0, t - 19)..t) hi20 = max(hi20, chart.high[k])
        val v50 = volAvg(50)
        // The blue: how long the closes before kept within a BLUE_BAND band around this one, and the spans behind it.
        fun span(k: Int): Double {
            var hi = 0.0
            var lo = Double.MAX_VALUE
            for (d in max(0, t - k + 1)..t) {
                hi = max(hi, chart.high[d])
                lo = min(lo, chart.low[d])
            }
            return (hi - lo) / price
        }
        var bandHi = price
        var bandLo = price
        var blueDays = 0
        var back = t - 1
        while (back >= 0 && blueDays < BLUE_MAX) {
            bandHi = max(bandHi, c[back])
            bandLo = min(bandLo, c[back])
            if ((bandHi - bandLo) / price > BLUE_BAND) break
            blueDays++
            back--
        }
        var lo20 = Double.MAX_VALUE
        for (k in max(0, t - 19)..t) lo20 = min(lo20, chart.low[k])
        val bluePos = if (hi20 > lo20) (price - lo20) / (hi20 - lo20) else Double.NaN
        val week = Frames.weekly(chart.high, chart.low, c, chart.volume, t)
        fun ahead(k: Int, pick: (Int) -> Double): Double = if (t + k < n) pick(t + k) else Double.NaN
        fun bestHigh(k: Int): Double {
            if (t + k >= n) return Double.NaN
            var best = 0.0
            for (d in t + 1..t + k) best = max(best, chart.high[d])
            return best / price - 1.0
        }
        fun worstLow(k: Int): Double {
            if (t + k >= n) return Double.NaN
            var worst = Double.MAX_VALUE
            for (d in t + 1..t + k) worst = min(worst, chart.low[d])
            return worst / price - 1.0
        }
        fun bestSpike(k: Int): Double {
            if (t + k >= n) return Double.NaN
            var best = -1.0
            for (d in t + 1..t + k) best = max(best, chart.high[d] / c[d - 1] - 1.0)
            return best
        }
        val values = listOf(
            listing.symbol, listing.market.name, sector.replace(',', ' '), chart.days[t].toString(),
            f(s.score), f(before), f(s.rvol), f(s.change1d), f(s.change5d), f(s.change20), f(s.fromHighPct), f(s.dayPosition),
            f(s.calm), f(s.quietVolume), f(s.medianTurnoverCr), mask.toString(),
            f(st.atr14 / price * 100), f(price / st.sma20 - 1), f(st.sma50?.let { price / it - 1 }), f(st.rsi14),
            f(if (st.macd != null && st.macdSignal != null) (st.macd!! - st.macdSignal!!) / price * 100 else null), f(st.macdCrossAge?.toDouble()),
            f(price / st.high20 - 1), f(price / st.low10 - 1),
            f(fa?.swingPct), f(fa?.highGap), f(fa?.proximity), f(fa?.baseWidthPct), f(fa?.narrow), f(fa?.calmed), f(fa?.tightness),
            f(fa?.position), f(fa?.breakoutRaw), f(fa?.above20), f(fa?.slope20), f(fa?.above50), f(fa?.stacked), f(fa?.trendRaw),
            f(ln(price)), f(chart.open[t] / c[t - 1] - 1), f(c[t] / chart.open[t] - 1), f((chart.high[t] - max(chart.open[t], c[t])) / price),
            f((chart.high[t] - chart.low[t]) / price), f(chg(60)), f(chg(120)), f(volAvg(5) / v50), f(chart.volume[t] / v50),
            spikes60.toString(), f(maxUp20), sinceSpike.toString(), streak.toString(), f(price / hi20 - 1),
            blueDays.toString(), f(span(20)), f(span(60)), f(volAvg(20) / v50), f(bluePos),
            f(week[0]), f(week[1]), f(week[2]), f(week[3]), f(week[4]),
            f(ahead(1) { chart.open[it] / price - 1 }), f(ahead(1) { chart.high[it] / price - 1 }), f(ahead(1) { chart.low[it] / price - 1 }),
            f(ahead(1) { c[it] / price - 1 }), f(ahead(1) { chart.high[it] / chart.open[it] - 1 }), f(ahead(1) { c[it] / chart.open[it] - 1 }),
            f(bestHigh(5)), f(bestSpike(5)), f(ahead(5) { c[it] / price - 1 }),
            f(bestHigh(20)), f(ahead(20) { c[it] / price - 1 }), f(bestHigh(125)), f(ahead(125) { c[it] / price - 1 }),
            f(worstLow(5)), f(worstLow(20)),
        )
        out.append(values.joinToString(",")).append('\n')
        if (t == n - 1) latest = true
    }
    return out.toString() to latest
}

/** [chart]'s share's intraday bars of [interval] over [range]; none when they do not load. */
private fun bars(chart: Chart, range: String, interval: String): List<Intraday.Bar> {
    val url = "https://query1.finance.yahoo.com/v8/finance/chart/${chart.ticker}?range=$range&interval=$interval"
    for (attempt in 1..3) {
        val (status, text) = get(url, agent = APP_AGENT)
        statuses.computeIfAbsent(status) { AtomicInteger() }.incrementAndGet()
        if (status == 200) return runCatching { Intraday.parse(text) }.getOrDefault(emptyList())
        if (status == 404) break
        Thread.sleep(if (status == 429) 5_000L * attempt else 2_000L)
    }
    return emptyList()
}

/** The snapshot lines of [chart]'s share from its 5-minute bars [m5]. */
private fun intraday(listing: Listing, chart: Chart, m5: List<Intraday.Bar>): List<String> =
    Intraday.lines(listing.symbol, listing.market.name, chart.days, chart.close, chart.high, chart.volume, m5, barMinutes = 5)

fun main(args: Array<String>) {
    val file = File(args.getOrElse(0) { "rows.csv.gz" })
    val minutes = args.getOrNull(1)?.toDoubleOrNull() ?: 100.0
    val deadline = System.currentTimeMillis() + (minutes * 60_000).toLong()
    val intradayFile = args.getOrNull(2)?.let(::File)
    val framesFile = args.getOrNull(3)?.let(::File)
    val sectors = SectorBook.parse(runCatching { File("data/sectors.json").readText() }.getOrNull())
    log("industries: ${sectors.size} shares known")
    val stocks = listings(LocalDate.now(INDIA))
    val writer = OutputStreamWriter(GZIPOutputStream(file.outputStream().buffered()), Charsets.UTF_8)
    writer.write(HEADER.joinToString(",") + "\n")
    val intradayWriter = intradayFile?.let { OutputStreamWriter(GZIPOutputStream(it.outputStream().buffered()), Charsets.UTF_8) }
    intradayWriter?.write(Intraday.HEADER.joinToString(",") + "\n")
    val framesWriter = framesFile?.let { OutputStreamWriter(GZIPOutputStream(it.outputStream().buffered()), Charsets.UTF_8) }
    framesWriter?.write(Frames.HEADER.joinToString(",") + "\n")
    val frameLines = AtomicInteger()
    val sessions = AtomicInteger()
    val done = AtomicInteger()
    val charted = AtomicInteger()
    val lines = AtomicInteger()
    val failed = AtomicBoolean()
    val blocked = AtomicBoolean()
    val pool = Executors.newFixedThreadPool(THREADS)
    for (listing in stocks) {
        pool.execute {
            if (System.currentTimeMillis() > deadline || blocked.get()) return@execute
            val chart = runCatching { chart(listing) }.getOrNull()
            if (chart != null) {
                charted.incrementAndGet()
                val (text, latest) = runCatching { rows(listing, sectors.of(listing.isin), chart) }.onFailure { e ->
                    if (failed.compareAndSet(false, true)) log("rows of ${listing.symbol} failed: ${e.stackTraceToString().take(1500)}")
                }.getOrDefault("" to false)
                if (text.isNotEmpty()) synchronized(writer) {
                    writer.write(text)
                    lines.addAndGet(text.count { it == '\n' })
                }
                if (intradayWriter != null && latest && System.currentTimeMillis() < deadline) {
                    val m5 = bars(chart, "60d", "5m")
                    val snapshots = runCatching { intraday(listing, chart, m5) }.onFailure { e ->
                        if (failed.compareAndSet(false, true)) log("5-minute bars of ${listing.symbol} failed: ${e.stackTraceToString().take(1500)}")
                    }.getOrDefault(emptyList())
                    if (snapshots.isNotEmpty()) synchronized(intradayWriter) {
                        snapshots.forEach { intradayWriter.write(it + "\n") }
                        sessions.addAndGet(snapshots.size)
                    }
                    if (framesWriter != null) {
                        val frames = runCatching {
                            Frames.lines(listing.symbol, listing.market.name, chart.days, bars(chart, "5d", "1m"), m5, bars(chart, "730d", "60m"))
                        }.onFailure { e ->
                            if (failed.compareAndSet(false, true)) log("candles of ${listing.symbol} failed: ${e.stackTraceToString().take(1500)}")
                        }.getOrDefault(emptyList())
                        if (frames.isNotEmpty()) synchronized(framesWriter) {
                            frames.forEach { framesWriter.write(it + "\n") }
                            frameLines.addAndGet(frames.size)
                        }
                    }
                }
            }
            val count = done.incrementAndGet()
            if (count == FIRST_CHARTS && charted.get() == 0) {
                blocked.set(true)
                log("no chart in the first $count stocks; Yahoo answered ${answers()}")
            }
            if (count % 250 == 0) log("charts $count/${stocks.size}: charted ${charted.get()}, rows ${lines.get()}; Yahoo ${answers()}")
        }
    }
    pool.shutdown()
    pool.awaitTermination(minutes.toLong() + 5, TimeUnit.MINUTES)
    writer.close()
    intradayWriter?.close()
    framesWriter?.close()
    log("charted ${charted.get()} of ${stocks.size}, rows ${lines.get()}, 5-minute sessions ${sessions.get()}, candle lines ${frameLines.get()}; Yahoo ${answers()}")
    check(charted.get() >= 500) { "too few stocks charted (${charted.get()})" }
}
