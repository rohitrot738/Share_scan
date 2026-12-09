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
 * The Order Block and बाज़ार screens' data: the F&O shares ([FnoRepository]) of the kept scan (for their ATR14), each
 * share's opening read once per session ([IntradayRepository.day]) for the boards, every share's day at 5-minute steps
 * ([IntradayRepository.lines]) for बाज़ार's lines, then a spark round per refresh ([IntradayRepository.quotes]) merged
 * in ([OrderBlockMerge]), ranked ([OrderBlockBoard]), added to the lines ([MarketSeries]) and counted for buyers and
 * sellers ([MarketFlow]). With Angel One keys the screens watch every share on Angel One's feed ([angelShares]) and
 * each round takes its prices first ([refresh]). One feed for the app's life ([shared]); only called while a screen is
 * started; every request goes through [IntradayRepository]'s paced, 429-aware gate.
 */
class OrderBlockFeed(context: Context) {
    sealed interface State {
        /** No kept scan (or none of its shares is in F&O): the boards need a scan's ATRs. */
        data object NoScan : State

        /**
         * [read] of [total] F&O shares have their opening read; [stocks] by symbol, for the chart; [angel] when this
         * round's prices came from Angel One's feed.
         */
        data class Ready(
            val board: OrderBlockBoard.Board,
            val asOf: Long,
            val total: Int,
            val read: Int,
            val stocks: Map<String, ScanResult>,
            val angel: Boolean = false,
        ) : State
    }

    private val app = context.applicationContext
    @Volatile private var stocks: Map<String, ScanResult> = emptyMap()

    /** The boards from the last round ([rank]); null before any. Read on the main thread by बाज़ार's tap ([boardNow]). */
    @Volatile private var board: OrderBlockBoard.Board? = null
    private val openings = ConcurrentHashMap<String, OrderBlockMerge.Opening>()
    private val ranges = HashMap<String, OrderBlockMerge.DayRange>()
    private val quotes = HashMap<String, LiveQuote>()
    private var loadedOn: LocalDate? = null
    private val lines = HashMap<String, MarketSeries.Line>()

    /** When (epoch seconds) the lines were last asked for, so the shares Yahoo left out are asked again ([MarketSeries.toRead]). */
    private var linesTriedAt = 0L
    private val flow = MarketFlow()
    private var nifty: LiveQuote? = null

    /** The shares Angel One's feed has, by symbol ([angelShares]); empty until asked for, which needs keys. */
    private var angelOf: Map<String, AngelInstrument> = emptyMap()

    /** When Yahoo was last asked for prices, so it is asked at most once a minute while Angel One gives them. */
    private var yahooAt = 0L
    private val fine: Map<String, String> by lazy {
        runCatching { FnoSectors.parse(app.assets.open(FnoSectors.ASSET).bufferedReader().use { it.readText() }) }.getOrDefault(emptyMap())
    }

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
            if (!prepareLocked()) return@withContext State.NoScan
            val today = MarketClock.now().toLocalDate()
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

    /** The F&O shares of the kept scan; false when there is no scan or none of its shares is in F&O. */
    suspend fun prepare(): Boolean = lock.withLock { withContext(Dispatchers.IO) { prepareLocked() } }

    private fun prepareLocked(): Boolean {
        val scan = ScanEngine.loaded(app) ?: return false
        val fno = FnoRepository.symbols(app)
        stocks = scan.output.results.filter { it.market == Market.NSE && it.symbol in fno }.associateBy { it.symbol }
        if (stocks.isEmpty()) return false
        val today = MarketClock.now().toLocalDate()
        if (loadedOn != today) {
            openings.clear()
            ranges.clear()
            quotes.clear()
            lines.clear()
            linesTriedAt = 0L
            board = null
            flow.clear()
            nifty = null
            yahooAt = 0L
            loadedOn = today
        }
        return true
    }

    /**
     * Every share's day at 5-minute steps for बाज़ार's lines, when none is read yet or, in market hours, the newest point
     * is over ten minutes old ([MarketSeries.stale]); else only the shares still without a line, a couple of minutes
     * after the last try ([MarketSeries.toRead]). One spark request per ten shares, reporting progress.
     */
    suspend fun loadSeries(progress: suspend (done: Int, total: Int) -> Unit) = lock.withLock {
        withContext(Dispatchers.IO) {
            if (stocks.isEmpty()) return@withContext
            val nowS = System.currentTimeMillis() / 1000L
            val stale = MarketSeries.stale(lines, nowS, MarketClock.isOpen(MarketClock.now()))
            val wanted = MarketSeries.toRead(stocks.keys, lines, stale, linesTriedAt, nowS)
            if (wanted.isEmpty()) return@withContext
            linesTriedAt = nowS
            val byTicker = wanted.mapNotNull { stocks[it] }.associateBy { IntradayRepository.ticker(it) }
            var done = 0
            progress(done, byTicker.size)
            for (chunk in byTicker.keys.chunked(LiveQuotes.SPARK_SYMBOLS)) {
                for ((ticker, line) in IntradayRepository.lines(chunk)) byTicker[ticker]?.let { lines[it.symbol] = line }
                done += chunk.size
                progress(done, byTicker.size)
            }
            if (nifty == null) nifty = IntradayRepository.indexQuote(NIFTY, QUOTE_MAX_AGE_MS)
        }
    }

    /** True when the market is open and an opening read is from an earlier session (the screen was open at 9:15). */
    fun needsReading(): Boolean {
        val now = MarketClock.now()
        val open = MarketClock.isOpen(now)
        return openings.values.any { OrderBlockMerge.stale(it, now.toLocalDate(), open) }
    }

    /**
     * The F&O shares as Angel One's feed subscribes them, for a screen to watch while it is started; empty without a
     * scan. Needs Angel One keys (it reads Angel One's token list).
     */
    internal suspend fun angelShares(): Set<AngelInstrument> = lock.withLock {
        withContext(Dispatchers.IO) {
            val book = runCatching { AngelTokens.book(app) }.getOrNull() ?: return@withContext emptySet()
            angelOf = stocks.keys.mapNotNull { symbol -> book.instrument(false, symbol)?.let { symbol to it } }.toMap()
            angelOf.values.toSet()
        }
    }

    /**
     * A round of prices, then the boards: Angel One's for every share its feed has sent one for in the connection open
     * now ([AngelFeed.latest]), Yahoo's spark for the rest (at most once a minute while Angel One gives some), and
     * Yahoo's for Nifty 50. Each price also grows its share's line ([MarketSeries]) and counts to buyers or sellers
     * ([MarketFlow]).
     */
    suspend fun refresh(): State = lock.withLock {
        withContext(Dispatchers.IO) {
            if (stocks.isEmpty()) return@withContext State.NoScan
            val now = System.currentTimeMillis()
            val angel = HashMap<String, LiveQuote>()
            for ((symbol, instrument) in angelOf) {
                if (symbol !in stocks) continue
                AngelFeed.latest(instrument)?.let { AngelLive.quoteOf(it, now) }?.let { angel[symbol] = it }
            }
            val yahoo = if (angel.isEmpty() || now - yahooAt >= YAHOO_MS) {
                yahooAt = now
                IntradayRepository.quotes(stocks.values.filter { it.symbol !in angel }, maxAgeMs = QUOTE_MAX_AGE_MS)
            } else {
                emptyMap()
            }
            for ((symbol, quote) in yahoo) take(symbol, quote, live = false)
            for ((symbol, quote) in angel) take(symbol, quote, live = true)
            IntradayRepository.indexQuote(NIFTY, QUOTE_MAX_AGE_MS)?.let { nifty = it }
            rank(angel = angel.isNotEmpty())
        }
    }

    /** [symbol]'s [quote] into the boards, its line ([live]: a feed's price every few seconds) and its flow. */
    private fun take(symbol: String, quote: LiveQuote, live: Boolean) {
        quotes[symbol] = quote
        lines[symbol]?.let {
            lines[symbol] = if (live) MarketSeries.tick(it, quote.at / 1000L, quote.price) else MarketSeries.append(it, quote.at / 1000L, quote.price)
        }
        flow.take(symbol, quote.at, quote.price, quote.volume)
        val date = openings[symbol]?.date ?: return
        ranges[symbol] = OrderBlockMerge.seen(ranges[symbol], quote.price, date)
    }

    /**
     * बाज़ार at this moment ([MarketSnapshot]): each F&O share's price and move today from its latest quote, else its
     * line, else its opening read (a share with none is left out), its sector name ([FnoSectors]) and its flow.
     */
    suspend fun market(): MarketSnapshot = lock.withLock {
        withContext(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            val shares = stocks.values.mapNotNull { stock ->
                val symbol = stock.symbol
                val line = lines[symbol]
                val quote = quotes[symbol]
                val last = line?.points?.lastOrNull()
                val opening = openings[symbol]
                val (price, change) = when {
                    quote != null -> quote.price to quote.change
                    line != null && last != null -> last.price to (last.price / line.previousClose - 1.0) * 100.0
                    opening != null -> opening.candle.close to (opening.candle.close / opening.previousClose - 1.0) * 100.0
                    else -> return@mapNotNull null
                }
                MarketSnapshot.Share(symbol, FnoSectors.label(symbol, stock.sector, fine), change, line, flow.net(symbol, now), price)
            }
            MarketSnapshot.of(shares, nifty?.change, flow.ready())
        }
    }

    private fun rank(angel: Boolean = false): State.Ready {
        val rows = openings.mapNotNull { (symbol, opening) ->
            val stock = stocks[symbol] ?: return@mapNotNull null
            OrderBlockMerge.row(symbol, stock.structure?.atr14, opening, quotes[symbol], ranges[symbol])
        }
        val asOf = quotes.values.maxOfOrNull { it.at } ?: openings.values.maxOfOrNull { it.candle.at * 1000L } ?: 0L
        val board = OrderBlockBoard.rank(rows)
        this.board = board.takeIf { it.bullish.isNotEmpty() || it.bearish.isNotEmpty() }
        return State.Ready(board, asOf, stocks.size, openings.size, stocks, angel)
    }

    /** [symbol]'s scan row, for its chart; null when it is not among the F&O shares. Any thread. */
    fun stockOf(symbol: String): ScanResult? = stocks[symbol]

    /** The boards as last ranked, for a share's rank on its chart; null before the boards were read. Any thread. */
    fun boardNow(): OrderBlockBoard.Board? = board

    private fun openingOf(session: IntradayRepository.Session): OrderBlockMerge.Opening? {
        val candle = session.candles.lastOrNull() ?: return null
        val previous = session.quote?.previousClose ?: return null
        val date = Instant.ofEpochSecond(candle.at).atZone(MarketClock.INDIA).toLocalDate()
        return OrderBlockMerge.Opening(candle, previous, date)
    }

    companion object {
        /** Nifty 50's Yahoo ticker: बाज़ार's second blue line. */
        private const val NIFTY = "^NSEI"

        /**
         * One feed for the app's life, so what this session has read (about 200 opening reads, 22 line reads) is not
         * read again when a screen is opened a second time, turned, or the other screen opened. Main thread only.
         */
        private var kept: OrderBlockFeed? = null

        fun shared(context: Context): OrderBlockFeed =
            kept ?: OrderBlockFeed(context.applicationContext).also { kept = it }

        /** Opening reads at once; [IntradayRepository]'s gate still paces them (about six a second). */
        private const val LANES = 4

        /** A share's quote younger than this is not asked for again (the boards refresh every minute). */
        private const val QUOTE_MAX_AGE_MS = 50_000L

        /** While Angel One gives prices, Yahoo is asked for the shares it has not sent at most this often. */
        private const val YAHOO_MS = 60_000L
    }
}

/** True when this round's prices came from Angel One's feed. */
internal fun OrderBlockFeed.State.fromAngel(): Boolean = (this as? OrderBlockFeed.State.Ready)?.angel == true
