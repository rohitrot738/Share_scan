package com.rohit.share_scan

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.graphics.drawable.GradientDrawable
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.rohit.share_scan.databinding.SheetOrderBlockChartBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A board row's chart, in a sheet over the boards: the share's 5-minute candles today ([OrderBlockSetup.fiveMinute]) with
 * its order block setup ([OrderBlockSetup.setup]) in an [OrderBlockChartView], and Entry, Stop, Target and R:R under it.
 *
 * While the sheet is shown and the screen started, the session is read every 15 s in market hours (once with the market
 * closed); a new price moves the chart's dot and forming candle and flashes the header price green (up) or red (down)
 * for 0.9 s. With Angel One keys on the phone, the share's live Bid/Ask shows above the chart ([AngelWatch]). Closing
 * the sheet stops the reads, the feed and every move. A tap on the share's name line opens its full sheet over the chart
 * ([ShareSheet]); Back comes back to the chart.
 */
object OrderBlockChartSheet {
    /** How often the chart reads the session in market hours; the LIVE bar fills over it. */
    private const val LIVE_MS = 15_000L
    private const val FLASH_MS = 900L

    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    /**
     * Opens [stock]'s chart for its [entry]: [rank] on its board (1 first), or null for a share opened from बाज़ार that is
     * on neither board, whose chip then shows today's direction.
     */
    fun show(activity: AppCompatActivity, stock: ScanResult, entry: OrderBlockBoard.Entry, rank: Int?) {
        val dialog = BottomSheetDialog(activity, R.style.ThemeOverlay_ShareScan_TerminalSheet)
        val ui = SheetOrderBlockChartBinding.inflate(activity.layoutInflater)
        // Over बाज़ार the phone lies on its side: the whole width gives the chart room instead of a 640dp strip.
        dialog.fillWidth()
        dialog.setContentView(ui.root)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true

        val bullish = entry.side != OrderBlockBoard.Side.BEARISH
        val side = ContextCompat.getColor(activity, if (bullish) R.color.terminal_bull else R.color.terminal_bear)
        val bull = ContextCompat.getColor(activity, R.color.terminal_bull)
        val bear = ContextCompat.getColor(activity, R.color.terminal_bear)
        val text = ContextCompat.getColor(activity, R.color.terminal_text)
        val density = activity.resources.displayMetrics.density

        ui.symbol.text = entry.symbol
        var full: BottomSheetDialog? = null
        var opening = false
        ui.header.setOnClickListener {
            if (opening || full?.isShowing == true) return@setOnClickListener
            opening = true
            ShareSheet.open(activity, stock) { sheet ->
                full = sheet
                opening = false
            }
        }
        ViewCompat.replaceAccessibilityAction(ui.header, AccessibilityActionCompat.ACTION_CLICK, activity.getString(R.string.ob_open_detail), null)
        ui.rank.text = when {
            rank != null -> activity.getString(if (bullish) R.string.ob_rank_bull else R.string.ob_rank_bear, rank)
            entry.change > 0.0 -> activity.getString(R.string.ob_today_up)
            entry.change < 0.0 -> activity.getString(R.string.ob_today_down)
            else -> activity.getString(R.string.ob_today_flat)
        }
        ui.rank.setTextColor(side)
        ui.rank.background = GradientDrawable().apply {
            cornerRadius = 10 * density
            setColor(ColorUtils.setAlphaComponent(side, 0x22))
            setStroke((density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(side, 0x99))
        }
        ui.chart.contentDescription = activity.getString(R.string.ob_chart_desc, entry.symbol)
        ui.liveRow.isVisible = false
        ui.bidAsk.setPalette(
            text,
            ContextCompat.getColor(activity, R.color.terminal_muted),
            bull,
            bear,
            ContextCompat.getColor(activity, R.color.terminal_line),
        )
        var flash: ValueAnimator? = null
        var shownPrice = entry.price
        var shownCandles = -1
        var shownSetup: OrderBlockSetup.Setup? = null
        /** Angel One's latest quote of the share while its feed runs; shown over Yahoo's when newer. */
        var angel: LiveQuote? = null

        /** Shows [price] and [change], the price flashing green or red when it moved. */
        fun moved(price: Double, change: Double) {
            showPrice(ui, price, change, bull, bear)
            if (price != shownPrice && ValueAnimator.areAnimatorsEnabled()) {
                flash?.cancel()
                flash = ValueAnimator.ofObject(ArgbEvaluator(), if (price > shownPrice) bull else bear, text).apply {
                    duration = FLASH_MS
                    addUpdateListener { ui.price.setTextColor(it.animatedValue as Int) }
                    start()
                }
            }
            shownPrice = price
        }

        // Each tick of Angel One's feed moves the price, and the chart's price line once the chart is drawn.
        val ticks = object : AngelWatch.Listener {
            override fun onNoToken() = Unit

            override fun onClosed() {
                angel = null
            }

            override fun onState(state: AngelFeed.State) = Unit

            override fun onTick(tick: AngelTick) {
                val quote = AngelLive.quoteOf(tick, System.currentTimeMillis()) ?: return
                angel = quote
                moved(quote.price, quote.change)
                if (shownCandles >= 0) ui.chart.setPrice(quote.price)
                ui.asOf.text = activity.getString(R.string.angel_as_of, CLOCK.format(Instant.ofEpochMilli(quote.at).atZone(MarketClock.INDIA)))
            }
        }
        val strip = BidAskShown(
            ui.bidAsk,
            entry.symbol,
            ContextCompat.getColor(activity, R.color.terminal_muted),
            ContextCompat.getColor(activity, R.color.terminal_amber),
            also = ticks,
        )
        // Without keys the chart sheet stays as it was; the detail sheet says where to add them.
        val feed = AngelWatch.start(activity, stock, strip)
        ui.bidAsk.isVisible = feed != null
        if (feed != null) strip.begin()
        showPrice(ui, entry.price, entry.change, bull, bear)
        showPlan(ui, null)

        val job: Job = activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    while (true) {
                        val open = MarketClock.isOpen(MarketClock.now())
                        val session = withContext(Dispatchers.IO) { IntradayRepository.session(stock, LIVE_MS) }
                        val candles = OrderBlockSetup.fiveMinute(session?.candles.orEmpty())
                        val quote = AngelLive.newer(angel, session?.quote)
                        val price = quote?.price ?: candles.lastOrNull()?.close
                        if (session == null || price == null) {
                            if (shownCandles < 0) {
                                ui.status.isVisible = true
                                ui.status.text = activity.getString(R.string.ob_chart_failed)
                            }
                        } else {
                            val setup = OrderBlockSetup.setup(candles, price, bullish)
                            val previous = quote?.previousClose?.takeIf { it > 0.0 }
                            moved(price, previous?.let { (price / it - 1.0) * 100.0 } ?: entry.change)
                            if (candles.size != shownCandles || setup != shownSetup) {
                                ui.chart.setData(candles, setup, bullish, price)
                                if (setup != null && setup.zone != shownSetup?.zone) ui.chart.replayIntro()
                            } else {
                                ui.chart.setPrice(price)
                            }
                            shownCandles = candles.size
                            shownSetup = setup
                            showPlan(ui, setup)
                            ui.status.isVisible = setup == null
                            if (setup == null) ui.status.text = activity.getString(R.string.ob_no_block)
                            quote?.at?.takeIf { it > 0L }?.let {
                                val time = CLOCK.format(Instant.ofEpochMilli(it).atZone(MarketClock.INDIA))
                                ui.asOf.text = if (quote === angel) activity.getString(R.string.angel_as_of, time) else time
                            }
                        }
                        ui.liveRow.isVisible = open
                        if (!open) break
                        ui.chart.setRunning(true)
                        ui.liveBar.restart(LIVE_MS)
                        delay(LIVE_MS)
                    }
                } finally {
                    ui.chart.setRunning(false)
                    ui.liveBar.stop()
                }
            }
        }
        dialog.setOnDismissListener {
            job.cancel()
            feed?.cancel()
            flash?.cancel()
            ui.chart.setRunning(false)
            ui.liveBar.stop()
        }
        dialog.show()
    }

    private fun showPrice(ui: SheetOrderBlockChartBinding, price: Double, change: Double, bull: Int, bear: Int) {
        ui.price.text = String.format(Locale.US, "%.2f", price)
        ui.change.text = String.format(Locale.US, "%+.2f%%", change)
        ui.change.setTextColor(if (change >= 0.0) bull else bear)
    }

    private fun showPlan(ui: SheetOrderBlockChartBinding, setup: OrderBlockSetup.Setup?) {
        fun money(value: Double?) = value?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
        // Four "—" say nothing the status line does not; the chart keeps the room until there is a plan to show.
        ui.planBox.isVisible = setup != null
        ui.entryValue.text = money(setup?.entry)
        ui.stopValue.text = money(setup?.stop)
        ui.targetValue.text = money(setup?.target)
        ui.rrValue.text = setup?.rewardRisk?.takeIf { it.isFinite() && it > 0.0 }?.let { String.format(Locale.US, "1:%.1f", it) } ?: "—"
    }
}
