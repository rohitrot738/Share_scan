package com.rohit.share_scan

import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.rohit.share_scan.databinding.SheetListBinding
import java.util.Locale
import kotlin.math.abs

/**
 * Menu → Footprint और Order Flow. On top, the shares whose live footprint Angel One draws ([live], [FootprintPicks]):
 * a tap opens the share's page on its Order Flow tab, which in market hours takes Angel One's feed (or, without keys,
 * says where to add them, [onAngel]). Below, the footprint and order-flow views over a user-imported trade file.
 */
internal class OrderFlowSheet(
    private val activity: AppCompatActivity,
    private val dataset: OrderFlowDataset?,
    private val onImport: () -> Unit,
    private val onBack: (() -> Unit)?,
    private val live: FootprintPicks.Groups<ScanResult> = FootprintPicks.Groups(emptyList(), emptyList()),
    private val onPick: (ScanResult) -> Unit = {},
    private val onAngel: () -> Unit = {},
) {
    private val ui = SheetListBinding.inflate(activity.layoutInflater)
    private var scannerTab = false
    private var selectedSymbol = dataset?.symbols?.firstOrNull()

    fun show(): BottomSheetDialog {
        ui.sheetTopBar.sheetTitle.setText(R.string.orderflow_title)
        ui.listSubtitle.setText(R.string.orderflow_subtitle)
        render()
        return activity.showSheet(ui.root, ui.sheetTopBar, onBack, fullHeight = true)
    }

    private fun render() {
        val content = ui.listItems
        content.removeAllViews()
        renderLive(content)
        content.addView(text(activity.getString(R.string.orderflow_csv_title), 16f, true), matchWrap())
        val actions = row()
        actions.addView(button(activity.getString(R.string.orderflow_import), onImport))
        content.addView(actions, matchWrap())

        val status = text(
            if (dataset == null) activity.getString(R.string.orderflow_feed_unavailable)
            else activity.getString(R.string.orderflow_loaded, dataset.sourceName, dataset.symbols.size, dataset.tradeCount),
            13f,
        )
        status.setTextColor(ContextCompat.getColor(activity, if (dataset == null) R.color.warn else R.color.text_secondary))
        status.setPadding(dp(14), dp(10), dp(14), dp(10))
        content.addView(status, matchWrap())

        val tabs = row()
        tabs.addView(button(activity.getString(R.string.orderflow_tab_footprint), { scannerTab = false; render() }, !scannerTab))
        tabs.addView(button(activity.getString(R.string.orderflow_tab_scanner), { scannerTab = true; render() }, scannerTab))
        content.addView(tabs, matchWrap())

        if (dataset == null) {
            content.addView(text(activity.getString(R.string.orderflow_empty_title), 18f, true), matchWrap())
            content.addView(text(activity.getString(R.string.orderflow_empty_body), 14f), matchWrap())
            content.addView(text("CSV columns: symbol,timestamp,price,quantity,aggressor,trade_id", 12f), matchWrap())
            return
        }
        if (scannerTab) renderScanner(content) else renderFootprint(content)
    }

    /** The live part: what Angel One gives now, and the starred shares and the scan's top as buttons. */
    private fun renderLive(content: LinearLayout) {
        content.addView(text(activity.getString(R.string.orderflow_live_title), 16f, true), matchWrap())
        val keys = AngelVault.isSaved(activity)
        val status = when {
            !keys -> R.string.orderflow_live_no_keys
            MarketClock.isOpen(MarketClock.now()) -> R.string.orderflow_live_pick
            else -> R.string.orderflow_live_closed
        }
        content.addView(text(activity.getString(status), 13f), matchWrap())
        if (!keys) {
            val add = row()
            add.addView(button(activity.getString(R.string.orderflow_live_add_keys), onAngel))
            content.addView(add, matchWrap())
        }
        fun group(title: Int, shares: List<ScanResult>) {
            if (shares.isEmpty()) return
            content.addView(text(activity.getString(title), 13f, true), matchWrap())
            val scroll = HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false }
            val choices = row()
            shares.forEach { stock -> choices.addView(button(stock.symbol, { onPick(stock) })) }
            scroll.addView(choices)
            content.addView(scroll, matchWrap())
        }
        group(R.string.orderflow_live_starred, live.starred)
        group(R.string.orderflow_live_top, live.top)
        if (live.starred.isEmpty() && live.top.isEmpty()) {
            content.addView(text(activity.getString(R.string.orderflow_live_none), 13f), matchWrap())
        }
    }

    private fun renderFootprint(content: LinearLayout) {
        val data = dataset ?: return
        val symbols = data.symbols
        val currentSymbol = selectedSymbol
        if (currentSymbol == null || currentSymbol !in symbols) selectedSymbol = symbols.firstOrNull()
        val picker = HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false }
        val choices = row()
        symbols.take(80).forEach { symbol ->
            choices.addView(button(symbol, { selectedSymbol = symbol; render() }, selectedSymbol == symbol))
        }
        picker.addView(choices)
        content.addView(picker, matchWrap())

        val bars = selectedSymbol?.let(data.barsBySymbol::get).orEmpty()
        val latest = bars.lastOrNull()
        content.addView(
            text(
                if (latest == null) activity.getString(R.string.orderflow_no_trades)
                else activity.getString(
                    R.string.orderflow_chart_summary,
                    latest.delta,
                    String.format(Locale.US, "%+.1f%%", latest.deltaPercent),
                    latest.totalVolume,
                    latest.poc?.stripTrailingZeros()?.toPlainString() ?: "—",
                ),
                14f,
                true,
            ),
            matchWrap(),
        )
        if (bars.isNotEmpty()) {
            val shown = bars.takeLast(12)
            val step = OrderFlowBars.rowStep(shown)
            val chart = FootprintCanvasView.panel(
                activity,
                OrderFlowBars.rebin(shown, step),
                step,
                OrderFlowBars.cumulativeDeltas(bars).takeLast(shown.size),
                activity.getString(R.string.orderflow_read_note),
            )
            content.addView(chart, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        content.addView(
            text(activity.getString(R.string.orderflow_chart_note), 12f),
            matchWrap(),
        )
    }

    private fun renderScanner(content: LinearLayout) {
        val data = dataset ?: return
        content.addView(text(activity.getString(R.string.orderflow_scanner_source), 13f, true), matchWrap())
        val ranked = data.barsBySymbol.mapNotNull { (symbol, bars) -> bars.lastOrNull()?.let { symbol to it } }
            .sortedByDescending { abs(it.second.deltaPercent) }
        ranked.forEachIndexed { index, (symbol, bar) ->
            val side = when {
                bar.delta > 0 -> "BUY +"
                bar.delta < 0 -> "SELL −"
                else -> "BALANCED"
            }
            val line = text(
                String.format(
                    Locale.US,
                    "%02d  %-14s  %s  %+.1f%%   Δ %d   Vol %d",
                    index + 1, symbol.take(14), side, bar.deltaPercent, bar.delta, bar.totalVolume,
                ),
                13f,
                index == 0,
            )
            line.setPadding(dp(10), dp(12), dp(8), dp(12))
            content.addView(line, matchWrap())
        }
        if (ranked.isEmpty()) content.addView(text(activity.getString(R.string.orderflow_no_trades), 14f), matchWrap())
    }

    private fun row() = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    /** Outlined and checkable, as the Order Flow tab's minute buttons: the picked one is filled, in every theme. */
    private fun button(label: String, action: () -> Unit, selected: Boolean = false) =
        MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            isCheckable = true
            isChecked = selected
            setOnClickListener {
                // The sheet redraws with the new pick; until then the button keeps its state.
                isChecked = selected
                action()
            }
        }

    private fun text(value: String, size: Float, bold: Boolean = false) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(8), dp(6), dp(8), dp(6))
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { bottomMargin = dp(8) }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
