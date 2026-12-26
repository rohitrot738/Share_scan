package com.rohit.share_scan

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.content.withStyledAttributes
import androidx.core.graphics.ColorUtils

/**
 * A line that waits for data. While it holds the text it was made with ("… आ रहा है"), it draws the outline of what is
 * coming instead, [waitLines][R.attr.waitLines] soft bars with a light passing over them, and takes that much room, so
 * the page does not jump as much when the data lands. TalkBack still reads the text. Any other text is drawn as usual.
 */
class WaitingTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle,
) : AppCompatTextView(context, attrs, defStyleAttr) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sweep = Matrix()
    private var light: LinearGradient? = null
    private var waitText: String? = null
    private var waiting = false
    private var lines = 3

    init {
        context.withStyledAttributes(attrs, R.styleable.WaitingTextView) { lines = getInt(R.styleable.WaitingTextView_waitLines, lines) }
        waitText = text?.toString()?.takeIf { it.isNotEmpty() }
        waiting = waitText != null
    }

    // Also called by TextView's own constructor, before this class has its fields; init sets them after it.
    override fun setText(text: CharSequence?, type: BufferType?) {
        super.setText(text, type)
        val waits = waitText != null && text?.toString() == waitText
        if (waits == waiting) return
        waiting = waits
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (!waiting || MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) return
        val height = paddingTop + paddingBottom + (lines * ROW_DP * density).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), View.resolveSize(height, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        light = null
    }

    override fun onDraw(canvas: Canvas) {
        if (!waiting) return super.onDraw(canvas)
        val left = paddingLeft.toFloat()
        val room = width - paddingLeft - paddingRight.toFloat()
        val moving = ValueAnimator.areAnimatorsEnabled()
        val shader = light ?: LinearGradient(
            0f, 0f, room, 0f,
            intArrayOf(bar(REST), bar(if (moving) LIT else REST), bar(REST)),
            null, Shader.TileMode.CLAMP,
        ).also { light = it }
        if (moving) {
            val at = AnimationUtils.currentAnimationTimeMillis() % SWEEP_MS / SWEEP_MS.toFloat()
            sweep.setTranslate(left + room * (2 * at - 1), 0f)
            shader.setLocalMatrix(sweep)
        }
        paint.shader = shader
        val thick = BAR_DP * density
        for (i in 0 until lines) {
            val top = paddingTop + (i * ROW_DP + (ROW_DP - BAR_DP) / 2) * density
            canvas.drawRoundRect(left, top, left + room * WIDTHS[i % WIDTHS.size], top + thick, thick / 2, thick / 2, paint)
        }
        // Redrawn only while it is on the screen: a view that is not drawn asks for no more frames.
        if (moving) postInvalidateOnAnimation()
    }

    private fun bar(alpha: Int) = ColorUtils.setAlphaComponent(currentTextColor, alpha)

    companion object {
        private const val ROW_DP = 22f
        private const val BAR_DP = 11f
        private const val SWEEP_MS = 1_300L
        private const val REST = 34
        private const val LIT = 92
        private val WIDTHS = floatArrayOf(0.92f, 0.78f, 0.86f, 0.55f)

        /** One made in code: [lines] bars, and [text] for TalkBack. */
        fun of(context: Context, @StringRes text: Int, lines: Int) = WaitingTextView(context).apply {
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            this.lines = lines
            waitText = context.getString(text)
            setText(text)
        }
    }
}

/** The full width and its own height, for a view added to a column in code; a fresh one each time, as views keep theirs. */
internal val MATCH_WIDTH: LinearLayout.LayoutParams
    get() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
