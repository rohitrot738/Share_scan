package com.rohit.share_scan

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.rohit.share_scan.HorizonNav.onRoom
import com.rohit.share_scan.databinding.ActivityMarketBinding
import com.rohit.share_scan.databinding.ViewObSwitchBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * बाज़ार, opened from the main screen's fourth chip, the Order Block screen's switch or its strip: the whole F&O market
 * in landscape ([MarketSnapshot] from the shared [OrderBlockFeed]). Reads every share's day once, then a round a minute
 * while the screen is started in market hours: the dots glide, each line gains its point, buyers and sellers are
 * counted, and the views loop. With the market closed the last session is drawn once and nothing moves. A tap on a
 * sector card lights that sector across the screen; a second tap clears it.
 */
class MarketActivity : AppCompatActivity() {
    private lateinit var ui: ActivityMarketBinding
    private val feed by lazy { OrderBlockFeed.shared(this) }
    private val rounds by lazy { AngelRounds(this, feed) }
    private val sectors = SectorCardAdapter(::toggle)
    private var highlight: String? = null

    /** The market as last shown, for a tapped share's price and move. */
    private var market = MarketSnapshot.EMPTY

    /** The room Horizon's bar takes from the bottom or the start; none in the other looks. */
    private var navBottom = 0
    private var navStart = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        // Horizon brings its own day or night; every other look keeps the dark terminal.
        val settings = AppSettings(this)
        settings.terminalStyle()?.let(::setTheme)
        terminalEdgeToEdge(settings)
        super.onCreate(savedInstanceState)
        ui = ActivityMarketBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ViewCompat.setOnApplyWindowInsetsListener(ui.content) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            // Horizon's bar takes its own room at the bottom, or at the start as a rail.
            view.setPadding(if (navStart > 0) navStart else bars.left, bars.top, bars.right, maxOf(bars.bottom, navBottom))
            insets
        }
        if (settings.background.plain) {
            // Horizon's bar, with this screen lit: स्कैन goes home, संभावना and Menu open there.
            val bar = HorizonNav.attach(this, ui.navHost, R.id.nav_market) { item ->
                when (item) {
                    R.id.nav_scan -> HorizonNav.home(this)
                    R.id.nav_order_block -> ui.switcher.switchBoards.performClick()
                    R.id.nav_sambhavna -> HorizonNav.home(this, Notifier.EXTRA_SAMBHAVNA)
                    R.id.nav_menu -> HorizonNav.home(this, HorizonNav.EXTRA_MENU)
                }
            }
            bar.onRoom { bottom, start ->
                navBottom = bottom
                navStart = start
                ViewCompat.requestApplyInsets(ui.content)
            }
        }
        ui.back.setOnClickListener { finish() }
        ui.switcher.pick(market = true)
        ui.switcher.switchBoards.setOnClickListener {
            if (intent.getBooleanExtra(EXTRA_FROM_BOARDS, false)) {
                finish()
            } else {
                startActivity(Intent(this, OrderBlockActivity::class.java).putExtra(OrderBlockActivity.EXTRA_FROM_MARKET, true))
            }
        }
        ui.sectors.layoutManager = LinearLayoutManager(this)
        ui.sectors.adapter = sectors
        ui.lines.onPick = ::openChart
        ui.flow.text = getString(R.string.ob_starting)
        highlight = savedInstanceState?.getString(KEY_HIGHLIGHT)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { follow() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_HIGHLIGHT, highlight)
    }

    /**
     * Reads the shares and their day's lines, then a round a minute while the market is open (every 5 seconds while
     * Angel One gives the prices, [AngelRounds]), the loops running. With the market closed the last session is shown
     * once and nothing is asked until it opens (the clock is checked every [CLOSED_CHECK_MS], no requests). Every move
     * stops when the screen stops.
     */
    private suspend fun follow() {
        try {
            while (true) {
                if (!feed.prepare()) {
                    showNoScan()
                    return
                }
                rounds.open()
                feed.loadSeries { done, total -> withContext(Dispatchers.Main) { showReading(done, total) } }
                var open = MarketClock.isOpen(MarketClock.now())
                var angel = feed.refresh().fromAngel()
                show(feed.market(), open, angel)
                while (open) {
                    setRunning(true)
                    ui.liveBar.restart(rounds.waitMs(angel))
                    rounds.pause(angel)
                    open = MarketClock.isOpen(MarketClock.now())
                    if (!open) {
                        show(feed.market(), open = false)
                        break
                    }
                    feed.loadSeries { _, _ -> }
                    angel = feed.refresh().fromAngel()
                    show(feed.market(), open, angel)
                }
                setRunning(false)
                while (!MarketClock.isOpen(MarketClock.now())) delay(CLOSED_CHECK_MS)
            }
        } finally {
            setRunning(false)
            rounds.close()
        }
    }

    private fun setRunning(running: Boolean) {
        if (!running) ui.liveBar.stop()
        ui.strip.running = running
        ui.lines.running = running
        sectors.running = running
    }

    private fun showReading(done: Int, total: Int) {
        ui.flow.text = if (total == 0) getString(R.string.ob_starting) else getString(R.string.mk_reading_lines, total, done)
    }

    private fun showNoScan() {
        ui.liveRow.isVisible = false
        ui.flow.text = ""
        ui.status.isVisible = true
        ui.status.text = getString(R.string.mk_no_scan)
        show(MarketSnapshot.EMPTY, open = false, status = false)
    }

    /** [angel]: the prices came from Angel One's feed, so the time says so. */
    private fun show(market: MarketSnapshot, open: Boolean, angel: Boolean = false, status: Boolean = true) {
        this.market = market
        if (highlight != null && market.sectors.none { it.name == highlight }) highlight = null
        ui.strip.setSnapshot(market)
        ui.lines.setSnapshot(market)
        ui.breadth.setBreadth(market.breadth, market.bullish + market.bearish > 0)
        sectors.submit(market.sectors, market.sectors.maxOfOrNull { abs(it.flow) } ?: 0.0, market.flowReady)
        applyHighlight()

        ui.strip.contentDescription = getString(R.string.mk_swarm_desc, market.bullish, market.bearish)
        ui.lines.contentDescription = getString(R.string.mk_lines_desc, market.shares.size)
        ui.breadth.contentDescription = getString(R.string.mk_breadth_desc, (market.breadth * 100).roundToInt())
        if (!status) return

        val empty = market.shares.isEmpty()
        ui.status.isVisible = empty
        if (empty) ui.status.text = getString(R.string.ob_no_prices)
        ui.liveRow.isVisible = open && !empty
        if (market.lastAt > 0L) {
            val time = CLOCK.format(Instant.ofEpochSecond(market.lastAt).atZone(MarketClock.INDIA))
            ui.asOf.text = if (angel && open) getString(R.string.angel_as_of, time) else time
        }
        ui.flow.text = when {
            !open && market.lastAt > 0L -> getString(R.string.ob_closed, DAY.format(Instant.ofEpochSecond(market.lastAt).atZone(MarketClock.INDIA)))
            !open -> getString(R.string.ob_closed_plain)
            empty -> ""
            else -> flowLine(market)
        }
    }

    /**
     * "खरीदार ➜ BANK · AUTO" over "बेचने वाले ➜ PHARMA · IT", one side a line so neither is cut short, the names in
     * green and red; or why there are none yet.
     */
    private fun flowLine(market: MarketSnapshot): CharSequence {
        if (!market.flowReady) return getString(R.string.mk_flow_counting)
        if (market.buyers.isEmpty() && market.sellers.isEmpty()) return getString(R.string.mk_flow_quiet)
        val line = SpannableStringBuilder()
        fun side(label: Int, names: List<MarketSnapshot.Sector>, color: Int) {
            if (names.isEmpty()) return
            if (line.isNotEmpty()) line.append('\n')
            line.append(getString(label)).append(' ')
            val start = line.length
            line.append(names.joinToString(" · ") { it.name })
            line.setSpan(ForegroundColorSpan(ContextCompat.getColor(this, color)), start, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            line.setSpan(StyleSpan(Typeface.BOLD), start, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        side(R.string.mk_buyers, market.buyers, R.color.terminal_bull)
        side(R.string.mk_sellers, market.sellers, R.color.terminal_bear)
        return line
    }

    /**
     * The tapped share's Order Block chart ([OrderBlockChartSheet]), with its rank when it is on a board; from what the
     * screen already holds, so no request is made before the sheet's own.
     */
    private fun openChart(symbol: String) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val share = market.shares.firstOrNull { it.symbol == symbol } ?: return
        val stock = feed.stockOf(symbol) ?: return
        val pick = OrderBlockBoard.pick(feed.boardNow(), symbol, share.price, share.change)
        OrderBlockChartSheet.show(this, stock, pick.entry, pick.rank)
    }

    private fun toggle(sector: String) {
        highlight = if (highlight == sector) null else sector
        applyHighlight()
    }

    private fun applyHighlight() {
        ui.strip.setHighlight(highlight)
        ui.lines.setHighlight(highlight)
        sectors.highlight = highlight
    }

    companion object {
        /** Set when the Order Block screen opened this one: its switch then goes back instead of opening another. */
        const val EXTRA_FROM_BOARDS = "com.rohit.share_scan.FROM_BOARDS"

        private const val KEY_HIGHLIGHT = "highlight"

        /** How often a screen left open with the market closed looks at the clock (no requests). */
        private const val CLOSED_CHECK_MS = 30_000L

        private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
        private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    }
}

/** Marks the side of the बाज़ार | Bullish/Bearish switch this screen shows ([market] for बाज़ार). */
fun ViewObSwitchBinding.pick(market: Boolean) {
    val context: Context = root.context
    val on = if (market) switchMarket else switchBoards
    on.isSelected = true
    on.isClickable = false
    on.setBackgroundResource(R.drawable.bg_switch_on)
    on.setTextColor(ContextCompat.getColor(context, R.color.terminal_text))
}
