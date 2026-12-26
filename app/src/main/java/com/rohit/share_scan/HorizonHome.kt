package com.rohit.share_scan

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.chip.Chip
import com.rohit.share_scan.databinding.ActivityMainBinding

/**
 * Horizon's home above the list (home_horizon.xml): the Nifty line, Breakout or Support with the scan beside them, one
 * tools line, then the filters that are on as chips to remove. The scan board and the mode tiles wait in the scan panel
 * (MainActivity.buildScanPanel), which a tap on the scan line opens. The original controls stay wired and hidden; the new
 * ones hand their taps to them, so a scan, Filters or the watchlist behave exactly as in the other looks.
 */
internal class HorizonHome(
    private val activity: MainActivity,
    private val ui: ActivityMainBinding,
    private val scan: ScanViewModel,
) {
    private val home = ui.horizonHome
    private var shownChips: List<String>? = null
    private var shownLabel = 0

    fun setUp() {
        home.root.isVisible = true
        // The name stays; the version is in About, and Menu is on the bar. Search sits beside Paper Trading.
        ui.appVersion.isVisible = false
        ui.menuButton.isVisible = false
        ui.horizonSearch.isVisible = true
        ui.horizonSearch.setOnClickListener { ui.searchButton.performClick() }
        // The mode tiles and the scan board are in the scan panel by now (MainActivity.buildScanPanel); the list's own
        // heading and chips give way to the lines below.
        for (view in listOf(ui.resultsHeading, ui.listToolsScroll)) view.isVisible = false

        // The tools line and the filter chips stay put while the list scrolls: into the app bar's pinned part.
        val pinned = ui.resultsSection
        var at = pinned.indexOfChild(ui.listToolsScroll)
        for (view in listOf(home.toolsLine, home.activeFilters, home.horizonDivider)) {
            (view.parent as ViewGroup).removeView(view)
            pinned.addView(view, at++)
        }
        pinned.updatePadding(top = 0, bottom = 0)

        home.horizonBreakout.setOnClickListener { scan.setScanMode(ScanMode.BREAKOUT) }
        home.horizonSupport.setOnClickListener { scan.setScanMode(ScanMode.SUPPORT) }
        home.scanLine.setOnClickListener { activity.openScanPanel() }
        home.horizonScan.setOnClickListener { ui.startButton.performClick() }
        home.horizonClear.setOnClickListener { ui.clearScanButton.performClick() }
        home.sortButton.setOnClickListener { activity.pickSortFrom(home.sortButton) }
        home.filtersButton.setOnClickListener { ui.filterChip.performClick() }
        home.starToggle.setOnClickListener {
            // Off leaves the watchlist; on opens its page, which may or may not narrow the list to it.
            ui.watchlistChip.performClick()
            showStar(scan.uiState.value.watchlistOnly)
        }
    }

    fun render(state: ScanUiState) {
        renderNifty(state)
        val support = state.scanMode == ScanMode.SUPPORT
        if (home.horizonBreakout.isChecked == support) home.horizonBreakout.isChecked = !support
        if (home.horizonSupport.isChecked != support) home.horizonSupport.isChecked = support

        // Beside Breakout and Support the counts take two short lines; the full line is read out and in the scan panel.
        val short = summary(state, short = true)
        if (home.scanSummary.text.toString() != short) home.scanSummary.text = short
        home.scanLine.contentDescription = activity.getString(R.string.pill_description, summary(state, short = false))
        // SCAN, Stop or Rescan as an icon, named as the board's own button reads (read out, and shown on a long press);
        // the bin only once there is a scan and none runs.
        val (label, icon) = activity.scanButtonOf(state)
        if (label != shownLabel) {
            shownLabel = label
            val name = activity.getString(label)
            home.horizonScan.contentDescription = name
            home.horizonScan.tooltipText = name
            home.horizonScan.setIconResource(icon)
        }
        home.horizonScan.isEnabled = !state.stopping
        home.horizonClear.isVisible = state.results.isNotEmpty() && !state.isRunning
        home.horizonProgress.visibility = if (state.isRunning) android.view.View.VISIBLE else android.view.View.INVISIBLE
        if (state.isRunning) home.horizonProgress.setProgressCompat(state.percent, true)

        val sort = activity.sortText(state.sort, state.ascending)
        if (home.sortButton.text.toString() != sort) home.sortButton.text = sort
        home.sortButton.contentDescription = activity.getString(R.string.sort_pick_described, activity.sortName(state))
        val active = state.activeFilters.activeCount
        home.filtersButton.text = if (active > 0) activity.getString(R.string.filters_active, active) else activity.getString(R.string.filters)
        // The Support scan has no watchlist view.
        home.starToggle.isVisible = !support
        showStar(state.watchlistOnly)
        ui.horizonSearch.isEnabled = state.results.isNotEmpty()
        ui.horizonSearch.alpha = if (state.results.isNotEmpty()) 1f else 0.38f
        renderChips(state)
    }

    /** "NIFTY 50  24,180.55  +0.60%", the move in green or red; hidden until a scan has brought two closes. */
    private fun renderNifty(state: ScanUiState) {
        val move = niftyMove(state.niftyCloses)
        home.niftyLine.isVisible = move != null
        if (move == null) return
        val change = StockFormat.signedChange(move.percent)
        val text = activity.getString(R.string.nifty_line, StockFormat.price(move.close), change)
        if (home.niftyLine.text.toString() == text) return
        val line = SpannableStringBuilder(text)
        val start = text.lastIndexOf(change)
        val color = ContextCompat.getColor(activity, if (move.percent >= 0) R.color.bull else R.color.bear)
        line.setSpan(ForegroundColorSpan(color), start, start + change.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        home.niftyLine.text = line
    }

    /**
     * The scan in a few words: what it is doing, or what the last one found and when. [short] is the home's two lines
     * beside Breakout and Support: "2,631 चुने" over "आज 18:11", or the percent over the count while scanning.
     */
    private fun summary(state: ScanUiState, short: Boolean): String {
        val count = StockFormat::count
        val support = state.scanMode == ScanMode.SUPPORT
        return when (state.phase) {
            ScanPhase.IDLE -> activity.getString(
                when {
                    state.reading -> R.string.pill_reading
                    support -> R.string.support_ready_title
                    else -> R.string.status_ready_title
                },
            )
            ScanPhase.LOADING -> activity.getString(R.string.pill_loading)
            ScanPhase.SCANNING -> activity.getString(
                if (short) R.string.home_scan_progress else R.string.pill_scanning, state.percent, count(state.done), count(state.total),
            )
            ScanPhase.DONE -> if (state.lost) {
                activity.getString(if (short) R.string.home_scan_lost else R.string.pill_lost, activity.lostWhere(state))
            } else if (state.stopped) {
                activity.getString(
                    if (short) R.string.home_scan_stopped else R.string.pill_stopped, state.percent, count(state.done), count(state.total),
                )
            } else {
                val checked = if (state.total > 0) state.total else state.results.size + state.unscanned.size
                val picked = if (support) state.supportStocks.size else state.visible.count { !it.unscanned }
                val at = activity.whenScanned(state.savedAt)
                if (short) activity.getString(R.string.home_scan_picked, count(picked), at)
                else activity.getString(R.string.scan_summary, count(checked), count(picked), at)
            }
            ScanPhase.FAILED -> activity.getString(R.string.pill_failed)
        }
    }

    private fun showStar(on: Boolean) {
        if (home.starToggle.isChecked != on) home.starToggle.isChecked = on
        home.starToggle.setIconResource(if (on) R.drawable.ic_star else R.drawable.ic_star_outline)
    }

    /**
     * Each filter that is on, as a chip whose ✕ takes it off: the sector, the Support reach, the product picked on a
     * share page, and every Filters limit, the quality screen and the big-money choice. Hidden while none is on.
     */
    private fun renderChips(state: ScanUiState) {
        val support = state.scanMode == ScanMode.SUPPORT
        val filters = state.activeFilters
        val chips = buildList<Pair<String, () -> Unit>> {
            // A chip outlives the state it was drawn from (it is redrawn only when the labels change, and Breakout and
            // Support can show the same ones), so its ✕ takes the filter off the scan shown at the time of the tap.
            fun removable(label: String, off: (ScanFilters) -> ScanFilters) = add(
                label to {
                    val now = scan.uiState.value
                    val next = off(now.activeFilters)
                    if (now.scanMode == ScanMode.SUPPORT) scan.setSupportFilters(next) else scan.setFilters(next)
                },
            )
            if (filters.sectors.isNotEmpty()) removable(filters.sectors.sorted().joinToString(", ")) { it.copy(sectors = emptySet()) }
            if (support && state.supportReach != null) add(activity.reachLabel(state.supportReach) to { scan.setSupportReach(null) })
            state.product?.let { add(ProductLabels.name(activity, it) to { scan.setProduct(null) }) }
            val any = activity.getString(R.string.filters_any)
            filters.bounds.filterValues { it.isActive }.forEach { (metric, bound) ->
                val label = activity.getString(nameOf(metric)) + " " + StockFormat.range(metric, bound, any)
                removable(label) { it.with(metric, Bound()) }
            }
            if (filters.quality) removable(activity.getString(R.string.filters_quality)) { it.copy(quality = false) }
            val bigMoney = when (filters.bigMoney) {
                ScanFilters.BigMoney.ALL -> null
                ScanFilters.BigMoney.ACCUMULATION -> R.string.filters_big_money_acc
                ScanFilters.BigMoney.NO_CHURN -> R.string.filters_big_money_no_churn
            }
            bigMoney?.let { removable(activity.getString(it)) { now -> now.copy(bigMoney = ScanFilters.BigMoney.ALL) } }
        }
        home.activeFilters.isVisible = chips.isNotEmpty()
        val labels = chips.map { it.first }
        // Every progress tick renders: rebuild the chips only when they change.
        if (labels == shownChips) return
        shownChips = labels
        home.activeFilters.removeAllViews()
        for ((label, clear) in chips) {
            val chip = Chip(activity).apply {
                text = label
                isCloseIconVisible = true
                closeIconContentDescription = activity.getString(R.string.filter_chip_remove, label)
                setOnCloseIconClickListener { clear() }
                setOnClickListener { ui.filterChip.performClick() }
            }
            home.activeFilters.addView(chip)
        }
    }
}
