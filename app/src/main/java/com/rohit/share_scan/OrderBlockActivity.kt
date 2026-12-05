package com.rohit.share_scan

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.AttributeSet
import android.view.View
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.rohit.share_scan.databinding.ActivityOrderBlockBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The Order Block screen, opened from the main screen's third chip: Bullish and Bearish boards of the F&O shares
 * ([OrderBlockFeed]), re-ranked every minute while the screen is started in market hours, with the LIVE bar filling
 * towards the next round. With the market closed the boards are built once from the last session and nothing moves.
 * A tap on a row opens its chart ([OrderBlockChartSheet]).
 */
class OrderBlockActivity : AppCompatActivity() {
    private lateinit var ui: ActivityOrderBlockBinding
    private val feed by lazy { shared(this) }
    private var stocks: Map<String, ScanResult> = emptyMap()
    private var board: OrderBlockBoard.Board? = null
    private val bullish = OrderBlockBoardAdapter(::open)
    private val bearish = OrderBlockBoardAdapter(::open)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        ui = ActivityOrderBlockBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ViewCompat.setOnApplyWindowInsetsListener(ui.content) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ui.back.setOnClickListener { finish() }
        ui.bullishList.layoutManager = LinearLayoutManager(this)
        ui.bullishList.adapter = bullish
        ui.bullishList.itemAnimator = OrderBlockBoardAdapter.BoardItemAnimator()
        ui.bearishList.layoutManager = LinearLayoutManager(this)
        ui.bearishList.adapter = bearish
        ui.bearishList.itemAnimator = OrderBlockBoardAdapter.BoardItemAnimator()
        ui.status.text = getString(R.string.ob_starting)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { follow() }
        }
    }

    /**
     * Reads the openings, then a round a minute while the market is open. With the market closed the boards are shown
     * once and nothing is asked until it opens (checked every [CLOSED_CHECK_MS], no requests), when the openings are read
     * again for the new session. Every move stops when the screen stops.
     */
    private suspend fun follow() {
        try {
            while (true) {
                val loaded = feed.load { done, total -> withContext(Dispatchers.Main) { showReading(done, total) } }
                if (loaded !is OrderBlockFeed.State.Ready) {
                    showNoScan()
                    return
                }
                show(loaded, open = MarketClock.isOpen(MarketClock.now()))
                while (true) {
                    val open = MarketClock.isOpen(MarketClock.now())
                    if (open && feed.needsReading()) feed.load { _, _ -> }
                    val state = feed.refresh()
                    if (state !is OrderBlockFeed.State.Ready) {
                        showNoScan()
                        return
                    }
                    show(state, open)
                    if (!open) break
                    ui.liveBar.restart(REFRESH_MS)
                    bullish.live = true
                    bearish.live = true
                    delay(REFRESH_MS)
                }
                ui.liveBar.stop()
                bullish.live = false
                bearish.live = false
                while (!MarketClock.isOpen(MarketClock.now())) delay(CLOSED_CHECK_MS)
            }
        } finally {
            ui.liveBar.stop()
            bullish.live = false
            bearish.live = false
        }
    }

    private fun showReading(done: Int, total: Int) {
        ui.status.isVisible = true
        ui.status.text = if (total == 0) getString(R.string.ob_starting) else getString(R.string.ob_reading, total, done)
    }

    private fun showNoScan() {
        board = null
        ui.liveRow.isVisible = false
        ui.status.isVisible = true
        ui.status.text = getString(R.string.ob_no_scan)
        ui.footer.text = ""
        bullish.submit(emptyList())
        bearish.submit(emptyList())
        ui.bullishEmpty.isVisible = false
        ui.bearishEmpty.isVisible = false
    }

    private fun show(state: OrderBlockFeed.State.Ready, open: Boolean) {
        stocks = state.stocks
        val board = state.board
        this.board = board
        bullish.submit(board.bullish)
        bearish.submit(board.bearish)
        ui.bullishEmpty.isVisible = board.bullish.isEmpty() && state.read > 0
        ui.bearishEmpty.isVisible = board.bearish.isEmpty() && state.read > 0

        ui.liveRow.isVisible = open && state.read > 0
        if (state.asOf > 0L) ui.asOf.text = CLOCK.format(Instant.ofEpochMilli(state.asOf).atZone(MarketClock.INDIA))
        when {
            state.read == 0 -> {
                ui.status.isVisible = true
                ui.status.text = getString(R.string.ob_no_prices)
            }
            !open -> {
                ui.status.isVisible = true
                ui.status.text = if (state.asOf > 0L) {
                    getString(R.string.ob_closed, DAY.format(Instant.ofEpochMilli(state.asOf).atZone(MarketClock.INDIA)))
                } else {
                    getString(R.string.ob_closed_plain)
                }
            }
            else -> ui.status.isVisible = false
        }
        ui.footer.text = if (board.missing > 0) {
            getString(R.string.ob_footer_missing, board.choppy, state.total, state.read, board.missing)
        } else {
            getString(R.string.ob_footer, board.choppy, state.total, state.read)
        }
    }

    private fun open(entry: OrderBlockBoard.Entry) {
        val stock = stocks[entry.symbol] ?: return
        val side = board?.let { if (entry.side == OrderBlockBoard.Side.BEARISH) it.bearish else it.bullish }.orEmpty()
        OrderBlockChartSheet.show(this, stock, entry, rank = side.indexOfFirst { it.symbol == entry.symbol } + 1)
    }

    companion object {
        /** A round a minute: the boards' refresh and the LIVE bar's fill. */
        private const val REFRESH_MS = 60_000L

        /** How often a screen left open with the market closed looks at the clock (no requests). */
        private const val CLOSED_CHECK_MS = 30_000L

        private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
        private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

        /**
         * One feed for the app's life, so the openings read this session (about 200 requests) are not read again
         * when the screen is opened a second time or turned. Main thread only.
         */
        private var kept: OrderBlockFeed? = null

        private fun shared(context: Context): OrderBlockFeed =
            kept ?: OrderBlockFeed(context.applicationContext).also { kept = it }
    }
}

/** The Order Block screen's faint background grid. */
class TerminalGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    private val step = 24 * resources.displayMetrics.density
    private val paint = Paint().apply {
        color = ColorUtils.setAlphaComponent(ContextCompat.getColor(context, R.color.terminal_line), 0x66)
        strokeWidth = 1f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        var x = step
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), paint)
            x += step
        }
        var y = step
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, paint)
            y += step
        }
    }
}
