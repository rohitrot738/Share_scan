package com.rohit.share_scan

import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.AnimationUtils
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import kotlin.math.max

/**
 * "● LIVE" with a thin bar after it that fills over the time until the next real price ([restart]). While running, a
 * ring pings out of the dot every 2.2 s. [stop] leaves a still, muted dot and an empty bar. Moves only while attached
 * and visible, and never with animations off in the system settings.
 */
class LiveBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    @ColorInt private val bull = ContextCompat.getColor(context, R.color.terminal_bull)
    @ColorInt private val muted = ContextCompat.getColor(context, R.color.terminal_muted)
    @ColorInt private val track = ContextCompat.getColor(context, R.color.terminal_line)
    private val label = context.getString(R.string.ob_live)

    private var running = false
    private var shown = true
    private var startedAt = 0L
    private var periodMs = 1L
    private val ticker = TimeAnimator().apply { setTimeListener { _, _, _ -> postInvalidateOnAnimation() } }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        typeface = Typeface.create(runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull(), Typeface.BOLD)
        letterSpacing = 0.08f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bar = RectF()
    private val textWidth = textPaint.measureText(label)
    private val textHeight = textPaint.fontMetrics.let { it.descent - it.ascent }
    private val baselineShift = textPaint.fontMetrics.let { -(it.ascent + it.descent) / 2 }

    /** Starts the dot's ping and fills the bar again over [periodMs]. */
    fun restart(periodMs: Long) {
        this.periodMs = max(1L, periodMs)
        startedAt = AnimationUtils.currentAnimationTimeMillis()
        running = true
        tick()
        invalidate()
    }

    /** Stops every move: a still, muted dot and an empty bar. */
    fun stop() {
        running = false
        ticker.cancel()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val ring = dp(RING_DP) * 1.5f
        val width = paddingLeft + 2 * ring + dp(4f) + textWidth + dp(8f) + dp(BAR_DP) + paddingRight
        val height = paddingTop + max(textHeight, 2 * ring) + paddingBottom
        setMeasuredDimension(resolveSize(width.toInt() + 1, widthMeasureSpec), resolveSize(height.toInt() + 1, heightMeasureSpec))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        tick()
    }

    override fun onDetachedFromWindow() {
        ticker.cancel()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        tick()
    }

    private fun tick() {
        val wanted = running && shown && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()
        if (wanted && !ticker.isStarted) ticker.start() else if (!wanted) ticker.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = AnimationUtils.currentAnimationTimeMillis()
        val moving = running && ticker.isStarted
        val color = if (running) bull else muted
        val ring = dp(RING_DP) * 1.5f
        val cx = paddingLeft + ring
        val cy = height / 2f
        if (moving) {
            val ping = (now % RING_MS).toFloat() / RING_MS
            ringPaint.color = ColorUtils.setAlphaComponent(color, ((1f - ping) * 255).toInt())
            canvas.drawCircle(cx, cy, dp(RING_DP) * (1f + 0.5f * ping), ringPaint)
        }
        dotPaint.color = color
        canvas.drawCircle(cx, cy, dp(3.5f), dotPaint)

        textPaint.color = color
        val textX = cx + ring + dp(4f)
        canvas.drawText(label, textX, cy + baselineShift, textPaint)

        val barLeft = textX + textWidth + dp(8f)
        bar.set(barLeft, cy - dp(1.5f), barLeft + dp(BAR_DP), cy + dp(1.5f))
        barPaint.color = track
        canvas.drawRoundRect(bar, dp(1.5f), dp(1.5f), barPaint)
        if (running) {
            val filled = if (moving) ((now - startedAt).toFloat() / periodMs).coerceIn(0f, 1f) else 0f
            if (filled > 0f) {
                bar.right = bar.left + bar.width() * filled
                barPaint.color = color
                canvas.drawRoundRect(bar, dp(1.5f), dp(1.5f), barPaint)
            }
        }
    }

    private fun dp(value: Float): Float = value * density

    private companion object {
        const val RING_DP = 5f
        const val RING_MS = 2_200L
        const val BAR_DP = 56f
    }
}
