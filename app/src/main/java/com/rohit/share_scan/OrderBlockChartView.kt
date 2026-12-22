package com.rohit.share_scan

import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.AnimationUtils
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import com.rohit.share_scan.IntradayPlan.Candle
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * The Order Block sheet's chart: today's 5-minute candles in the dark terminal look, with the setup
 * ([OrderBlockSetup.Setup]) drawn over them. Prices sit on the left, times along the bottom; the zone is a band from
 * the block's candle to the right edge, resistance and support thin dashed lines, liquidity an amber dashed line, the
 * day's other blocks faint boxes, and the last price a dot with a dotted line to its tag at the right edge.
 *
 * Four moves, none of which ever moves a price (only [setPrice], with a real price, does):
 * - the price tag flashes green (up) or red (down) for 0.9 s on a new price, and a ring pings out of the dot;
 * - on [replayIntro] the zone draws in from the left over 1.2 s, its label fading in from 0.9 s, then a shimmer
 *   passes through it every 4.2 s;
 * - the liquidity dashes march left one dash every 1.6 s while a spark runs along the line.
 *
 * The loops (ring, shimmer, dashes, spark) run only between [setRunning] true and false, while the view is attached and
 * visible; the intro and a flash play once either way. With animations off in the system settings everything is drawn
 * in its end state. One [TimeAnimator] drives every move; geometry is built only in [setData], [setPrice] and on a size
 * change, never in [onDraw]. Callers set the content description.
 */
class OrderBlockChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** A level line's label, placed for the current size. */
    private class Label(val text: String, val pill: RectF, val textX: Float, val baseline: Float, @ColorInt val color: Int)

    private var candles: List<Candle> = emptyList()
    private var setup: OrderBlockSetup.Setup? = null
    private var bullish = true
    private var price = Double.NaN

    private val density = resources.displayMetrics.density
    private val mono: Typeface? = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()

    @ColorInt private val bull = ContextCompat.getColor(context, R.color.terminal_bull)
    @ColorInt private val bear = ContextCompat.getColor(context, R.color.terminal_bear)
    @ColorInt private val teal = ContextCompat.getColor(context, R.color.terminal_teal)
    @ColorInt private val amber = ContextCompat.getColor(context, R.color.terminal_amber)
    @ColorInt private val line = ContextCompat.getColor(context, R.color.terminal_line)
    @ColorInt private val muted = ContextCompat.getColor(context, R.color.terminal_muted)
    @ColorInt private val card = ContextCompat.getColor(context, R.color.terminal_card)
    @ColorInt private val ink = ContextCompat.getColor(context, R.color.terminal_bg)
    /** Shimmer, sparks and flashes: white on the dark terminal, Horizon's text colour by day ([scanInk]). */
    @ColorInt private val glow = context.scanInk()

    // Geometry, built in layoutChart().
    private var plotLeft = 0f
    private var plotRight = 0f
    private var plotTop = 0f
    private var plotBottom = 0f
    private var bodyHalf = 0f
    private var wickX = FloatArray(0)
    private var wickTop = FloatArray(0)
    private var wickBottom = FloatArray(0)
    private var bodyTop = FloatArray(0)
    private var bodyBottom = FloatArray(0)
    private var rising = BooleanArray(0)
    private val gridYs = ArrayList<Float>()
    private val gridTexts = ArrayList<String>()
    private val timeXs = ArrayList<Float>()
    private val timeTexts = ArrayList<String>()
    private var timeBaseline = 0f
    private var gridTextShift = 0f
    private val earlierBoxes = ArrayList<RectF>()
    private val earlierBullish = ArrayList<Boolean>()
    private val zoneRect = RectF()
    private var hasZone = false
    private var zoneText = ""
    private var zoneTextX = 0f
    private var zoneBaseline = 0f
    private val levelPath = Path()
    private val liquidityPath = Path()
    private var liquidityY = Float.NaN
    private val labels = ArrayList<Label>()
    private val nowPath = Path()
    private var dotX = Float.NaN
    private var dotY = Float.NaN
    private val tag = RectF()
    private var tagText = ""
    private var tagBaseline = 0f
    @ColorInt private var tagColor = bull
    private var shimmerBand = 0f

    // Animation state.
    private var looping = false
    private var shown = true
    private var introAt = 0L
    private var introPending = false
    private var flashAt = 0L
    private var flashUp = true
    private val ticker = TimeAnimator().apply { setTimeListener { _, _, _ -> onTick() } }
    private val shimmerMatrix = Matrix()

    private val dash = dp(5f)
    private val gap = dp(4f)
    private val marchEffects = Array(MARCH_STEPS) { i -> DashPathEffect(floatArrayOf(dash, gap), (dash + gap) * i / MARCH_STEPS) }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(0.75f)
        color = line
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(9f)
        typeface = mono
        color = muted
        fontFeatureSettings = "tnum"
    }
    private val wickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val boxEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val levelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = teal
        pathEffect = DashPathEffect(floatArrayOf(dash, gap), 0f)
    }
    private val liquidityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.25f)
        color = amber
        pathEffect = marchEffects[0]
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(9.5f)
        typeface = mono
        fontFeatureSettings = "tnum"
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.25f)
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(dp(0.1f), dp(3.5f)), 0f)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val tagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(9.5f)
        typeface = Typeface.create(mono, Typeface.BOLD)
        fontFeatureSettings = "tnum"
        color = ink
    }

    /**
     * Shows today's 5-minute [candles] (the last one still forming), the [setup] (or none) for a [bullish] or bearish
     * board, and the last [price], folded into the forming candle. A price that differs from the one shown flashes the
     * tag; the zone's draw-in waits for [replayIntro].
     */
    fun setData(candles: List<Candle>, setup: OrderBlockSetup.Setup?, bullish: Boolean, price: Double) {
        this.candles = candles.filter { it.low > 0.0 && it.high.isFinite() && it.low.isFinite() }
        this.setup = setup
        this.bullish = bullish
        takePrice(if (price.isFinite() && price > 0.0) price else this.candles.lastOrNull()?.close ?: Double.NaN)
        formLast()
        layoutChart()
        invalidate()
    }

    /** A new real price: moves the dot, the now-line and the forming candle, and flashes the tag when it changed. */
    fun setPrice(price: Double) {
        if (!price.isFinite() || price <= 0.0) return
        takePrice(price)
        formLast()
        layoutChart()
        invalidate()
    }

    /** Takes [next] as the last price; a real change from an earlier price flashes the tag. */
    private fun takePrice(next: Double) {
        val before = price
        price = next
        if (before.isFinite() && next.isFinite() && next != before && ValueAnimator.areAnimatorsEnabled()) {
            flashAt = now()
            flashUp = next > before
            startTicker()
        }
    }

    /** Starts ([running] true) or stops the looping moves; the screen's market-hours and visibility loop calls it. */
    fun setRunning(running: Boolean) {
        looping = running
        if (running) startTicker() else stopTickerWhenIdle()
        invalidate()
    }

    /** Draws the zone in from the left and fades its label in, once; drawn at once with animations off. */
    fun replayIntro() {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            introAt = 0L
            introPending = false
        } else if (isAttachedToWindow) {
            introAt = now()
            introPending = false
            startTicker()
        } else {
            introPending = true
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val measuredWidth = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val desiredHeight = dp(DEFAULT_HEIGHT_DP).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(measuredWidth, resolveSize(desiredHeight, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutChart()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (introPending) replayIntro() else startTicker()
    }

    override fun onDetachedFromWindow() {
        ticker.cancel()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        if (isVisible) startTicker() else ticker.cancel()
    }

    private fun now(): Long = AnimationUtils.currentAnimationTimeMillis()

    private fun introRunning(now: Long) = introAt != 0L && now - introAt < INTRO_MS + LABEL_FADE_MS

    private fun flashRunning(now: Long) = flashAt != 0L && now - flashAt < FLASH_MS

    private fun startTicker() {
        val now = now()
        val wanted = looping || introRunning(now) || flashRunning(now)
        if (wanted && shown && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled() && !ticker.isStarted) ticker.start()
    }

    private fun stopTickerWhenIdle() {
        val now = now()
        if (!looping && !introRunning(now) && !flashRunning(now)) ticker.cancel()
    }

    private fun onTick() {
        stopTickerWhenIdle()
        postInvalidateOnAnimation()
    }

    /** Folds the last price into the forming (last) candle. */
    private fun formLast() {
        val last = candles.lastOrNull() ?: return
        if (!price.isFinite()) return
        candles = candles.dropLast(1) + last.copy(close = price, high = max(last.high, price), low = min(last.low, price))
    }

    /** Builds every position, path and label for the current size and data; nothing is allocated in onDraw. */
    private fun layoutChart() {
        gridYs.clear()
        gridTexts.clear()
        timeXs.clear()
        timeTexts.clear()
        earlierBoxes.clear()
        earlierBullish.clear()
        labels.clear()
        levelPath.reset()
        liquidityPath.reset()
        nowPath.reset()
        hasZone = false
        liquidityY = Float.NaN
        dotX = Float.NaN
        wickX = FloatArray(0)
        if (width == 0 || height == 0 || candles.isEmpty()) return

        val setup = setup
        val values = ArrayList<Double>(candles.size * 2 + 8)
        candles.forEach { values += it.high; values += it.low }
        if (price.isFinite()) values += price
        if (setup != null) {
            values += setup.zone.low
            values += setup.zone.high
            values += setup.stop
            listOfNotNull(setup.resistance, setup.support, setup.liquidity).forEach { values += it }
        }
        val highest = values.max()
        val lowest = values.min()
        val middle = (highest + lowest) / 2.0
        val half = max((highest - lowest) / 2.0, middle * 0.002) * 1.08
        val low = middle - half
        val range = 2.0 * half

        // Grid prices at a round step, about four lines.
        val step = niceStep(range / 4.0)
        val decimals = decimalsOf(step)
        var level = ceil(low / step) * step
        val gridValues = ArrayList<Double>()
        while (level <= low + range) {
            gridValues += level
            gridTexts += String.format(Locale.US, "%.${decimals}f", level)
            level += step
        }
        val axisMetrics = axisPaint.fontMetrics
        val axisHeight = axisMetrics.descent - axisMetrics.ascent
        gridTextShift = -axisMetrics.ascent / 2 - dp(1f)
        val leftGutter = (gridTexts.maxOfOrNull { axisPaint.measureText(it) } ?: 0f) + dp(6f)
        tagText = priceText(if (price.isFinite()) price else candles.last().close)
        val rightGutter = tagTextPaint.measureText(tagText) + dp(12f)

        plotLeft = paddingLeft + leftGutter
        plotRight = width - paddingRight - rightGutter
        plotTop = paddingTop + dp(6f)
        plotBottom = height - paddingBottom - axisHeight - dp(6f)
        timeBaseline = height - paddingBottom - axisMetrics.descent
        if (plotRight - plotLeft < dp(60f) || plotBottom - plotTop < dp(60f)) return

        fun yOf(value: Double): Float = plotBottom - ((value - low) / range).toFloat() * (plotBottom - plotTop)
        gridValues.forEach { gridYs += yOf(it) }

        // Candles: one slot each, a few empty slots on the right for the now-line, never fewer than MIN_SLOTS.
        val slots = max(candles.size + RIGHT_SLOTS, MIN_SLOTS)
        val slot = (plotRight - plotLeft) / slots
        bodyHalf = (slot * 0.35f).coerceIn(dp(0.75f), dp(4f))
        val count = candles.size
        wickX = FloatArray(count)
        wickTop = FloatArray(count)
        wickBottom = FloatArray(count)
        bodyTop = FloatArray(count)
        bodyBottom = FloatArray(count)
        rising = BooleanArray(count)
        candles.forEachIndexed { i, candle ->
            wickX[i] = plotLeft + slot * (i + 0.5f)
            wickTop[i] = yOf(candle.high)
            wickBottom[i] = yOf(candle.low)
            val open = yOf(candle.open)
            val close = yOf(candle.close)
            rising[i] = candle.close >= candle.open
            bodyTop[i] = min(open, close)
            bodyBottom[i] = max(max(open, close), min(open, close) + dp(1f))
        }

        // Times: the first candle and every full hour, skipping one that would run into the last.
        var lastRight = Float.NEGATIVE_INFINITY
        candles.forEachIndexed { i, candle ->
            val time = Instant.ofEpochSecond(candle.at).atZone(MarketClock.INDIA)
            if (i != 0 && time.minute != 0) return@forEachIndexed
            val text = TIME.format(time)
            val textWidth = axisPaint.measureText(text)
            val left = wickX[i] - textWidth / 2
            if (left < lastRight + dp(6f) || wickX[i] + textWidth / 2 > width - paddingRight) return@forEachIndexed
            timeXs += wickX[i]
            timeTexts += text
            lastRight = left + textWidth
        }

        fun xOfCandle(at: Long): Float {
            val index = candles.indexOfFirst { it.at == at }
            return if (index < 0) plotLeft else wickX[index] - slot / 2
        }

        val labelMetrics = labelPaint.fontMetrics
        val labelHeight = labelMetrics.descent - labelMetrics.ascent
        if (setup != null) {
            for (block in setup.earlier) {
                val left = xOfCandle(block.at)
                val right = if (block.open) plotRight else min(plotRight, left + slot * EARLIER_SLOTS)
                earlierBoxes += RectF(left, yOf(block.high), right, max(yOf(block.low), yOf(block.high) + dp(1f)))
                earlierBullish += block.kind.bullish
            }
            hasZone = true
            zoneRect.set(xOfCandle(setup.zone.at), yOf(setup.zone.high), plotRight, max(yOf(setup.zone.low), yOf(setup.zone.high) + dp(2f)))
            zoneText = context.getString(if (bullish) R.string.ob_chart_zone_bull else R.string.ob_chart_zone_bear)
            val zoneTextWidth = labelPaint.measureText(zoneText)
            zoneTextX = min(zoneRect.left + dp(4f), plotRight - zoneTextWidth - dp(4f))
            zoneBaseline = if (zoneRect.height() >= labelHeight + dp(2f)) {
                zoneRect.centerY() - (labelMetrics.ascent + labelMetrics.descent) / 2
            } else {
                zoneRect.top - dp(3f) - labelMetrics.descent
            }
            shimmerBand = max(dp(40f), zoneRect.width() * 0.25f)
            shimmerPaint.shader = LinearGradient(
                0f, 0f, shimmerBand, 0f,
                intArrayOf(Color.TRANSPARENT, ColorUtils.setAlphaComponent(glow, 0x38), Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )

            fun placeLabel(value: Double, text: String, @ColorInt color: Int) {
                val y = yOf(value)
                val textWidth = labelPaint.measureText(text)
                val pad = dp(3f)
                for (above in listOf(true, false)) {
                    val baseline = if (above) y - pad - labelMetrics.descent - dp(1f) else y + pad - labelMetrics.ascent + dp(1f)
                    val pill = RectF(
                        plotLeft + dp(2f), baseline + labelMetrics.ascent - pad / 2,
                        plotLeft + dp(2f) + textWidth + 2 * pad, baseline + labelMetrics.descent + pad / 2,
                    )
                    if (pill.top < plotTop || pill.bottom > plotBottom) continue
                    if (labels.any { RectF.intersects(it.pill, pill) }) continue
                    labels += Label(text, pill, pill.left + pad, baseline, color)
                    return
                }
            }

            setup.resistance?.let { value ->
                val y = yOf(value)
                levelPath.moveTo(plotLeft, y)
                levelPath.lineTo(plotRight, y)
                placeLabel(value, context.getString(R.string.ob_chart_resistance, priceText(value)), teal)
            }
            setup.support?.let { value ->
                val y = yOf(value)
                levelPath.moveTo(plotLeft, y)
                levelPath.lineTo(plotRight, y)
                placeLabel(value, context.getString(R.string.ob_chart_support, priceText(value)), teal)
            }
            setup.liquidity?.let { value ->
                liquidityY = yOf(value)
                liquidityPath.moveTo(plotLeft, liquidityY)
                liquidityPath.lineTo(plotRight, liquidityY)
                placeLabel(value, context.getString(R.string.ob_chart_liquidity, priceText(value)), amber)
            }
        }

        // The dot on the forming candle at the last price, a dotted line to the tag in the right gutter.
        val last = price.takeIf { it.isFinite() } ?: candles.last().close
        dotX = wickX[count - 1]
        dotY = yOf(last)
        nowPath.moveTo(dotX, dotY)
        nowPath.lineTo(plotRight, dotY)
        tagColor = if (last >= candles.first().open) bull else bear
        val tagHalf = (axisHeight + dp(4f)) / 2
        val tagCenter = dotY.coerceIn(plotTop + tagHalf, plotBottom - tagHalf)
        tag.set(plotRight + dp(2f), tagCenter - tagHalf, width - paddingRight.toFloat(), tagCenter + tagHalf)
        val tagMetrics = tagTextPaint.fontMetrics
        tagBaseline = tagCenter - (tagMetrics.ascent + tagMetrics.descent) / 2
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (wickX.isEmpty()) return
        val now = now()
        val moving = looping && ticker.isStarted

        // Grid and axes.
        for (i in gridYs.indices) {
            val y = gridYs[i]
            canvas.drawLine(plotLeft, y, plotRight, y, gridPaint)
            axisPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(gridTexts[i], plotLeft - dp(4f), y + gridTextShift, axisPaint)
        }
        axisPaint.textAlign = Paint.Align.CENTER
        for (i in timeXs.indices) {
            canvas.drawLine(timeXs[i], plotTop, timeXs[i], plotBottom, gridPaint)
            canvas.drawText(timeTexts[i], timeXs[i], timeBaseline, axisPaint)
        }

        // The day's other blocks, faint.
        for (i in earlierBoxes.indices) {
            val color = if (earlierBullish[i]) bull else bear
            boxFill.color = ColorUtils.setAlphaComponent(color, 0x14)
            boxEdge.color = ColorUtils.setAlphaComponent(color, 0x38)
            canvas.drawRect(earlierBoxes[i], boxFill)
            canvas.drawRect(earlierBoxes[i], boxEdge)
        }

        // The zone, drawn in from the left, with its shimmer and label.
        if (hasZone) {
            val zoneColor = if (bullish) bull else bear
            val drawn = introProgress(now)
            canvas.save()
            canvas.clipRect(zoneRect.left, plotTop, zoneRect.left + zoneRect.width() * drawn, plotBottom)
            boxFill.color = ColorUtils.setAlphaComponent(zoneColor, 0x30)
            boxEdge.color = ColorUtils.setAlphaComponent(zoneColor, 0xA0)
            canvas.drawRect(zoneRect, boxFill)
            canvas.drawLine(zoneRect.left, zoneRect.top, zoneRect.right, zoneRect.top, boxEdge)
            canvas.drawLine(zoneRect.left, zoneRect.bottom, zoneRect.right, zoneRect.bottom, boxEdge)
            val since = now - (if (introAt == 0L) 0L else introAt + INTRO_MS)
            if (moving && drawn >= 1f && since >= 0) {
                val pass = (since % SHIMMER_MS).toFloat() / SHIMMER_PASS_MS
                if (pass <= 1f) {
                    shimmerMatrix.setTranslate(zoneRect.left - shimmerBand + pass * (zoneRect.width() + shimmerBand), 0f)
                    shimmerPaint.shader?.setLocalMatrix(shimmerMatrix)
                    canvas.drawRect(zoneRect, shimmerPaint)
                }
            }
            canvas.restore()
            val alpha = labelAlpha(now)
            if (alpha > 0f) {
                labelPaint.color = ColorUtils.setAlphaComponent(zoneColor, (alpha * 255).toInt())
                canvas.drawText(zoneText, zoneTextX, zoneBaseline, labelPaint)
            }
        }

        // Resistance and support, then liquidity with its marching dashes.
        canvas.drawPath(levelPath, levelPaint)
        if (!liquidityY.isNaN()) {
            liquidityPaint.pathEffect = if (moving) marchEffects[((now % MARCH_MS) * MARCH_STEPS / MARCH_MS).toInt()] else marchEffects[0]
            canvas.drawPath(liquidityPath, liquidityPaint)
        }

        // Candles.
        for (i in wickX.indices) {
            val color = if (rising[i]) bull else bear
            wickPaint.color = color
            bodyPaint.color = color
            canvas.drawLine(wickX[i], wickTop[i], wickX[i], wickBottom[i], wickPaint)
            canvas.drawRect(wickX[i] - bodyHalf, bodyTop[i], wickX[i] + bodyHalf, bodyBottom[i], bodyPaint)
        }

        // The spark running along the liquidity line.
        if (moving && !liquidityY.isNaN()) {
            val run = (now % SPARK_MS).toFloat() / SPARK_MS
            val fade = min(1f, min(run, 1f - run) * 8f)
            val x = plotLeft + run * (plotRight - plotLeft)
            for (k in 3 downTo 1) {
                sparkPaint.color = ColorUtils.setAlphaComponent(amber, (fade * 0x50 / k).toInt())
                canvas.drawCircle(x - k * dp(4f), liquidityY, dp(2f), sparkPaint)
            }
            sparkPaint.color = ColorUtils.setAlphaComponent(amber, (fade * 0x55).toInt())
            canvas.drawCircle(x, liquidityY, dp(5f), sparkPaint)
            sparkPaint.color = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(amber, glow, 0.6f), (fade * 255).toInt())
            canvas.drawCircle(x, liquidityY, dp(2f), sparkPaint)
        }

        // Level labels over the candles.
        for (label in labels) {
            pillPaint.color = ColorUtils.setAlphaComponent(card, 0xD8)
            canvas.drawRoundRect(label.pill, dp(3f), dp(3f), pillPaint)
            labelPaint.color = label.color
            canvas.drawText(label.text, label.textX, label.baseline, labelPaint)
        }

        // The now-line, the ring, the dot and the price tag.
        nowPaint.color = ColorUtils.setAlphaComponent(tagColor, 0xC0)
        canvas.drawPath(nowPath, nowPaint)
        if (moving) {
            val ping = (now % RING_MS).toFloat() / RING_MS
            ringPaint.color = ColorUtils.setAlphaComponent(tagColor, ((1f - ping) * 255).toInt())
            canvas.drawCircle(dotX, dotY, dp(RING_DP) * (1f + 0.5f * ping), ringPaint)
        }
        dotPaint.color = tagColor
        canvas.drawCircle(dotX, dotY, dp(3.5f), dotPaint)
        pillPaint.color = if (flashRunning(now)) {
            val flash = ColorUtils.blendARGB(if (flashUp) bull else bear, glow, 0.35f)
            ColorUtils.blendARGB(flash, tagColor, (now - flashAt).toFloat() / FLASH_MS)
        } else {
            tagColor
        }
        canvas.drawRoundRect(tag, dp(3f), dp(3f), pillPaint)
        canvas.drawText(tagText, tag.left + dp(4f), tagBaseline, tagTextPaint)
    }

    /** 0..1: how much of the zone is drawn (eased out); 1 when no intro is playing. */
    private fun introProgress(now: Long): Float {
        if (introAt == 0L) return 1f
        val t = ((now - introAt).toFloat() / INTRO_MS).coerceIn(0f, 1f)
        return 1f - (1f - t) * (1f - t) * (1f - t)
    }

    private fun labelAlpha(now: Long): Float =
        if (introAt == 0L) 1f else ((now - introAt - LABEL_AT_MS).toFloat() / LABEL_FADE_MS).coerceIn(0f, 1f)

    private fun priceText(value: Double): String = String.format(Locale.US, if (value >= 10_000) "%.1f" else "%.2f", value)

    private fun dp(value: Float): Float = value * density

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    companion object {
        private const val DEFAULT_HEIGHT_DP = 300f
        private const val MIN_SLOTS = 30
        private const val RIGHT_SLOTS = 3
        private const val EARLIER_SLOTS = 6
        private const val RING_DP = 7f

        private const val FLASH_MS = 900L
        private const val RING_MS = 2_200L
        private const val INTRO_MS = 1_200L
        private const val LABEL_AT_MS = 900L
        private const val LABEL_FADE_MS = 600L
        private const val SHIMMER_MS = 4_200L
        private const val SHIMMER_PASS_MS = 2_400f
        private const val MARCH_MS = 1_600L
        private const val MARCH_STEPS = 32
        private const val SPARK_MS = 3_500L

        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

        /** A round grid step (1, 2, 2.5 or 5 times a power of ten) near [raw]. */
        private fun niceStep(raw: Double): Double {
            if (raw <= 0.0 || !raw.isFinite()) return 1.0
            val power = 10.0.pow(floor(log10(raw)))
            val fraction = raw / power
            val nice = when {
                fraction <= 1.0 -> 1.0
                fraction <= 2.0 -> 2.0
                fraction <= 2.5 -> 2.5
                fraction <= 5.0 -> 5.0
                else -> 10.0
            }
            return nice * power
        }

        /** The fewest decimals (0 to 2) that show [step] exactly. */
        private fun decimalsOf(step: Double): Int =
            (0..2).firstOrNull { d -> val scaled = step * 10.0.pow(d); abs(scaled - scaled.roundToLong()) < 1e-6 } ?: 2
    }
}
