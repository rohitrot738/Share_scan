package com.rohit.share_scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.core.graphics.ColorUtils
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * बाज़ार's middle: every F&O share's move today as a line from 9:15 to now (green when up today, red when down) over a
 * dot-matrix glow, brighter where many lines pass; whole-% labels on the left; blue lines at 0% and at Nifty 50's move;
 * a white line at now; to its right one thin bar per share sorted by move, its length its move, with corner brackets
 * and drifting sparkles around the ten highest and ten lowest. While the screen loops a shimmer sweeps the matrix and
 * particles run along the lines of the shares with the most net buying (green) and selling (red). The lines and the
 * matrix are drawn once per snapshot into a bitmap; each frame only lays the moving parts over it. On the first
 * snapshot the lines draw in from the left; on a later one each line's new stretch draws in. A tap on a line or a bar
 * ([MarketPick], only the lit sector's while one is lit) flashes it white with the share's name, then reports the share
 * to [onPick]. Callers set the content description.
 */
class MarketLinesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : TickingView(context, attrs, defStyleAttr) {
    private var snapshot = MarketSnapshot.EMPTY
    private var highlight: String? = null

    /** Called with a share's symbol when a tap picks its line or bar; null leaves the view untouchable. */
    var onPick: ((String) -> Unit)? = null

    // Geometry, built in layoutLines().
    private var plotLeft = 0f
    private var plotTop = 0f
    private var plotBottom = 0f
    private var nowX = 0f
    private var panelLeft = 0f
    private var panelRight = 0f
    private var startAt = 0L
    private var endAt = 0L
    private var layer: Bitmap? = null
    private val tickYs = ArrayList<Float>()
    private val tickTexts = ArrayList<String>()
    private var zeroY = Float.NaN
    private var niftyY = Float.NaN
    private var niftyText = ""
    private var endTime = ""
    private var lastX = 0f
    private var rowYs = FloatArray(0)
    private var rowLengths = FloatArray(0)
    private var rowColors = IntArray(0)
    private var rowThickness = 1f
    private var rowMembers = BooleanArray(0)
    private var brightRows = 0
    private val topBracket = RectF()
    private val bottomBracket = RectF()
    private val pill = RectF()
    private val flowPaths = ArrayList<Path>()
    private val flowMeasures = ArrayList<PathMeasure>()
    private val flowColors = ArrayList<Int>()
    private val position = FloatArray(2)
    private val shimmerMatrix = Matrix()
    private var shimmerWidth = 0f
    private var introAt = 0L
    private var growAt = 0L
    private var growFromX = 0f

    // The tap: each pickable share's line and bar row on screen (the lit sector's while one is lit), and the pick.
    private val lineTraces = ArrayList<MarketPick.Trace>()
    private val barTraces = ArrayList<MarketPick.Trace>()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var tapping = false
    private var pickedSymbol: String? = null
    private var pickedPath: Path? = null
    private var pickedRow = -1
    private var pickedText = ""
    private var pickedX = 0f
    private var pickedY = 0f
    private var pickedAt = 0L
    private val openPicked = Runnable {
        pickedSymbol?.let { onPick?.invoke(it) }
        postDelayed(clearPicked, PICK_FADE_MS - PICK_OPEN_MS)
    }
    private val clearPicked = Runnable {
        pickedSymbol = null
        pickedPath = null
        pickedRow = -1
        invalidate()
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val cellPaint = Paint().apply { style = Paint.Style.FILL }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val barPaint = Paint().apply { style = Paint.Style.FILL }
    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        strokeCap = Paint.Cap.SQUARE
    }
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = monoBold
        textSize = sp(10f)
        color = Color.WHITE
        fontFeatureSettings = "tnum"
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ColorUtils.setAlphaComponent(ink, 0xD0)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = mono
        textSize = sp(8.5f)
        color = muted
        fontFeatureSettings = "tnum"
    }
    private val flowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.6f)
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    /** Shows [s]: the first lines draw in from the left, a later snapshot's new stretch draws in. */
    fun setSnapshot(s: MarketSnapshot) {
        val before = snapshot
        snapshot = s
        layoutLines()
        if (s.shares.isNotEmpty() && before.shares.isEmpty()) {
            introAt = now()
            animateFor(INTRO_MS)
        } else if (s.lastAt > before.lastAt && before.lastAt > 0L) {
            growFromX = xOf(before.lastAt)
            growAt = now()
            animateFor(GROW_MS)
        }
        invalidate()
    }

    /** Lights [sector]'s lines and dims the rest; null shows every line alike. */
    fun setHighlight(sector: String?) {
        if (highlight == sector) return
        highlight = sector
        layoutLines()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutLines()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(openPicked)
        removeCallbacks(clearPicked)
        clearPicked.run()
        layer?.recycle()
        layer = null
    }

    /** A tap (not a drag) picks a line or a bar; nothing else is handled. */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onPick == null) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                tapping = true
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) tapping = false
            MotionEvent.ACTION_UP -> if (tapping) {
                tapping = false
                if (pick(event.x, event.y)) performClick()
            }
            MotionEvent.ACTION_CANCEL -> tapping = false
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    /**
     * Picks the bar row or the line nearest ([x], [y]); flashes it with the share's name and reports the share to
     * [onPick] a moment later. False when nothing is near, or a pick is still showing.
     */
    private fun pick(x: Float, y: Float): Boolean {
        if (pickedSymbol != null) return false
        val reach = dp(REACH_DP)
        val onBars = x >= panelLeft - dp(6f)
        val symbol = when {
            onBars -> MarketPick.nearest(barTraces, x.coerceIn(panelLeft, panelRight), y, reach)
            x >= plotLeft - dp(8f) -> MarketPick.nearest(lineTraces, x, y, reach)
            else -> null
        } ?: return false
        val index = snapshot.shares.indexOfFirst { it.symbol == symbol }
        val share = snapshot.shares.getOrNull(index) ?: return false
        pickedSymbol = symbol
        pickedText = symbol + " " + SectorCardAdapter.percent(share.change)
        if (onBars) {
            pickedRow = index
            pickedPath = null
            pickedX = nowX - dp(8f)
            pickedY = rowYs.getOrElse(index) { y }
        } else {
            pickedRow = -1
            pickedPath = share.line?.let { pathOf(it) }
            pickedX = x
            pickedY = y
        }
        pickedAt = now()
        animateFor(PICK_FADE_MS)
        removeCallbacks(clearPicked)
        postDelayed(openPicked, PICK_OPEN_MS)
        invalidate()
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (layer == null) layoutLines()
    }

    private fun xOf(at: Long): Float =
        plotLeft + ((at - startAt).toFloat() / max(1L, endAt - startAt)) * (nowX - plotLeft)

    private fun yOf(change: Double): Float {
        val s = snapshot
        return plotBottom - ((change - s.lineLow) / (s.lineHigh - s.lineLow)).toFloat() * (plotBottom - plotTop)
    }

    /** Builds the bitmap of lines and matrix, the labels, the bars and the brackets; nothing is allocated in onDraw. */
    private fun layoutLines() {
        tickYs.clear()
        tickTexts.clear()
        flowPaths.clear()
        flowMeasures.clear()
        flowColors.clear()
        if (width == 0 || height == 0) return
        val s = snapshot
        plotLeft = paddingLeft + dp(30f)
        plotTop = paddingTop + dp(8f)
        plotBottom = height - paddingBottom - dp(16f)
        panelRight = width - paddingRight - dp(8f)
        val panelWidth = (width * 0.22f).coerceIn(dp(64f), dp(190f))
        panelLeft = panelRight - panelWidth
        nowX = panelLeft - dp(10f)

        // Time: 9:15 of the lines' day to now, at least an hour wide.
        val first = s.firstAt
        startAt = if (first > 0L) {
            MarketClock.dayOf(first).atTime(OPEN).atZone(MarketClock.INDIA).toEpochSecond().coerceAtMost(first)
        } else 0L
        endAt = max(s.lastAt, startAt + MIN_SPAN_S)
        endTime = if (s.lastAt > 0L) TIME.format(Instant.ofEpochSecond(s.lastAt).atZone(MarketClock.INDIA)) else ""
        lastX = if (s.lastAt > 0L) xOf(s.lastAt) else nowX

        // Whole-% labels.
        val span = s.lineHigh - s.lineLow
        val stepPct = when {
            span <= 6.0 -> 1.0
            span <= 12.0 -> 2.0
            else -> 5.0
        }
        var level = ceil(s.lineLow / stepPct) * stepPct
        while (level <= s.lineHigh) {
            tickYs += yOf(level)
            tickTexts += if (level == 0.0) "0" else String.format(Locale.US, "%+.0f", level)
            level += stepPct
        }
        zeroY = yOf(0.0)
        niftyY = s.nifty?.let { yOf(it) } ?: Float.NaN
        niftyText = s.nifty?.let { String.format(Locale.US, "NIFTY %+.2f%%", it) }.orEmpty()

        buildLayer(s)

        // The lines of the shares with the most net buying and selling, drawn bright with particles over the layer.
        val buy = s.buyShares.toSet()
        val sell = s.sellShares.toSet()
        for (share in s.shares) {
            val line = share.line ?: continue
            val color = when (share.symbol) {
                in buy -> bull
                in sell -> bear
                else -> continue
            }
            val path = pathOf(line)
            flowPaths += path
            flowMeasures += PathMeasure(path, false)
            flowColors += color
        }

        // One bar per share, by move, highest at the top.
        val n = s.shares.size
        val rowH = if (n > 0) (plotBottom - plotTop) / n else 0f
        rowThickness = max(1f, rowH * 0.62f)
        val biggest = s.shares.maxOfOrNull { abs(it.change) }?.takeIf { it > 0.0 } ?: 1.0
        rowYs = FloatArray(n) { plotTop + rowH * (it + 0.5f) }
        rowLengths = FloatArray(n) { max(dp(1f), (abs(s.shares[it].change) / biggest).toFloat() * (panelRight - panelLeft) * 0.94f) }
        rowColors = IntArray(n) {
            val change = s.shares[it].change
            when {
                change > 0.0 -> bull
                change < 0.0 -> bear
                else -> muted
            }
        }
        val lit = highlight
        rowMembers = BooleanArray(n) { lit == null || s.shares[it].sector == lit }

        // What a tap can pick: the lit sector's lines and bars while one is lit, else every share's.
        lineTraces.clear()
        barTraces.clear()
        for (i in 0 until n) {
            if (!rowMembers[i]) continue
            val share = s.shares[i]
            barTraces += MarketPick.Trace(share.symbol, floatArrayOf(panelLeft, panelRight), floatArrayOf(rowYs[i], rowYs[i]))
            val line = share.line ?: continue
            val xs = FloatArray(line.points.size)
            val ys = FloatArray(line.points.size)
            line.points.forEachIndexed { k, p ->
                xs[k] = xOf(p.at)
                ys[k] = yOf((p.price / line.previousClose - 1.0) * 100.0)
            }
            lineTraces += MarketPick.Trace(share.symbol, xs, ys)
        }
        brightRows = min(BRACKET_ROWS, n / 2)
        val pad = dp(3f)
        if (brightRows > 0) {
            topBracket.set(panelLeft - pad, plotTop - pad, panelRight + pad, plotTop + rowH * brightRows + pad)
            bottomBracket.set(panelLeft - pad, plotTop + rowH * (n - brightRows) - pad, panelRight + pad, plotBottom + pad)
        } else {
            topBracket.setEmpty()
            bottomBracket.setEmpty()
        }

        shimmerWidth = (nowX - plotLeft) * 0.16f
        shimmerPaint.shader = LinearGradient(0f, 0f, shimmerWidth, 0f,
            intArrayOf(Color.TRANSPARENT, ColorUtils.setAlphaComponent(Color.WHITE, 0x22), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
    }

    /** [line] as a path in the plot. */
    private fun pathOf(line: MarketSeries.Line): Path {
        val path = Path()
        line.points.forEachIndexed { i, p ->
            val x = xOf(p.at)
            val y = yOf((p.price / line.previousClose - 1.0) * 100.0)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        return path
    }

    /** Draws the dot matrix and every share's line, once per snapshot, into [layer]. */
    private fun buildLayer(s: MarketSnapshot) {
        val w = (nowX - plotLeft).toInt()
        val h = (plotBottom - plotTop).toInt()
        if (w <= 0 || h <= 0) return
        val bitmap = layer?.takeIf { it.width == w && it.height == h && !it.isRecycled }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { layer?.recycle(); layer = it }
        bitmap.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bitmap)
        canvas.translate(-plotLeft, -plotTop)

        // The matrix: how many lines pass each cell, and whether most of them are up or down today.
        val cell = dp(CELL_DP)
        val cols = max(1, (w / cell).toInt())
        val rows = max(1, (h / cell).toInt())
        val ups = IntArray(cols * rows)
        val downs = IntArray(cols * rows)
        for (share in s.shares) {
            val line = share.line ?: continue
            val counts = if (share.change >= 0.0) ups else downs
            var lastCell = -1
            for (k in 1 until line.points.size) {
                val a = line.points[k - 1]
                val b = line.points[k]
                val ax = xOf(a.at) - plotLeft
                val bx = xOf(b.at) - plotLeft
                val ay = yOf((a.price / line.previousClose - 1.0) * 100.0) - plotTop
                val by = yOf((b.price / line.previousClose - 1.0) * 100.0) - plotTop
                val samples = max(1, (max(abs(bx - ax), abs(by - ay)) / (cell / 2f)).toInt())
                for (j in 0..samples) {
                    val f = j.toFloat() / samples
                    val col = floor((ax + (bx - ax) * f) / cell).toInt()
                    val row = floor((ay + (by - ay) * f) / cell).toInt()
                    if (col !in 0 until cols || row !in 0 until rows) continue
                    val index = row * cols + col
                    if (index != lastCell) {
                        counts[index]++
                        lastCell = index
                    }
                }
            }
        }
        val most = max(1, (0 until cols * rows).maxOfOrNull { ups[it] + downs[it] } ?: 1)
        val dim = if (highlight != null) 0.45f else 1f
        val square = cell * 0.62f
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val index = row * cols + col
                val count = ups[index] + downs[index]
                if (count == 0) continue
                val alpha = (0.07f + 0.55f * sqrt(count.toFloat() / most)) * dim
                cellPaint.color = ColorUtils.setAlphaComponent(if (ups[index] >= downs[index]) bull else bear, (255 * alpha).toInt())
                val x = plotLeft + col * cell + (cell - square) / 2f
                val y = plotTop + row * cell + (cell - square) / 2f
                canvas.drawRect(x, y, x + square, y + square, cellPaint)
            }
        }

        // The lines, the highlighted sector's on top.
        val lit = highlight
        linePaint.strokeWidth = dp(0.9f)
        for (pass in 0..1) {
            for (share in s.shares) {
                val line = share.line ?: continue
                val member = lit != null && share.sector == lit
                if ((pass == 1) != member) continue
                val color = if (share.change >= 0.0) bull else bear
                linePaint.color = ColorUtils.setAlphaComponent(color, when {
                    lit == null -> 0x60
                    member -> 0xE6
                    else -> 0x12
                })
                linePaint.strokeWidth = dp(if (member) 1.4f else 0.9f)
                canvas.drawPath(pathOf(line), linePaint)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0) return
        val t = now()
        val loops = running && animationsOn
        val intro = if (introAt == 0L || !animationsOn) 1f else easeOut((t - introAt).toFloat() / INTRO_MS)
        val grow = if (growAt == 0L || !animationsOn) 1f else easeOut((t - growAt).toFloat() / GROW_MS)
        val revealX = if (growAt == 0L || !animationsOn) {
            plotLeft + (nowX - plotLeft) * intro
        } else {
            min(plotLeft + (nowX - plotLeft) * intro, growFromX + (nowX - growFromX) * grow)
        }

        // Whole-% labels and their faint guides.
        labelPaint.textAlign = Paint.Align.RIGHT
        labelPaint.color = muted
        for (i in tickYs.indices) {
            val y = tickYs[i]
            if (y < plotTop || y > plotBottom) continue
            canvas.drawText(tickTexts[i], plotLeft - dp(8f), y + labelPaint.textSize * 0.35f, labelPaint)
            canvas.drawLine(plotLeft - dp(5f), y, plotLeft - dp(2f), y, labelPaint)
        }

        // The lines and the matrix, revealed from the left.
        layer?.let { bitmap ->
            canvas.save()
            canvas.clipRect(plotLeft, plotTop, revealX, plotBottom)
            canvas.drawBitmap(bitmap, plotLeft, plotTop, bitmapPaint)
            if (loops) {
                val phase = (t % SHIMMER_MS).toFloat() / SHIMMER_MS
                shimmerMatrix.setTranslate(plotLeft - shimmerWidth + phase * (nowX - plotLeft + shimmerWidth), 0f)
                shimmerPaint.shader?.setLocalMatrix(shimmerMatrix)
                canvas.drawRect(plotLeft, plotTop, nowX, plotBottom, shimmerPaint)
            }
            canvas.restore()
        }

        // 0% and Nifty 50.
        drawBlue(canvas, zeroY, "")
        drawBlue(canvas, niftyY, niftyText)

        // The most bought and sold shares' lines, bright, with particles running to now.
        canvas.save()
        canvas.clipRect(plotLeft, plotTop - dp(4f), revealX, plotBottom + dp(4f))
        for (i in flowPaths.indices) {
            flowPaint.color = ColorUtils.setAlphaComponent(flowColors[i], 0xD0)
            canvas.drawPath(flowPaths[i], flowPaint)
            if (!loops) continue
            val measure = flowMeasures[i]
            val length = measure.length
            if (length <= 0f) continue
            for (k in 0 until PARTICLES) {
                val p = (((t + i * 211L) % FLOW_MS).toFloat() / FLOW_MS + k.toFloat() / PARTICLES) % 1f
                for (tail in 0..2) {
                    val at = p - tail * 0.012f
                    if (at < 0f) continue
                    measure.getPosTan(at * length, position, null)
                    sparkPaint.color = ColorUtils.setAlphaComponent(if (tail == 0) Color.WHITE else flowColors[i], 0xF0 - tail * 0x50)
                    canvas.drawCircle(position[0], position[1], dp(if (tail == 0) 2f else 1.5f), sparkPaint)
                }
            }
        }
        canvas.restore()

        // Now.
        val pulse = if (loops) 0.5f + 0.5f * sin(2 * PI * (t % PULSE_MS) / PULSE_MS).toFloat() else 0.6f
        nowPaint.strokeWidth = dp(5f)
        nowPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (0x30 * pulse).toInt())
        canvas.drawLine(nowX, plotTop - dp(4f), nowX, plotBottom + dp(4f), nowPaint)
        nowPaint.strokeWidth = dp(1f)
        nowPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, 0xD8)
        canvas.drawLine(nowX, plotTop - dp(4f), nowX, plotBottom + dp(4f), nowPaint)

        // The bars, growing in with the lines.
        for (i in rowYs.indices) {
            val bright = i < brightRows || i >= rowYs.size - brightRows
            val alpha = when {
                !rowMembers[i] -> 0x22
                highlight != null || bright -> 0xF0
                else -> 0x80
            }
            barPaint.color = ColorUtils.setAlphaComponent(rowColors[i], alpha)
            val y = rowYs[i]
            canvas.drawRect(panelLeft, y - rowThickness / 2f, panelLeft + rowLengths[i] * intro, y + rowThickness / 2f, barPaint)
        }
        drawBracket(canvas, topBracket, bull, t, loops, 0)
        drawBracket(canvas, bottomBracket, bear, t, loops, 1)

        // 9:15 and the newest point's time along the bottom.
        if (endTime.isNotEmpty()) {
            labelPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(OPEN_TEXT, plotLeft, plotBottom + dp(13f), labelPaint)
            labelPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(endTime, max(lastX, plotLeft + dp(60f)), plotBottom + dp(13f), labelPaint)
        }

        drawPick(canvas, t)
    }

    /** The picked line or bar, white and fading, with the share's name on a dark tag. */
    private fun drawPick(canvas: Canvas, t: Long) {
        if (pickedSymbol == null) return
        val fade = if (animationsOn) 1f - 0.6f * ((t - pickedAt).toFloat() / PICK_FADE_MS).coerceIn(0f, 1f) else 1f
        pickedPath?.let { path ->
            pickPaint.strokeWidth = dp(6f)
            pickPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (0x48 * fade).toInt())
            canvas.drawPath(path, pickPaint)
            pickPaint.strokeWidth = dp(2f)
            pickPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (0xF0 * fade).toInt())
            canvas.drawPath(path, pickPaint)
        }
        val row = pickedRow
        if (row in rowYs.indices) {
            val y = rowYs[row]
            val half = max(rowThickness, dp(2f)) / 2f
            barPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (0x48 * fade).toInt())
            canvas.drawRect(panelLeft, y - half - dp(2f), panelRight, y + half + dp(2f), barPaint)
            barPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (0xF0 * fade).toInt())
            canvas.drawRect(panelLeft, y - half, panelLeft + max(rowLengths[row], dp(6f)), y + half, barPaint)
        }
        // The tag: above the finger on a line, left of the now-line beside a bar; kept inside the plot.
        val width = tagPaint.measureText(pickedText)
        val pad = dp(4f)
        val right = if (row >= 0) pickedX else (pickedX + width / 2f).coerceAtMost(nowX - pad).coerceAtLeast(plotLeft + width + pad)
        val baseline = (if (row >= 0) pickedY + tagPaint.textSize * 0.35f else pickedY - dp(12f))
            .coerceAtMost(plotBottom - pad).coerceAtLeast(plotTop + tagPaint.textSize + pad)
        pill.set(right - width - pad, baseline - tagPaint.textSize - dp(1f), right + pad, baseline + dp(4f))
        pillPaint.alpha = (0xE0 * fade).toInt()
        canvas.drawRoundRect(pill, dp(4f), dp(4f), pillPaint)
        pillPaint.alpha = 0xD0
        tagPaint.alpha = (0xFF * fade).toInt()
        tagPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(pickedText, right, baseline, tagPaint)
    }

    /** A blue level line across the plot, glowing, with its [label] at the left. */
    private fun drawBlue(canvas: Canvas, y: Float, label: String) {
        if (y.isNaN() || y < plotTop || y > plotBottom) return
        bluePaint.strokeWidth = dp(4f)
        bluePaint.color = ColorUtils.setAlphaComponent(blue, 0x2C)
        canvas.drawLine(plotLeft, y, nowX, y, bluePaint)
        bluePaint.strokeWidth = dp(1f)
        bluePaint.color = ColorUtils.setAlphaComponent(blue, 0xC8)
        canvas.drawLine(plotLeft, y, nowX, y, bluePaint)
        if (label.isEmpty()) return
        // A dark pill under the label so it reads over the lines and the dots.
        labelPaint.textAlign = Paint.Align.LEFT
        val x = plotLeft + dp(4f)
        val base = y - dp(4f)
        pill.set(x - dp(3f), base - labelPaint.textSize, x + labelPaint.measureText(label) + dp(3f), base + dp(2.5f))
        canvas.drawRoundRect(pill, dp(3f), dp(3f), pillPaint)
        labelPaint.color = blue
        canvas.drawText(label, x, base, labelPaint)
        labelPaint.color = muted
    }

    /** Corner marks around [rect], with sparkles drifting inside while the screen loops. */
    private fun drawBracket(canvas: Canvas, rect: RectF, color: Int, t: Long, loops: Boolean, seed: Int) {
        if (rect.isEmpty) return
        val arm = dp(8f)
        bracketPaint.color = ColorUtils.setAlphaComponent(color, 0xF0)
        canvas.drawLine(rect.left, rect.top, rect.left + arm, rect.top, bracketPaint)
        canvas.drawLine(rect.left, rect.top, rect.left, rect.top + arm, bracketPaint)
        canvas.drawLine(rect.right, rect.top, rect.right - arm, rect.top, bracketPaint)
        canvas.drawLine(rect.right, rect.top, rect.right, rect.top + arm, bracketPaint)
        canvas.drawLine(rect.left, rect.bottom, rect.left + arm, rect.bottom, bracketPaint)
        canvas.drawLine(rect.left, rect.bottom, rect.left, rect.bottom - arm, bracketPaint)
        canvas.drawLine(rect.right, rect.bottom, rect.right - arm, rect.bottom, bracketPaint)
        canvas.drawLine(rect.right, rect.bottom, rect.right, rect.bottom - arm, bracketPaint)
        if (!loops) return
        for (k in 0 until SPARKLES) {
            val a = (k * 0.618f + seed * 0.29f) % 1f
            val b = (k * 0.371f + seed * 0.53f) % 1f
            val x = rect.left + ((a + t / 9_000f * (0.4f + b)) % 1f) * rect.width()
            val y = rect.top + rect.height() * (0.15f + 0.7f * b)
            val twinkle = abs(sin(2 * PI * ((t + k * 433L) % 1_800L) / 1_800L)).toFloat()
            sparkPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (0xE0 * twinkle).toInt())
            canvas.drawCircle(x, y, dp(1.3f), sparkPaint)
        }
    }

    companion object {
        private val OPEN: LocalTime = LocalTime.of(9, 15)
        private const val OPEN_TEXT = "9:15"
        private const val MIN_SPAN_S = 3_600L
        private const val CELL_DP = 4.5f
        private const val BRACKET_ROWS = 10
        private const val PARTICLES = 3
        private const val SPARKLES = 6
        private const val INTRO_MS = 1_400L
        private const val GROW_MS = 700L
        private const val SHIMMER_MS = 5_200L
        private const val FLOW_MS = 3_200L
        private const val PULSE_MS = 2_000L

        /** How near (dp) a tap must land to a line or a bar row to pick it. */
        private const val REACH_DP = 14f

        /** The pick flashes this long before the share opens, and fades out over [PICK_FADE_MS]. */
        private const val PICK_OPEN_MS = 280L
        private const val PICK_FADE_MS = 700L
        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    }
}
