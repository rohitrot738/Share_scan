package com.rohit.share_scan

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlin.math.min

/**
 * The opened share's live Bid/Ask from Angel One ([AngelWatch]): the best bid and ask with their quantities and a
 * "● LIVE" mark, then the day's total buy and sell quantity with a bar of the buyers' share. A tap opens the five best
 * prices each side (price, orders, quantity, a bar for the quantity) and another tap closes them. Without a book it
 * shows one line instead ([showMessage]): the keys hint, connecting, market closed, a failure.
 */
class BidAskView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val mono: Typeface? = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()
    private val label: Typeface? = runCatching { ResourcesCompat.getFont(context, R.font.mukta) }.getOrNull()

    @ColorInt private var textColor = ContextCompat.getColor(context, R.color.text_primary)
    @ColorInt private var mutedColor = ContextCompat.getColor(context, R.color.text_secondary)
    @ColorInt private var bullColor = ContextCompat.getColor(context, R.color.bull)
    @ColorInt private var bearColor = ContextCompat.getColor(context, R.color.bear)
    @ColorInt private var lineColor = ContextCompat.getColor(context, R.color.track)

    private val bidWord = context.getString(R.string.bidask_bid)
    private val askWord = context.getString(R.string.bidask_ask)
    private val liveWord = context.getString(R.string.ob_live)
    private val buyWord = context.getString(R.string.bidask_total_buy)
    private val sellWord = context.getString(R.string.bidask_total_sell)
    private val priceWord = context.getString(R.string.bidask_col_price)
    private val ordersWord = context.getString(R.string.bidask_col_orders)
    private val qtyWord = context.getString(R.string.bidask_col_qty)

    private var message: CharSequence? = null
    @ColorInt private var messageColor = mutedColor
    private var messageLayout: StaticLayout? = null
    private var depth: MarketDepth? = null
    private var live = false

    /** Whether the five prices each side are open; a tap on a book switches it. */
    var expanded = false
        private set

    /** Each text paint's own size, which [scale] shrinks from. Declared before the paints that fill it. */
    private val baseSizes = HashMap<Paint, Float>()
    private val wordPaint = paint(label, 11f)
    private val pricePaint = paint(mono, 14f, bold = true)
    private val qtyPaint = paint(mono, 11f)
    private val livePaint = paint(mono, 10f, bold = true).apply { letterSpacing = 0.08f }
    private val totalWordPaint = paint(label, 11f)
    private val totalPaint = paint(mono, 11f, bold = true)
    private val headPaint = paint(label, 10f)
    private val cellPaint = paint(mono, 12f)
    private val messagePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = label
        textSize = sp(12f)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()

    init {
        isClickable = true
        isFocusable = true
        val ripple = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true) && ripple.resourceId != 0) {
            setBackgroundResource(ripple.resourceId)
        }
        setOnClickListener {
            if (message == null && depth != null) {
                expanded = !expanded
                requestLayout()
                invalidate()
            }
        }
    }

    /** The colours: the detail sheet keeps the app's, the Order Block chart sheet passes its terminal ones. */
    fun setPalette(@ColorInt text: Int, @ColorInt muted: Int, @ColorInt bull: Int, @ColorInt bear: Int, @ColorInt line: Int) {
        textColor = text
        mutedColor = muted
        bullColor = bull
        bearColor = bear
        lineColor = line
        invalidate()
    }

    /** One line in place of the book, in [color]. */
    fun showMessage(text: CharSequence, @ColorInt color: Int) {
        if (message == text && messageColor == color) return
        message = text
        messageColor = color
        messageLayout = null
        expanded = false
        // Only a book opens on a tap.
        isClickable = false
        contentDescription = text
        requestLayout()
        invalidate()
    }

    /** The book ([depth] null until the first snapshot comes), its mark bright while [live]. */
    internal fun showBook(depth: MarketDepth?, live: Boolean) {
        val wasMessage = message != null
        val wasExpanded = expanded
        message = null
        messageLayout = null
        this.depth = depth
        this.live = live
        if (depth == null) expanded = false
        isClickable = depth != null
        val bid = depth?.bids?.firstOrNull()
        val ask = depth?.asks?.firstOrNull()
        contentDescription = context.getString(
            R.string.bidask_desc,
            BidAskFormat.price(bid?.price),
            bid?.let { BidAskFormat.grouped(it.quantity) } ?: "—",
            BidAskFormat.price(ask?.price),
            ask?.let { BidAskFormat.grouped(it.quantity) } ?: "—",
        )
        if (wasMessage || wasExpanded != expanded) requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = max(1, width - paddingLeft - paddingRight)
        val text = message
        val height = if (text != null) {
            messagePaint.color = messageColor
            val layout = messageLayout?.takeIf { it.width == inner } ?: StaticLayout.Builder
                .obtain(text, 0, text.length, messagePaint, inner)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .build()
                .also { messageLayout = it }
            layout.height + dp(6f).toInt()
        } else {
            (dp(ROW1_DP + ROW2_DP) + if (expanded) dp(GAP_DP + HEAD_DP + LEVELS * LEVEL_DP) else 0f).toInt()
        }
        setMeasuredDimension(width, resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        if (message != null) {
            // Laid out in [onMeasure], which a new message always asks for before it is drawn.
            val layout = messageLayout ?: return
            layout.paint.color = messageColor
            canvas.save()
            canvas.translate(paddingLeft.toFloat(), paddingTop + dp(3f))
            layout.draw(canvas)
            canvas.restore()
            return
        }
        val left = paddingLeft.toFloat()
        val right = (width - paddingRight).toFloat()
        var top = paddingTop.toFloat()
        drawQuotes(canvas, left, right, top)
        top += dp(ROW1_DP)
        drawTotals(canvas, left, right, top)
        top += dp(ROW2_DP)
        if (expanded) drawLevels(canvas, left, right, top + dp(GAP_DP))
    }

    /** "Bid ₹812.30 × 1,250 │ Ask ₹812.40 × 980 ● LIVE ▾", shrunk to fit a narrow screen. */
    private fun drawQuotes(canvas: Canvas, left: Float, right: Float, top: Float) {
        val bid = depth?.bids?.firstOrNull()
        val ask = depth?.asks?.firstOrNull()
        val bidPrice = "₹" + BidAskFormat.price(bid?.price)
        val askPrice = "₹" + BidAskFormat.price(ask?.price)
        val bidQty = " × " + (bid?.let { BidAskFormat.grouped(it.quantity) } ?: "—")
        val askQty = " × " + (ask?.let { BidAskFormat.grouped(it.quantity) } ?: "—")
        val chevron = if (depth == null) "" else if (expanded) " ▴" else " ▾"

        scale(1f, wordPaint, pricePaint, qtyPaint, livePaint)
        val dot = dp(3f)
        val markWidth = dot * 2 + dp(4f) + livePaint.measureText(liveWord + chevron)
        val quotesRight = right - markWidth - dp(10f)
        val mid = (left + quotesRight) / 2f
        val gap = dp(8f)
        fun groupWidth(price: String, qty: String, word: String) =
            wordPaint.measureText("$word ") + pricePaint.measureText(price) + qtyPaint.measureText(qty)
        val needed = max(groupWidth(bidPrice, bidQty, bidWord), groupWidth(askPrice, askQty, askWord))
        val room = mid - gap - left
        if (needed > room) scale(max(0.6f, room / needed), wordPaint, pricePaint, qtyPaint, livePaint)

        val baseline = top + dp(ROW1_DP) * 0.68f
        // The bid ends at the divider, the ask starts after it.
        var x = mid - gap - groupWidth(bidPrice, bidQty, bidWord)
        x = text(canvas, "$bidWord ", x, baseline, wordPaint, mutedColor)
        x = text(canvas, bidPrice, x, baseline, pricePaint, bullColor)
        text(canvas, bidQty, x, baseline, qtyPaint, mutedColor)
        fill.color = ColorUtils.setAlphaComponent(mutedColor, 0x66)
        rect.set(mid - dp(0.5f), top + dp(5f), mid + dp(0.5f), top + dp(ROW1_DP) - dp(3f))
        canvas.drawRect(rect, fill)
        x = mid + gap
        x = text(canvas, "$askWord ", x, baseline, wordPaint, mutedColor)
        x = text(canvas, askPrice, x, baseline, pricePaint, bearColor)
        text(canvas, askQty, x, baseline, qtyPaint, mutedColor)

        val markColor = if (live) bullColor else mutedColor
        val markLeft = right - markWidth
        fill.color = markColor
        canvas.drawCircle(markLeft + dot, baseline - livePaint.textSize * 0.36f, dot, fill)
        text(canvas, liveWord + chevron, markLeft + dot * 2 + dp(4f), baseline, livePaint, markColor)
    }

    /** "कुल ख़रीद 1,85,000 ███░░ 1,40,000 कुल बिक्री": the shares waiting each side, and the buyers' share. */
    private fun drawTotals(canvas: Canvas, left: Float, right: Float, top: Float) {
        val book = depth
        val buy = book?.let { BidAskFormat.grouped(it.totalBuy) } ?: "—"
        val sell = book?.let { BidAskFormat.grouped(it.totalSell) } ?: "—"
        scale(1f, totalWordPaint, totalPaint)
        fun sides() = totalWordPaint.measureText("$buyWord ") + totalPaint.measureText(buy) +
            totalPaint.measureText(sell) + totalWordPaint.measureText(" $sellWord")
        val minBar = dp(36f)
        val room = right - left - dp(16f) - minBar
        if (sides() > room) scale(max(0.6f, room / sides()), totalWordPaint, totalPaint)

        val baseline = top + dp(ROW2_DP) * 0.62f
        var x = text(canvas, "$buyWord ", left, baseline, totalWordPaint, mutedColor)
        x = text(canvas, buy, x, baseline, totalPaint, bullColor)
        val sellWidth = totalPaint.measureText(sell) + totalWordPaint.measureText(" $sellWord")
        val sellLeft = right - sellWidth
        val after = text(canvas, sell, sellLeft, baseline, totalPaint, bearColor)
        text(canvas, " $sellWord", after, baseline, totalWordPaint, mutedColor)

        val barLeft = x + dp(8f)
        val barRight = sellLeft - dp(8f)
        if (barRight <= barLeft) return
        val barMid = baseline - totalPaint.textSize * 0.35f
        val half = dp(3f)
        val radius = half
        fill.color = ColorUtils.setAlphaComponent(lineColor, 0xCC)
        rect.set(barLeft, barMid - half, barRight, barMid + half)
        canvas.drawRoundRect(rect, radius, radius, fill)
        val share = book?.let { BidAskFormat.buyShare(it.totalBuy, it.totalSell) } ?: return
        val split = barLeft + (barRight - barLeft) * share
        fill.color = bearColor
        rect.set(barLeft, barMid - half, barRight, barMid + half)
        canvas.drawRoundRect(rect, radius, radius, fill)
        fill.color = bullColor
        canvas.save()
        canvas.clipRect(barLeft, barMid - half, split, barMid + half)
        canvas.drawRoundRect(rect, radius, radius, fill)
        canvas.restore()
    }

    /** The five best prices each side: bids on the left, asks on the right, each with a bar for its quantity. */
    private fun drawLevels(canvas: Canvas, left: Float, right: Float, top: Float) {
        val book = depth ?: return
        val mid = (left + right) / 2f
        val gap = dp(6f)
        val halfWidth = mid - gap - left
        scale(1f, cellPaint, headPaint)
        // Price, orders and quantity need about this much of each half.
        val sample = cellPaint.measureText("00000.00") + cellPaint.measureText("0000") + cellPaint.measureText("00,00,000") + dp(16f)
        if (sample > halfWidth) scale(max(0.6f, halfWidth / sample), cellPaint, headPaint)
        val ordersAt = 0.62f

        val headBase = top + dp(HEAD_DP) * 0.7f
        for ((start, word) in listOf(left to bidWord, mid + gap to askWord)) {
            text(canvas, "$word $priceWord", start, headBase, headPaint, mutedColor)
            textEnd(canvas, ordersWord, start + halfWidth * ordersAt, headBase, headPaint, mutedColor)
            textEnd(canvas, qtyWord, start + halfWidth, headBase, headPaint, mutedColor)
        }

        val most = (book.bids + book.asks).maxOfOrNull { it.quantity } ?: 0L
        var rowTop = top + dp(HEAD_DP)
        for (index in 0 until LEVELS) {
            val baseline = rowTop + dp(LEVEL_DP) * 0.7f
            book.bids.getOrNull(index)?.let { level ->
                val share = BidAskFormat.levelShare(level.quantity, most)
                fill.color = ColorUtils.setAlphaComponent(bullColor, 0x26)
                rect.set(mid - gap - halfWidth * share, rowTop + dp(2f), mid - gap, rowTop + dp(LEVEL_DP) - dp(2f))
                canvas.drawRect(rect, fill)
                text(canvas, BidAskFormat.price(level.price), left, baseline, cellPaint, bullColor)
                textEnd(canvas, level.orders.toString(), left + halfWidth * ordersAt, baseline, cellPaint, mutedColor)
                textEnd(canvas, BidAskFormat.grouped(level.quantity), left + halfWidth, baseline, cellPaint, textColor)
            }
            book.asks.getOrNull(index)?.let { level ->
                val share = BidAskFormat.levelShare(level.quantity, most)
                val start = mid + gap
                fill.color = ColorUtils.setAlphaComponent(bearColor, 0x26)
                rect.set(start, rowTop + dp(2f), start + halfWidth * share, rowTop + dp(LEVEL_DP) - dp(2f))
                canvas.drawRect(rect, fill)
                text(canvas, BidAskFormat.price(level.price), start, baseline, cellPaint, bearColor)
                textEnd(canvas, level.orders.toString(), start + halfWidth * ordersAt, baseline, cellPaint, mutedColor)
                textEnd(canvas, BidAskFormat.grouped(level.quantity), start + halfWidth, baseline, cellPaint, textColor)
            }
            rowTop += dp(LEVEL_DP)
        }
    }

    /** Draws [value] from [x] and returns where it ends. */
    private fun text(canvas: Canvas, value: String, x: Float, baseline: Float, paint: Paint, @ColorInt color: Int): Float {
        paint.color = color
        canvas.drawText(value, x, baseline, paint)
        return x + paint.measureText(value)
    }

    /** Draws [value] so it ends at [end]. */
    private fun textEnd(canvas: Canvas, value: String, end: Float, baseline: Float, paint: Paint, @ColorInt color: Int) {
        paint.color = color
        canvas.drawText(value, end - paint.measureText(value), baseline, paint)
    }

    private fun paint(face: Typeface?, size: Float, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = if (bold) Typeface.create(face, Typeface.BOLD) else face
        textSize = sp(size)
    }.also { baseSizes[it] = sp(size) }

    /** Sets each of [paints] to [factor] of its own size. */
    private fun scale(factor: Float, vararg paints: Paint) {
        for (paint in paints) paint.textSize = (baseSizes[paint] ?: paint.textSize) * min(1f, factor)
    }

    private fun dp(value: Float) = value * density

    private fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private companion object {
        const val ROW1_DP = 26f
        const val ROW2_DP = 20f
        const val GAP_DP = 6f
        const val HEAD_DP = 18f
        const val LEVEL_DP = 20f
        const val LEVELS = 5
    }
}
