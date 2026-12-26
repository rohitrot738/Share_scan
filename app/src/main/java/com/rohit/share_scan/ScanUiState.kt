package com.rohit.share_scan

import java.time.LocalDate

enum class ScanPhase { IDLE, LOADING, SCANNING, DONE, FAILED }

/**
 * [SUPPORT] orders by the support floor's strength, then by how close the price sits to it; [CR360] by the 360CR score
 * ([Cr360Book]), stocks without one last.
 */
enum class SortMode { SCORE, TODAY, RVOL, CHANGE, PRICE, SUPPORT, CR360 }

/**
 * Which scan the home screen shows. [BREAKOUT] is the main scan: pre-breakout stocks ranked by score, with the user's
 * filters. [SUPPORT] lists only stocks standing on a long support floor ([SupportFloor.long]). Both read the same
 * scanned charts, so one scan fills both.
 */
enum class ScanMode { BREAKOUT, SUPPORT }

/**
 * [rank] is the position among the stocks inside the filters, or [UNRANKED] for a starred stock outside them or
 * outside the scan, and for a share without a chart; [badge] is the move since the previous scan and [starred] tells
 * whether the stock is on the watchlist. [unscanned] marks a listed share the scan had no chart for
 * ([ScanOutput.unscanned]).
 */
data class RankedStock(
    val rank: Int,
    val stock: ScanResult,
    val badge: RankBadge? = null,
    val starred: Boolean = false,
    val unscanned: Boolean = false,
) {
    companion object {
        /** A starred stock the watchlist shows though the filters or the scan left it out. */
        const val UNRANKED = 0
    }
}

data class ScanUiState(
    val phase: ScanPhase = ScanPhase.IDLE,
    val done: Int = 0,
    val total: Int = 0,
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
    /** Every stock the scan could score, best score first. */
    val results: List<ScanResult> = emptyList(),
    /** The listed shares the scan in [results] had no chart for ([ScanOutput.unscanned]), by symbol. */
    val unscanned: List<ScanResult> = emptyList(),
    val marketCapDate: LocalDate? = null,
    /** The Nifty 50's daily closes the scan fetched ([ScanOutput.benchmark]), oldest first; Horizon's Nifty line. */
    val niftyCloses: List<Double> = emptyList(),
    val error: String? = null,
    val sort: SortMode = SortMode.SCORE,
    /** [sort] runs from the lowest value up instead of from the highest down. */
    val ascending: Boolean = false,
    val filters: ScanFilters = ScanFilters(),
    /** Symbols the user starred. */
    val watchlist: Set<String> = emptySet(),
    /** When and at what price each starred stock was added ([WatchBook]), what its return is measured from. */
    val watchAdded: Map<String, WatchEntry> = emptyMap(),
    /** Show only starred stocks. */
    val watchlistOnly: Boolean = false,
    val scanMode: ScanMode = ScanMode.BREAKOUT,
    /** The Support scan keeps stocks at most this many percent above their floor; null keeps them all. */
    val supportReach: Double? = null,
    /** The Support scan's own filters, apart from the Breakout scan's [filters]; no Top limit unless picked. */
    val supportFilters: ScanFilters = ScanFilters(limit = 0),
    val searchOpen: Boolean = false,
    /** Search text, matched against the symbol and the company name ([StockSearch]). */
    val query: String = "",
    /** What the search box holds; [query] follows once the typing rests, so the list is not worked out for each letter. */
    val typed: String = "",
    /** Only the companies that make this product ([Products] key, picked on a stock's detail sheet); null for all. */
    val product: String? = null,
    /** Rank moves since the previous completed scan, by symbol; empty on the first scan. */
    val rankBadges: Map<String, RankBadge> = emptyMap(),
    /** Counts up with every scan, so progress a stopped scan's threads report late can be told apart and ignored. */
    val scanId: Int = 0,
    /** The user asked to stop; the scan is finishing the requests already under way. */
    val stopping: Boolean = false,
    /** With [ScanPhase.DONE]: the scan was cut short, so its [done] stocks are fewer than its [total]. */
    val stopped: Boolean = false,
    /** With [stopped]: the internet went away and cut it, not the user ([ScanOutput.lost]). */
    val lost: Boolean = false,
    /** Epoch millis when the scan in [results] finished; 0 without one. */
    val savedAt: Long = 0L,
    /** Live mode ran the scan in [results] in the background. */
    val autoResults: Boolean = false,
    /** Starred stocks the scan in [results] did not cover ([SavedScan.watchExtras]). */
    val watchExtras: List<ScanResult> = emptyList(),
    /** The scan in [results] left some industries out (Menu → स्कैन). */
    val narrowed: Boolean = false,
    /** Every stock's 360CR, from the daily file ([Cr360Repository]); empty until it is read. */
    val cr360: Cr360Book = Cr360Book.EMPTY,
    /** The evening's बड़े पैसे की चाल signals ([BigMoneyRepository]); empty until read. */
    val bigMoney: BigMoneyBook = BigMoneyBook.EMPTY,
    /** The evening's 🎯 संभावना names ([SambhavnaRepository]); empty until read. */
    val sambhavna: SambhavnaBook = SambhavnaBook.EMPTY,
    /** What every company makes, from the file the app carries ([ProductRepository]); empty until it is read. */
    val products: ProductBook = ProductBook.EMPTY,
    /** Pictures for the products section, carried in the app ([ProductRepository.photos]); empty until read. */
    val photos: ProductPhotos = ProductPhotos.EMPTY,
    /** The learned setups, from the daily learner ([SetupRepository]); empty until read, when the app's own apply. */
    val setups: SetupBook = SetupBook.EMPTY,
    /** Live mode's background scan is under way (the list still shows the previous scan). */
    val runningAuto: Boolean = false,
    /** The latest run was stopped before any stock was scored; [results] are the scan before it. */
    val earlyStop: Boolean = false,
    /** The kept scan is still being read from disk, as on a fresh start; [results] are empty until it is in. */
    val reading: Boolean = false,
    /** Each stock's 📰 mark: its exchange filings of the last day ([NewsRepository.badges]); empty until read. */
    val news: Map<String, NewsBadge> = emptyMap(),
    /**
     * Live prices of the shares on the screen and the watchlist, by symbol ([LiveQuotes]), while the app is open in
     * market hours. Laid over the rows when they are shown, never into the filters, the order or the scores.
     */
    val quotes: Map<String, LiveQuote> = emptyMap(),
) {
    /** At least one price in [results] is from today's session, still trading. */
    val live: Boolean by lazy { results.any { it.live } }

    val isRunning: Boolean get() = phase == ScanPhase.LOADING || phase == ScanPhase.SCANNING

    val percent: Int get() = if (total > 0) (done * 100 / total).coerceIn(0, 100) else 0

    /**
     * The list's rows, worked out once for each set of what they are made from ([ListRows.of]) rather than again for
     * every copy of the state: a scan's progress makes a new copy for each stock it scores, and the list's filter and
     * sort over every stock, done on the screen's thread each time, kept the app from answering a tap.
     */
    private val rows: ListRows by lazy { ListRows.of(this) }

    /** Stocks inside the filters, ranked by score and cut to the chosen limit; with neither, every share scanned. */
    val visible: List<RankedStock> get() = rows.visible

    /**
     * Every scanned stock on a long support floor: not closed below it for about six months and tested since at least
     * three months ago. The Breakout scan's filters and limit do not apply; ranks are by score among all stocks.
     */
    val supportStocks: List<RankedStock> get() = rows.supportStocks

    /** [supportStocks] within [supportReach] of their floor: what the Support scan's filters choose from. */
    val supportReached: List<RankedStock> get() = rows.supportReached

    /** The Support scan's list: [supportReached] inside [supportFilters], cut to their Top limit by score. */
    val supportListed: List<RankedStock> get() = rows.supportListed

    /** The filters of the scan on screen. */
    val activeFilters: ScanFilters get() = if (scanMode == ScanMode.SUPPORT) supportFilters else filters

    /** The list before the search: the Support scan's, or the watchlist, or [visible]. */
    val listed: List<RankedStock> get() = rows.listed

    /**
     * Every starred stock, whatever the filters, the limit or the scan's exchanges and industries: a watchlist always
     * shows what the user saved ([ListRows.starredStocks]).
     */
    val starredStocks: List<RankedStock> get() = rows.starredStocks

    /** [listed] narrowed by the search and the [product] ([ListRows.shown]). */
    val shown: List<RankedStock> get() = rows.shown

    val volumeSpikes: Int get() = rows.volumeSpikes

    /** [symbol]'s latest price in the scan or among the watchlist's stocks outside it; null without a chart. */
    fun priceOf(symbol: String): Double? =
        (results.firstOrNull { it.symbol == symbol } ?: watchExtras.firstOrNull { it.symbol == symbol })?.price?.takeIf { it > 0.0 }

    /** [shown] in the chosen order, the shares without a chart last whichever it is; this is what the list displays. */
    val sortedResults: List<RankedStock> get() = rows.sortedResults

    /**
     * The same state on [mode]'s list: the Support scan has no watchlist view and opens ordered by the floor's
     * strength; back on the Breakout scan, that order gives way to the score's.
     */
    fun withScanMode(mode: ScanMode): ScanUiState = when (mode) {
        ScanMode.SUPPORT -> copy(scanMode = mode, watchlistOnly = false, sort = SortMode.SUPPORT, ascending = false)
        ScanMode.BREAKOUT -> copy(
            scanMode = mode,
            sort = if (sort == SortMode.SUPPORT) SortMode.SCORE else sort,
            ascending = if (sort == SortMode.SUPPORT) false else ascending,
        )
    }

    fun elapsedAt(now: Long): Long = when {
        isRunning -> now - startedAt
        finishedAt > startedAt -> finishedAt - startedAt
        else -> 0L
    }
}

/**
 * The list's rows for one state [s]: worked out lazily, and shared by every later copy of the state made from the same
 * inputs ([of]), so a scan's progress (a new copy for each stock it scores) does not filter and sort every stock again.
 */
private class ListRows(private val s: ScanUiState) {
    /** Every stock inside the filters, ranked by score, before the limit. */
    val matching: List<RankedStock> by lazy {
        s.results.filter { s.filters.accepts(it, s.cr360, s.bigMoney) }.mapIndexed { index, stock ->
            RankedStock(index + 1, stock, s.rankBadges[stock.symbol], stock.symbol in s.watchlist)
        }
    }

    /**
     * The listed shares the scan had no chart for, when the list is open to every share (no filter, no Top limit), so
     * it holds every share scanned; unranked, after the charted ones. A share also in results shows there alone.
     */
    val unscannedRows: List<RankedStock> by lazy {
        if (s.filters.activeCount > 0 || s.filters.limit > 0) return@lazy emptyList()
        val charted = s.results.mapTo(HashSet()) { it.symbol }
        s.unscanned.filter { it.symbol !in charted }.map {
            RankedStock(RankedStock.UNRANKED, it, starred = it.symbol in s.watchlist, unscanned = true)
        }
    }

    val visible: List<RankedStock> by lazy {
        if (s.filters.limit > 0) matching.take(s.filters.limit) else matching + unscannedRows
    }

    val supportStocks: List<RankedStock> by lazy {
        s.results.mapIndexedNotNull { index, stock ->
            if (stock.support?.long != true) return@mapIndexedNotNull null
            RankedStock(index + 1, stock, s.rankBadges[stock.symbol], stock.symbol in s.watchlist)
        }
    }

    val supportReached: List<RankedStock> by lazy {
        val reach = s.supportReach ?: return@lazy supportStocks
        supportStocks.filter { it.stock.support!!.distancePct(it.stock.price) <= reach }
    }

    val supportListed: List<RankedStock> by lazy {
        val inside = supportReached.filter { s.supportFilters.accepts(it.stock) }
        if (s.supportFilters.limit > 0) inside.take(s.supportFilters.limit) else inside
    }

    val listed: List<RankedStock> by lazy {
        when {
            s.scanMode == ScanMode.SUPPORT -> supportListed
            s.watchlistOnly -> starredStocks
            else -> visible
        }
    }

    /**
     * Best score first; those inside the filters keep their rank, the rest, outside the filters or not in this scan
     * (watchExtras), are [RankedStock.UNRANKED]. A starred stock no chart has come in for yet still shows, last: with
     * its name when the scan listed it (unscanned), else by its symbol alone ([ScanResult.charted]).
     */
    val starredStocks: List<RankedStock> by lazy {
        val ranked = matching.filter { it.starred }
        val shownSymbols = ranked.mapTo(HashSet()) { it.stock.symbol }
        val others = (s.results + s.watchExtras)
            .filter { it.symbol in s.watchlist && shownSymbols.add(it.symbol) }
            .map { RankedStock(RankedStock.UNRANKED, it, s.rankBadges[it.symbol], starred = true) }
        val listed = s.unscanned.associateBy { it.symbol }
        val uncharted = s.watchlist.filter { it !in shownSymbols }.sorted().map { symbol ->
            val row = listed[symbol]
            RankedStock(
                RankedStock.UNRANKED,
                row ?: ScanResult(symbol, price = 0.0, score = 0.0, rvol = 0.0, change5d = 0.0),
                starred = true,
                unscanned = row != null,
            )
        }
        (ranked + others).sortedByDescending { it.stock.score } + uncharted
    }

    /**
     * [listed] narrowed by the search and the product; ranks keep their numbers. Both look past the Top limit,
     * through every stock inside the filters (and, with none, the shares without a chart), so any scanned stock can be
     * found by its symbol or name, and every company making the product shows.
     */
    val shown: List<RankedStock> by lazy {
        val product = s.product
        if (s.query.isBlank() && product == null) {
            listed
        } else {
            val pool = when {
                s.scanMode == ScanMode.SUPPORT -> supportListed
                s.watchlistOnly -> starredStocks
                else -> matching + unscannedRows
            }
            pool.filter {
                (s.query.isBlank() || StockSearch.matches(it.stock, s.query)) &&
                    (product == null || product in s.products.of(it.stock.symbol, s.cr360))
            }
        }
    }

    val volumeSpikes: Int by lazy { visible.count { it.stock.rvol >= StockFormat.SPIKE_RVOL } }

    val sortedResults: List<RankedStock> by lazy {
        val (charted, uncharted) = shown.partition { it.stock.charted }
        ordered(charted) + uncharted
    }

    private fun ordered(rows: List<RankedStock>): List<RankedStock> {
        if (s.sort == SortMode.TODAY) {
            // Today's gainers first (losers first when reversed); a row saved without today's move goes last.
            val (known, unknown) = rows.partition { it.stock.change1d != null }
            val highFirst = known.sortedByDescending { it.stock.change1d }
            return (if (s.ascending) highFirst.reversed() else highFirst) + unknown
        }
        if (s.sort == SortMode.CR360) {
            val (scored, unscored) = rows.partition { s.cr360.of(it.stock.symbol)?.score != null }
            val highFirst = scored.sortedByDescending { s.cr360.of(it.stock.symbol)?.score }
            return (if (s.ascending) highFirst.reversed() else highFirst) + unscored
        }
        val highFirst = when (s.sort) {
            SortMode.SCORE -> rows
            SortMode.RVOL -> rows.sortedByDescending { it.stock.rvol }
            SortMode.CHANGE -> rows.sortedByDescending { it.stock.change5d }
            SortMode.PRICE -> rows.sortedByDescending { it.stock.price }
            SortMode.SUPPORT -> rows.sortedWith(
                compareByDescending<RankedStock> { it.stock.support?.strength ?: -1.0 }
                    .thenBy { it.stock.support?.distancePct(it.stock.price) ?: Double.MAX_VALUE },
            )
            SortMode.CR360, SortMode.TODAY -> rows
        }
        return if (s.ascending) highFirst.reversed() else highFirst
    }

    companion object {
        private var last: ListRows? = null

        /**
         * The rows of [state]: those of the last state when it was made from the same inputs (the same lists and books,
         * equal filters, sort, watchlist and search), else worked out afresh.
         */
        @Synchronized
        fun of(state: ScanUiState): ListRows {
            val kept = last
            if (kept != null && sameInputs(kept.s, state)) return kept
            return ListRows(state).also { last = it }
        }

        /** Everything the rows are made from; the progress of a scan, its times and its phase are not. */
        fun sameInputs(a: ScanUiState, b: ScanUiState): Boolean =
            a.results === b.results && a.unscanned === b.unscanned && a.watchExtras === b.watchExtras &&
                a.rankBadges === b.rankBadges && a.cr360 === b.cr360 && a.bigMoney === b.bigMoney &&
                a.products === b.products && a.filters == b.filters && a.supportFilters == b.supportFilters &&
                a.supportReach == b.supportReach && a.sort == b.sort && a.ascending == b.ascending &&
                a.watchlist == b.watchlist && a.watchlistOnly == b.watchlistOnly && a.scanMode == b.scanMode &&
                a.query == b.query && a.product == b.product
    }
}
