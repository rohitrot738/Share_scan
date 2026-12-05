package com.rohit.share_scan

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * The Order Block screen's data: the F&O shares ([FnoRepository]) of the kept scan (for their ATR14), each share's
 * opening read once per session ([IntradayRepository.day]), then a spark round per refresh
 * ([IntradayRepository.quotes]) merged in ([OrderBlockMerge]) and ranked ([OrderBlockBoard]). Only called while the
 * screen is started; every request goes through [IntradayRepository]'s paced, 429-aware gate.
 */
class OrderBlockFeed(context: Context) {
    sealed interface State {
        /** No kept scan (or none of its shares is in F&O): the boards need a scan's ATRs. */
        data object NoScan : State

        /** [read] of [total] F&O shares have their opening read; [stocks] by symbol, for the chart. */
        data class Ready(
            val board: OrderBlockBoard.Board,
            val asOf: Long,
            val total: Int,
            val read: Int,
            val stocks: Map<String, ScanResult>,
        ) : State
    }

    private val app = context.applicationContext
    private var stocks: Map<String, ScanResult> = emptyMap()
    private val openings = ConcurrentHashMap<String, OrderBlockMerge.Opening>()
    private val ranges = HashMap<String, OrderBlockMerge.DayRange>()
    private val quotes = HashMap<String, LiveQuote>()
    private var loadedOn: LocalDate? = null

    /** Loads so far, so each one probes another share read on an earlier session ([OrderBlockMerge.reads]). */
    private var round = 0

    /** One read at a time: two screens can overlap for a moment (a double tap on the chip), and they share this feed. */
    private val lock = Mutex()

    /**
     * The shares and their opening reads, reporting progress: those never read, and in market hours those read on an
     * earlier session, one first and the rest only once it comes back from today ([OrderBlockMerge.reads]).
     */
    suspend fun load(progress: suspend (done: Int, total: Int) -> Unit): State = lock.withLock {
        withContext(Dispatchers.IO) {
            val scan = ScanEngine.loaded(app) ?: return@withContext State.NoScan
            val fno = FnoRepository.symbols(app)
            stocks = scan.output.results.filter { it.market == Market.NSE && it.symbol in fno }.associateBy { it.symbol }
            if (stocks.isEmpty()) return@withContext State.NoScan
            val today = MarketClock.now().toLocalDate()
            if (loadedOn != today) {
                openings.clear()
                ranges.clear()
                quotes.clear()
                loadedOn = today
            }
            val open = MarketClock.isOpen(MarketClock.now())
            val reads = OrderBlockMerge.reads(stocks.keys.toList(), openings, today, open, round++)
            var done = stocks.size - reads.unread.size - reads.rest.size - (if (reads.probe != null) 1 else 0)
            progress(done, stocks.size)
            val lanes = Semaphore(LANES)
            suspend fun read(symbols: List<String>) = coroutineScope {
                symbols.mapNotNull { stocks[it] }.map { stock ->
                    async {
                        lanes.withPermit {
                            IntradayRepository.day(stock)?.let { session -> openingOf(session)?.let { openings[stock.symbol] = it } }
                        }
                        progress(synchronized(this@OrderBlockFeed) { ++done }, stocks.size)
                    }
                }.awaitAll()
            }
            read(reads.unread + listOfNotNull(reads.probe))
            if (reads.probe != null && openings[reads.probe]?.date == today) {
                read(reads.rest)
            } else if (reads.rest.isNotEmpty()) {
                done += reads.rest.size
                progress(done, stocks.size)
            }
            rank()
        }
    }

    /** True when the market is open and an opening read is from an earlier session (the screen was open at 9:15). */
    fun needsReading(): Boolean {
        val now = MarketClock.now()
        val open = MarketClock.isOpen(now)
        return openings.values.any { OrderBlockMerge.stale(it, now.toLocalDate(), open) }
    }

    /** One spark round for every share with an opening read, then the boards. */
    suspend fun refresh(): State = lock.withLock {
        withContext(Dispatchers.IO) {
            if (stocks.isEmpty()) return@withContext State.NoScan
            val asked = stocks.values.filter { openings.containsKey(it.symbol) }
            val fresh = IntradayRepository.quotes(asked, maxAgeMs = QUOTE_MAX_AGE_MS)
            for ((symbol, quote) in fresh) {
                quotes[symbol] = quote
                val date = openings[symbol]?.date ?: continue
                ranges[symbol] = OrderBlockMerge.seen(ranges[symbol], quote.price, date)
            }
            rank()
        }
    }

    private fun rank(): State.Ready {
        val rows = openings.mapNotNull { (symbol, opening) ->
            val stock = stocks[symbol] ?: return@mapNotNull null
            OrderBlockMerge.row(symbol, stock.structure?.atr14, opening, quotes[symbol], ranges[symbol])
        }
        val asOf = quotes.values.maxOfOrNull { it.at } ?: openings.values.maxOfOrNull { it.candle.at * 1000L } ?: 0L
        return State.Ready(OrderBlockBoard.rank(rows), asOf, stocks.size, openings.size, stocks)
    }

    private fun openingOf(session: IntradayRepository.Session): OrderBlockMerge.Opening? {
        val candle = session.candles.lastOrNull() ?: return null
        val previous = session.quote?.previousClose ?: return null
        val date = Instant.ofEpochSecond(candle.at).atZone(MarketClock.INDIA).toLocalDate()
        return OrderBlockMerge.Opening(candle, previous, date)
    }

    companion object {
        /** Opening reads at once; [IntradayRepository]'s gate still paces them (about six a second). */
        private const val LANES = 4

        /** A share's quote younger than this is not asked for again (the boards refresh every minute). */
        private const val QUOTE_MAX_AGE_MS = 50_000L
    }
}
