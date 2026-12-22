package com.rohit.share_scan

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.AnimationUtils
import android.view.animation.DecelerateInterpolator
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils

/**
 * An Order Block board row's strength bar: a track with a fill as long as the share's strength against the board's
 * strongest. The fill slides to a new length ([setFraction]); while [setLive], a glint runs along it every 3.6 s,
 * [glintOffsetMs] apart from row to row. Between glints the view asks for no frames.
 */
class StrengthBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var fraction = 0f
    private var live = false
    private var slide: ValueAnimator? = null

    /** How far this row's glint trails the first row's, so the glints ripple down the board. */
    var glintOffsetMs = 0L

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.terminal_line)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glintMatrix = Matrix()
    private val rect = RectF()

    fun setColor(@ColorInt color: Int) {
        fillPaint.color = color
        invalidate()
    }

    /** Sets the fill to [fraction] (0..1), sliding there over 0.45 s after [delayMs] when [animate]. */
    fun setFraction(fraction: Float, animate: Boolean, delayMs: Long = 0L, from: Float = this.fraction) {
        val target = fraction.coerceIn(0f, 1f)
        slide?.cancel()
        slide = null
        if (!animate || !ValueAnimator.areAnimatorsEnabled() || from == target) {
            this.fraction = target
            invalidate()
            return
        }
        this.fraction = from
        slide = ValueAnimator.ofFloat(from, target).apply {
            duration = SLIDE_MS
            startDelay = delayMs
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener {
                this@StrengthBarView.fraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        invalidate()
    }

    /** Starts or stops the glint. */
    fun setLive(live: Boolean) {
        this.live = live
        invalidate()
    }

    override fun onDetachedFromWindow() {
        slide?.end()
        slide = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val band = h * GLINT_BAND
        glintPaint.shader = LinearGradient(
            0f, 0f, band, 0f,
            intArrayOf(Color.TRANSPARENT, ColorUtils.setAlphaComponent(context.scanInk(), 0x99), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = height / 2f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, radius, radius, trackPaint)
        if (fraction <= 0f) return
        rect.right = width * fraction
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        if (!live || !isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) return
        val phase = Math.floorMod(AnimationUtils.currentAnimationTimeMillis() - glintOffsetMs, GLINT_MS)
        if (phase < GLINT_PASS_MS) {
            val band = height * GLINT_BAND
            val x = -band + (phase.toFloat() / GLINT_PASS_MS) * (rect.right + band)
            glintMatrix.setTranslate(x, 0f)
            glintPaint.shader?.setLocalMatrix(glintMatrix)
            canvas.drawRoundRect(rect, radius, radius, glintPaint)
            postInvalidateOnAnimation()
        } else {
            postInvalidateDelayed(GLINT_MS - phase)
        }
    }

    private companion object {
        const val SLIDE_MS = 450L
        const val GLINT_MS = 3_600L
        const val GLINT_PASS_MS = 700L

        /** The glint's width in bar heights. */
        const val GLINT_BAND = 6f
    }
}
