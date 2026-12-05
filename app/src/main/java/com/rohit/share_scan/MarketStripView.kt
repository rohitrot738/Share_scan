package com.rohit.share_scan

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import androidx.core.graphics.ColorUtils
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/**
 * बाज़ार's top strip ([MarketSwarm]): an axis from −range to +range %, every F&O share a dot at today's move, gainers
 * stacked green above the axis and losers red below; a bright 0% line with a breathing glow; rings that pulse around the
 * three highest and three lowest; ◆ marks at the lagging and leading sectors' moves, joined by dotted lines to their
 * labels; the Bullish and Bearish counts on the right. On a new snapshot each dot that moved glides to its new place
 * over [MOVE_MS] with a fading trail. [compact] is the Order Block screen's smaller version above the boards. Callers set
 * the content description.
 */
class MarketStripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : TickingView(context, attrs, defStyleAttr) {
    /** The smaller strip above the Order Block boards. */
    var compact: Boolean = false
        set(value) {
            field = value
            sizePaints()
            layoutStrip(moving = false)
            requestLayout()
            invalidate()
        }

    private var snapshot = MarketSnapshot.EMPTY
    private var highlight: String? = null

    // Geometry, built in layoutStrip().
    private var left = 0f
    private var right = 0f
    private var axisY = 0f
    private var labelsBottom = 0f
    private var dot = 0f
    private var step = 0f
    private var countsX = 0f
    private var symbols: Array<String> = emptyArray()
    private var sectors: Array<String> = emptyArray()
    private var xs = FloatArray(0)
    private var ys = FloatArray(0)
    private var fromXs = FloatArray(0)
    private var fromYs = FloatArray(0)
    private var moved = BooleanArray(0)
    private var colors = IntArray(0)
    private var ringed = BooleanArray(0)
    private var lagX = Float.NaN
    private var leadX = Float.NaN
    private var tickXs = FloatArray(0)
    private var rangeText = ""
    private val lastPlace = HashMap<String, Pair<Float, Float>>()
    private var moveAt = 0L
    private var introAt = 0L

    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = ColorUtils.setAlphaComponent(Color.WHITE, 0x48)
    }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = ColorUtils.setAlphaComponent(Color.WHITE, 0x70)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val markEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val leaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        pathEffect = DashPathEffect(floatArrayOf(dp(1.5f), dp(2.5f)), 0f)
    }
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = mono
        color = muted
        letterSpacing = 0.12f
        fontFeatureSettings = "tnum"
    }
    private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = monoBold
        color = textColor
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = mono
        fontFeatureSettings = "tnum"
    }
    private val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = monoBold
        fontFeatureSettings = "tnum"
        textAlign = Paint.Align.RIGHT
    }
    private val diamond = Path()
    private val leader = Path()

    private val lagging = context.getString(R.string.mk_lagging)
    private val leading = context.getString(R.string.mk_leading)
    private val bullishText = context.getString(R.string.mk_bullish)
    private val bearishText = context.getString(R.string.mk_bearish)

    init {
        sizePaints()
    }

    /** Shows [s]; dots that moved since the last snapshot glide to their new place with a trail. */
    fun setSnapshot(s: MarketSnapshot) {
        snapshot = s
        layoutStrip(moving = true)
        invalidate()
    }

    /** Lights [sector]'s dots and dims the rest; null lights every dot. */
    fun setHighlight(sector: String?) {
        highlight = sector
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        val desired = dp(if (compact) 88f else 120f).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(w, resolveSize(desired, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutStrip(moving = false)
    }

    private fun sizePaints() {
        smallPaint.textSize = sp(if (compact) 7.5f else 8.5f)
        namePaint.textSize = sp(if (compact) 9f else 10.5f)
        valuePaint.textSize = sp(if (compact) 9f else 10.5f)
        countPaint.textSize = sp(if (compact) 17f else 22f)
    }

    /** Places every dot, mark and label for the current size and snapshot; nothing is allocated in onDraw. */
    private fun layoutStrip(moving: Boolean) {
        if (width == 0 || height == 0) return
        val s = snapshot
        val countsW = dp(if (compact) 64f else 88f)
        // Room on the left for the "−3%" end label, drawn right-aligned 3dp before the axis.
        left = paddingLeft + max(dp(if (compact) 8f else 22f), smallPaint.measureText("−${s.range.toInt()}%") + dp(5f))
        right = width - paddingRight - countsW - dp(10f)
        countsX = (width - paddingRight - dp(4f))
        labelsBottom = paddingTop + namePaint.textSize + dp(8f)
        axisY = labelsBottom + (height - paddingBottom - labelsBottom) / 2f
        dot = dp(if (compact) 2.8f else 3.4f)
        step = dot + dp(1.1f)
        val bins = max(10, ((right - left) / step).toInt())
        val maxLevel = max(1, ((axisY - labelsBottom - dp(4f)) / step).toInt())
        val shares = s.shares
        val slots = MarketSwarm.layout(shares.map { it.change }, s.range, bins, maxLevel)
        val n = shares.size
        val firstLook = lastPlace.isEmpty() && n > 0
        symbols = Array(n) { shares[it].symbol }
        sectors = Array(n) { shares[it].sector }
        xs = FloatArray(n) { left + slots[it].x * (right - left) }
        ys = FloatArray(n) { axisY - slots[it].level * step }
        colors = IntArray(n) {
            when {
                slots[it].level > 0 -> bull
                slots[it].level < 0 -> bear
                else -> muted
            }
        }
        ringed = BooleanArray(n) { shares[it].symbol in s.ringed }
        fromXs = FloatArray(n)
        fromYs = FloatArray(n)
        moved = BooleanArray(n)
        var anyMoved = false
        for (i in 0 until n) {
            val before = lastPlace[symbols[i]]
            if (moving && before != null && (abs(before.first - xs[i]) > 0.5f || abs(before.second - ys[i]) > 0.5f)) {
                fromXs[i] = before.first
                fromYs[i] = before.second
                moved[i] = true
                anyMoved = true
            }
        }
        lastPlace.clear()
        for (i in 0 until n) lastPlace[symbols[i]] = xs[i] to ys[i]
        if (anyMoved) {
            moveAt = now()
            animateFor(MOVE_MS)
        }
        if (firstLook && moving) {
            introAt = now()
            animateFor(INTRO_MS)
        }
        fun xOf(change: Double) = left + ((change.coerceIn(-s.range, s.range) + s.range) / (2 * s.range)).toFloat() * (right - left)
        lagX = s.lagging?.let { xOf(it.change) } ?: Float.NaN
        leadX = s.leading?.let { xOf(it.change) } ?: Float.NaN
        glowPaint.shader = RadialGradient((left + right) / 2f, axisY, dp(GLOW_DP), Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        val whole = s.range.toInt()
        tickXs = FloatArray(2 * whole + 1) { xOf((it - whole).toDouble()) }
        rangeText = whole.toString()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0) return
        val t = now()
        val zeroX = (left + right) / 2f

        // The axis, its whole-% ticks and its ends.
        canvas.drawLine(left, axisY, right, axisY, axisPaint)
        val tick = dp(2.5f)
        for (x in tickXs) canvas.drawLine(x, axisY - tick, x, axisY + tick, axisPaint)
        smallPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("−$rangeText%", left - dp(3f), axisY + smallPaint.textSize * 0.35f, smallPaint)
        smallPaint.textAlign = Paint.Align.LEFT
        if (!compact) canvas.drawText("+$rangeText%", right + dp(3f), axisY + smallPaint.textSize * 0.35f, smallPaint)

        // The 0% line and its glow, breathing while the screen loops.
        canvas.drawLine(zeroX, labelsBottom, zeroX, height - paddingBottom.toFloat(), zeroPaint)
        val breath = if (running && animationsOn) 0.55f + 0.45f * sin(2 * PI * (t % BREATH_MS) / BREATH_MS).toFloat() else 1f
        glowPaint.alpha = (0xC0 * breath).toInt()
        canvas.drawCircle(zeroX, axisY, dp(GLOW_DP), glowPaint)
        dotPaint.color = Color.WHITE
        canvas.drawCircle(zeroX, axisY, dp(1.8f), dotPaint)

        // The lagging and leading sectors: ◆ on the axis, a dotted line up to the label.
        snapshot.lagging?.let { drawMark(canvas, lagX, it, lagging, bear, leftSide = true) }
        snapshot.leading?.let { drawMark(canvas, leadX, it, leading, bull, leftSide = false) }

        // The dots: fading in on the first look, gliding with a trail when they moved.
        val intro = if (introAt == 0L || !animationsOn) 1f else ((t - introAt).toFloat() / INTRO_MS).coerceIn(0f, 1f)
        val move = if (moveAt == 0L || !animationsOn) 1f else ((t - moveAt).toFloat() / MOVE_MS).coerceIn(0f, 1f)
        val eased = easeOut(move)
        for (i in xs.indices) {
            val lit = highlight == null || sectors[i] == highlight
            val alpha = intro * if (lit) 0.95f else 0.18f
            var x = xs[i]
            var y = ys[i]
            if (moved[i] && move < 1f) {
                x = fromXs[i] + (xs[i] - fromXs[i]) * eased
                y = fromYs[i] + (ys[i] - fromYs[i]) * eased
                for (k in 1..TRAIL) {
                    val back = (eased - k * 0.07f).coerceAtLeast(0f)
                    dotPaint.color = ColorUtils.setAlphaComponent(colors[i], (255 * alpha * (1f - move) * (1f - k / (TRAIL + 1f)) * 0.6f).toInt())
                    canvas.drawCircle(fromXs[i] + (xs[i] - fromXs[i]) * back, fromYs[i] + (ys[i] - fromYs[i]) * back, dot * 0.42f, dotPaint)
                }
            }
            dotPaint.color = ColorUtils.setAlphaComponent(colors[i], (255 * alpha).toInt())
            canvas.drawCircle(x, y, if (lit && highlight != null) dot * 0.62f else dot * 0.5f, dotPaint)
            if (ringed[i]) {
                ringPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (0xD0 * intro).toInt())
                canvas.drawCircle(x, y, dot * 1.25f, ringPaint)
                if (running && animationsOn) {
                    val phase = ((t + i * 377L) % PULSE_MS).toFloat() / PULSE_MS
                    ringPaint.color = ColorUtils.setAlphaComponent(colors[i], (0x90 * (1f - phase) * intro).toInt())
                    canvas.drawCircle(x, y, dot * (1.25f + 1.9f * phase), ringPaint)
                }
            }
        }

        // The counts.
        val top = paddingTop + smallPaint.textSize + dp(if (compact) 2f else 6f)
        smallPaint.textAlign = Paint.Align.RIGHT
        smallPaint.color = ColorUtils.blendARGB(muted, bull, 0.5f)
        canvas.drawText(bullishText, countsX, top, smallPaint)
        countPaint.color = bull
        val bullY = top + countPaint.textSize + dp(1f)
        canvas.drawText(snapshot.bullish.toString(), countsX, bullY, countPaint)
        smallPaint.color = ColorUtils.blendARGB(muted, bear, 0.5f)
        val bearLabelY = bullY + smallPaint.textSize + dp(if (compact) 3f else 8f)
        canvas.drawText(bearishText, countsX, bearLabelY, smallPaint)
        countPaint.color = bear
        canvas.drawText(snapshot.bearish.toString(), countsX, bearLabelY + countPaint.textSize + dp(1f), countPaint)
        smallPaint.color = muted
    }

    /** A sector's ◆ at [x] on the axis, its dotted leader and its label "[title] NAME ±x.xx% ↗". */
    private fun drawMark(canvas: Canvas, x: Float, sector: MarketSnapshot.Sector, title: String, color: Int, leftSide: Boolean) {
        if (x.isNaN()) return
        val half = dp(3.6f)
        diamond.reset()
        diamond.moveTo(x, axisY - half)
        diamond.lineTo(x + half, axisY)
        diamond.lineTo(x, axisY + half)
        diamond.lineTo(x - half, axisY)
        diamond.close()
        markPaint.color = Color.WHITE
        canvas.drawPath(diamond, markPaint)
        markEdge.color = color
        canvas.drawPath(diamond, markEdge)

        val baseline = labelsBottom - dp(5f)
        val value = String.format(Locale.US, "%+.2f%%", sector.change) + if (leftSide) " ↘" else " ↗"
        val titleText = if (compact) "" else "$title "
        smallPaint.textAlign = Paint.Align.LEFT
        smallPaint.color = muted
        val titleW = smallPaint.measureText(titleText)
        val nameW = namePaint.measureText(sector.name + " ")
        valuePaint.color = color
        val total = titleW + nameW + valuePaint.measureText(value)
        val zeroX = (left + right) / 2f
        // Centred over the mark, kept on its own half of the strip (a label wider than the half starts at its edge).
        val start = if (leftSide) {
            (x - total / 2f).coerceAtMost(zeroX - total - dp(4f)).coerceAtLeast(paddingLeft.toFloat())
        } else {
            (x - total / 2f).coerceAtLeast(zeroX + dp(4f)).coerceAtMost(max(zeroX + dp(4f), right - total))
        }
        canvas.drawText(titleText, start, baseline, smallPaint)
        canvas.drawText(sector.name, start + titleW, baseline, namePaint)
        canvas.drawText(value, start + titleW + nameW, baseline, valuePaint)

        // Up from the mark, then across to the label when the label had to move off it.
        val bend = baseline + dp(3f)
        leader.reset()
        when {
            x < start -> leader.moveTo(start, bend)
            x > start + total -> leader.moveTo(start + total, bend)
            else -> leader.moveTo(x, bend)
        }
        leader.lineTo(x, bend)
        leader.lineTo(x, axisY - half - dp(1f))
        leaderPaint.color = ColorUtils.setAlphaComponent(color, 0xB0)
        canvas.drawPath(leader, leaderPaint)
    }

    companion object {
        private const val MOVE_MS = 900L
        private const val INTRO_MS = 700L
        private const val PULSE_MS = 2_000L
        private const val BREATH_MS = 2_400L
        private const val TRAIL = 5
        private const val GLOW_DP = 9f
    }
}
