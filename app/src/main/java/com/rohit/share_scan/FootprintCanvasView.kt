package com.rohit.share_scan

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import java.math.BigDecimal
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The footprint: for each candle, its selling volume price by price in a red column on the left, its buying volume
 * in a green column on the right (the deeper the colour, the more volume), its candle between them, its POC (the
 * price with the most volume) in a yellow box, and above it the candle's time, volume, delta (buying − selling) and
 * cumulative delta. Prices run down a column on the left that stays put while the candles scroll sideways ([panel]).
 * Bars come in rows of one size ([OrderFlowBars.rebin]).
 */
internal class FootprintCanvasView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity
    private fun dp(value: Float) = value * density

    private val axisWidth = dp(58f)
    private val cellWidth = dp(58f)
    private val candleWidth = dp(16f)
    private val barGap = dp(14f)
    private val barWidth = cellWidth * 2 + candleWidth + barGap
    private val headerHeight = dp(64f)
    private val rowHeight = dp(22f)

    private val sell = ContextCompat.getColor(context, R.color.bear)
    private val buy = ContextCompat.getColor(context, R.color.bull)
    private val muted = ContextCompat.getColor(context, R.color.text_secondary)
    private val primary = ContextCompat.getColor(context, R.color.text_primary)
    /** The sheet's own colour, behind the price column. */
    private val backdrop = ColorUtils.setAlphaComponent(
        MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.BLACK),
        255,
    )

    private val cell = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val poc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(245, 190, 65)
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val time = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Asia/Kolkata"))

    private var bars: List<OrderFlowBar> = emptyList()
    private var cumulative: List<Long> = emptyList()
    /** Every row from the highest to the lowest, [step] apart. */
    private var rows: List<BigDecimal> = emptyList()
    private var step: BigDecimal = OrderFlowBars.TICK
    private var largest = 1L
    /** The first [estimateCount] bars are the Yahoo estimate, drawn faint; with [live], the rest came from Angel One. */
    private var estimateCount = 0
    private var live = false
    private val estimateTag = context.getString(R.string.orderflow_estimate_tag)

    /** How far the candles are scrolled; the price column is drawn there, so it stays in view. */
    var stickyX = 0
        set(value) {
            field = value
            invalidate()
        }

    /**
     * [value]'s levels must already be in rows of [rowStep] ([OrderFlowBars.rebin]). The first [estimateCount] bars
     * are estimates, drawn faint with "अनुमान" for their Cum Δ; when [liveFeed], the first bar after them is marked LIVE.
     */
    fun setBars(
        value: List<OrderFlowBar>,
        rowStep: BigDecimal,
        cumulativeDeltas: List<Long> = OrderFlowBars.cumulativeDeltas(value),
        estimateCount: Int = 0,
        liveFeed: Boolean = false,
    ) {
        bars = value
        cumulative = cumulativeDeltas
        step = rowStep
        this.estimateCount = estimateCount
        live = liveFeed
        val prices = value.flatMap { bar -> listOfNotNull(bar.high, bar.low) + bar.levels.keys }.map { OrderFlowBars.row(it, rowStep) }
        rows = if (prices.isEmpty()) emptyList() else generateSequence(prices.max()) { (it - rowStep).takeIf { next -> next >= prices.min() } }.toList()
        largest = max(1L, value.flatMap { bar -> bar.levels.values.flatMap { listOf(it.bidVolume, it.askVolume) } }.maxOrNull() ?: 1L)
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = (axisWidth + bars.size * barWidth + barGap).toInt()
        val height = (headerHeight + rows.size * rowHeight + dp(8f)).toInt()
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bars.isEmpty() || rows.isEmpty()) return
        bars.forEachIndexed { index, bar ->
            val left = axisWidth + index * barWidth
            val delta = cumulative.getOrElse(index) { 0L }
            if (index < estimateCount) {
                // The estimate, faint: everything drawn into a layer that is put down at 40% opacity.
                val layer = canvas.saveLayerAlpha(left, 0f, left + barWidth, height.toFloat(), ESTIMATE_ALPHA)
                drawBar(canvas, bar, delta, left, estimate = true, firstLive = false)
                canvas.restoreToCount(layer)
            } else {
                val firstLive = live && index == estimateCount
                if (firstLive && index > 0) {
                    line.color = buy
                    line.strokeWidth = dp(1.5f)
                    canvas.drawLine(left - barGap / 2f, dp(4f), left - barGap / 2f, height.toFloat(), line)
                }
                drawBar(canvas, bar, delta, left, estimate = false, firstLive = firstLive)
            }
        }
        drawAxis(canvas)
    }

    private fun rowTop(price: BigDecimal): Float {
        val index = rows.indexOfFirst { it.compareTo(price) == 0 }.coerceAtLeast(0)
        return headerHeight + index * rowHeight
    }

    private fun drawBar(canvas: Canvas, bar: OrderFlowBar, cumulativeDelta: Long, left: Float, estimate: Boolean, firstLive: Boolean) {
        val centre = left + cellWidth + candleWidth / 2f
        // The header: time, volume, delta and cumulative delta.
        label.textSize = 9f * scaled
        label.color = if (firstLive) buy else muted
        canvas.drawText(if (firstLive) "● LIVE ${time.format(bar.start)}" else time.format(bar.start), centre, dp(13f), label)
        label.color = primary
        label.textSize = 9.5f * scaled
        canvas.drawText("Vol ${compact(bar.totalVolume)}", centre, dp(28f), label)
        label.color = if (bar.delta >= 0) buy else sell
        canvas.drawText("Δ ${signed(bar.delta)}", centre, dp(42f), label)
        if (estimate) {
            label.color = muted
            canvas.drawText(estimateTag, centre, dp(56f), label)
        } else {
            label.color = if (cumulativeDelta >= 0) buy else sell
            canvas.drawText("Cum Δ ${signed(cumulativeDelta)}", centre, dp(56f), label)
        }

        // The cells, from the candle's high to its low.
        val prices = bar.levels.keys
        val top = OrderFlowBars.row(bar.high ?: prices.max(), step)
        val bottom = OrderFlowBars.row(bar.low ?: prices.min(), step)
        val pocPrice = bar.poc
        label.textSize = 9.5f * scaled
        rows.filter { it <= top && it >= bottom }.forEach { price ->
            val level = bar.levels[price]
            val y = rowTop(price)
            val sellRect = RectF(left, y + dp(1f), left + cellWidth, y + rowHeight - dp(1f))
            val buyRect = RectF(left + cellWidth + candleWidth, y + dp(1f), left + cellWidth * 2 + candleWidth, y + rowHeight - dp(1f))
            drawCell(canvas, sellRect, level?.bidVolume ?: 0L, sell)
            drawCell(canvas, buyRect, level?.askVolume ?: 0L, buy)
            if (pocPrice != null && pocPrice.compareTo(price) == 0) {
                canvas.drawRect(RectF(sellRect.left, sellRect.top, buyRect.right, buyRect.bottom), poc)
            }
        }

        // The candle between the columns.
        val open = bar.open
        val close = bar.close
        val high = bar.high
        val low = bar.low
        if (open != null && close != null && high != null && low != null) {
            val up = close >= open
            line.color = if (up) buy else sell
            line.strokeWidth = dp(1.5f)
            fun y(price: BigDecimal) = rowTop(OrderFlowBars.row(price, step)) + rowHeight / 2f
            canvas.drawLine(centre, y(high), centre, y(low), line)
            val bodyTop = y(if (up) close else open)
            val bodyBottom = y(if (up) open else close)
            canvas.drawRect(centre - dp(4f), bodyTop - dp(3f), centre + dp(4f), max(bodyBottom, bodyTop) + dp(3f), line)
        }
    }

    private fun drawCell(canvas: Canvas, rect: RectF, volume: Long, color: Int) {
        val strength = sqrt(volume.toDouble() / largest).toFloat()
        cell.color = color
        cell.alpha = (28 + 200 * strength).toInt().coerceIn(28, 228)
        canvas.drawRect(rect, cell)
        label.color = if (strength > 0.45f) Color.WHITE else primary // on a coloured fill
        canvas.drawText(compact(volume), rect.centerX(), rect.centerY() + label.textSize * 0.35f, label)
    }

    private fun drawAxis(canvas: Canvas) {
        val x = stickyX.toFloat()
        // Solid, so the candles scrolled under it do not show through.
        cell.color = backdrop
        cell.alpha = 255
        canvas.drawRect(x, 0f, x + axisWidth - dp(4f), height.toFloat(), cell)
        label.textSize = 9f * scaled
        label.color = muted
        label.textAlign = Paint.Align.RIGHT
        val every = if (rows.size > 20) 2 else 1
        rows.forEachIndexed { index, price ->
            if (index % every != 0) return@forEachIndexed
            val y = headerHeight + index * rowHeight + rowHeight / 2f + label.textSize * 0.35f
            canvas.drawText(price.setScale(2).toPlainString(), x + axisWidth - dp(8f), y, label)
        }
        label.textAlign = Paint.Align.CENTER
    }

    companion object {
        /** The estimate bars' opacity in live mode, out of 255. */
        private const val ESTIMATE_ALPHA = 105

        /** Shares in short: 650, 15.0K, 1.25L, 2.10Cr. */
        fun compact(value: Long): String {
            val v = abs(value).toDouble()
            return when {
                v >= 10_000_000 -> String.format(Locale.US, "%.2fCr", v / 10_000_000)
                v >= 100_000 -> String.format(Locale.US, "%.2fL", v / 100_000)
                v >= 1_000 -> String.format(Locale.US, "%.1fK", v / 1_000)
                else -> v.toLong().toString()
            }
        }

        /** [compact] with its sign: +1.9K, −97.6K. */
        fun signed(value: Long): String = when {
            value > 0 -> "+" + compact(value)
            value < 0 -> "−" + compact(value)
            else -> "0"
        }

        /**
         * The footprint of [bars] (in rows of [step]; [cumulativeDeltas] one for each, from the session's open) in a
         * sideways scroll that starts at the latest candle, its price column staying in view.
         */
        fun panel(
            context: Context,
            bars: List<OrderFlowBar>,
            step: BigDecimal,
            cumulativeDeltas: List<Long> = OrderFlowBars.cumulativeDeltas(bars),
            description: String,
            estimateCount: Int = 0,
            liveFeed: Boolean = false,
        ): HorizontalScrollView {
            val chart = FootprintCanvasView(context).apply {
                setBars(bars, step, cumulativeDeltas, estimateCount, liveFeed)
                contentDescription = description
            }
            return HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                isFillViewport = false
                addView(chart, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                setOnScrollChangeListener { _, x, _, _, _ -> chart.stickyX = x }
                post { fullScroll(View.FOCUS_RIGHT) }
            }
        }
    }
}
