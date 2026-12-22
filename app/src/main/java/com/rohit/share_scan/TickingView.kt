package com.rohit.share_scan

import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.AnimationUtils
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/**
 * The बाज़ार screen's canvas views' common ground: the terminal colours and fonts, and one [TimeAnimator] that redraws
 * while the view loops ([running], set by the screen while it is started in market hours) or plays a one-off move
 * ([animateFor]), only while attached and visible. With the system's animations off nothing ticks and every move is
 * drawn in its end state ([animationsOn]).
 */
abstract class TickingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    protected val density = resources.displayMetrics.density
    protected val mono: Typeface? = runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()
    protected val monoBold: Typeface = Typeface.create(mono, Typeface.BOLD)

    @ColorInt protected val bull = ContextCompat.getColor(context, R.color.terminal_bull)
    @ColorInt protected val bear = ContextCompat.getColor(context, R.color.terminal_bear)
    @ColorInt protected val teal = ContextCompat.getColor(context, R.color.terminal_teal)
    @ColorInt protected val lineColor = ContextCompat.getColor(context, R.color.terminal_line)
    @ColorInt protected val muted = ContextCompat.getColor(context, R.color.terminal_muted)
    @ColorInt protected val cardColor = ContextCompat.getColor(context, R.color.terminal_card)
    @ColorInt protected val ink = ContextCompat.getColor(context, R.color.terminal_bg)
    /** Glows, sparks and the now-line: white on the dark terminal, Horizon's text colour by day ([scanInk]). */
    @ColorInt protected val glow = context.scanInk()
    @ColorInt protected val textColor = ContextCompat.getColor(context, R.color.terminal_text)
    @ColorInt protected val blue = ContextCompat.getColor(context, R.color.terminal_blue)

    private var shown = true
    private var busyUntil = 0L
    private val ticker = TimeAnimator().apply { setTimeListener { _, _, _ -> onTick() } }

    /** The loops (pulses, shimmer, particles) run while true; the screen sets it while started in market hours. */
    var running: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) startTicker() else stopWhenIdle()
            invalidate()
        }

    /** False when the system's animations are off: draw every move in its end state. */
    protected val animationsOn: Boolean get() = ValueAnimator.areAnimatorsEnabled()

    protected fun now(): Long = AnimationUtils.currentAnimationTimeMillis()

    /** Keeps redrawing for [ms] for a one-off move (a draw-in, dots gliding), loops or not. */
    protected fun animateFor(ms: Long) {
        if (!animationsOn) return
        busyUntil = maxOf(busyUntil, now() + ms)
        startTicker()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startTicker()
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

    private fun startTicker() {
        val wanted = running || now() < busyUntil
        if (wanted && shown && isAttachedToWindow && animationsOn && !ticker.isStarted) ticker.start()
    }

    private fun stopWhenIdle() {
        if (!running && now() >= busyUntil) ticker.cancel()
    }

    private fun onTick() {
        stopWhenIdle()
        postInvalidateOnAnimation()
    }

    protected fun dp(value: Float): Float = value * density

    protected fun sp(value: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    /** [v]'s ease-out (cubic) for a move's progress 0..1. */
    protected fun easeOut(v: Float): Float {
        val t = 1f - v.coerceIn(0f, 1f)
        return 1f - t * t * t
    }
}
