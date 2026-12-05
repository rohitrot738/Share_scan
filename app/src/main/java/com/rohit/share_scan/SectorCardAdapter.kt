package com.rohit.share_scan

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * बाज़ार's sector column: one [SectorCardView] per sector, ranked by mean move. A tap lights that sector across the
 * screen ([onTap] with its name; the screen sets [highlight]), a second tap clears it. Cards are diffed by name, so a
 * sector that changes rank slides to its new place.
 */
class SectorCardAdapter(private val onTap: (String) -> Unit) : ListAdapter<SectorCardAdapter.Item, SectorCardAdapter.Holder>(DIFF) {

    /** A card: its [sector], its flow against the biggest sector flow (−1..1), and whether the flow is counted yet. */
    data class Item(val sector: MarketSnapshot.Sector, val flow: Float, val flowReady: Boolean, val lit: Boolean, val dimmed: Boolean)

    private val attached = HashSet<Holder>()
    private var sectors: List<MarketSnapshot.Sector> = emptyList()
    private var maxFlow = 0.0
    private var flowReady = false

    /** True while the screen loops: flow particles stream. */
    var running = false
        set(value) {
            if (field == value) return
            field = value
            attached.forEach { it.card.running = value }
        }

    /** The lit sector's name, or null. */
    var highlight: String? = null
        set(value) {
            if (field == value) return
            field = value
            publish()
        }

    /** Shows [sectors], ranked; [maxFlow] is the largest |flow| among them. */
    fun submit(sectors: List<MarketSnapshot.Sector>, maxFlow: Double, flowReady: Boolean) {
        this.sectors = sectors
        this.maxFlow = maxFlow
        this.flowReady = flowReady
        publish()
    }

    private fun publish() {
        val lit = highlight
        submitList(sectors.map { sector ->
            val flow = if (flowReady && maxFlow > 0.0) (sector.flow / maxFlow).toFloat().coerceIn(-1f, 1f) else 0f
            Item(sector, flow, flowReady, lit == sector.name, lit != null && lit != sector.name)
        })
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val card = SectorCardView(parent.context)
        val gap = (parent.resources.displayMetrics.density * 3f).toInt()
        card.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, gap, 0, gap)
        }
        return Holder(card)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    override fun onViewAttachedToWindow(holder: Holder) {
        attached += holder
        holder.card.running = running
    }

    override fun onViewDetachedFromWindow(holder: Holder) {
        attached -= holder
        holder.card.running = false
    }

    inner class Holder(val card: SectorCardView) : RecyclerView.ViewHolder(card) {
        fun bind(item: Item) {
            card.setItem(item)
            card.setOnClickListener { onTap(item.sector.name) }
            val context = card.context
            val sector = item.sector
            val flow = when {
                !item.flowReady || item.flow == 0f -> ""
                item.flow > 0f -> context.getString(R.string.mk_sector_buying)
                else -> context.getString(R.string.mk_sector_selling)
            }
            card.contentDescription = context.getString(R.string.mk_sector_desc, sector.name, percent(sector.change), sector.up, sector.down) + flow
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Item>() {
            override fun areItemsTheSame(oldItem: Item, newItem: Item) = oldItem.sector.name == newItem.sector.name

            override fun areContentsTheSame(oldItem: Item, newItem: Item) = oldItem == newItem

            /** Any payload: the card updates in place instead of cross-fading. */
            override fun getChangePayload(oldItem: Item, newItem: Item): Any = Unit
        }

        fun percent(change: Double): String = String.format(Locale.US, "%+.2f%%", change)
    }
}

/**
 * One sector card: the name and today's mean move, and a bar with one segment per member share, green (up) first,
 * then red (down), then grey (flat). With the flow counted, green particles stream in from the right edge of a sector
 * with net buying and red particles stream out of one with net selling, more and faster the larger its share of the
 * biggest flow; the edge glows in the flow's colour even with the loops off. A lit card gets a bright border; with
 * another sector lit it dims.
 */
class SectorCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : TickingView(context, attrs, defStyleAttr) {
    private var item: SectorCardAdapter.Item? = null
    private var nameText = ""
    private var changeText = ""
    private var changeColor = muted
    private val rect = RectF()
    private val edge = RectF()

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val segmentPaint = Paint().apply { style = Paint.Style.FILL }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = monoBold
        textSize = sp(10f)
        color = textColor
    }
    private val changePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = monoBold
        textSize = sp(10f)
        textAlign = Paint.Align.RIGHT
        fontFeatureSettings = "tnum"
    }

    init {
        isClickable = true
        isFocusable = true
    }

    fun setItem(next: SectorCardAdapter.Item) {
        val before = item
        item = next
        nameText = next.sector.name
        changeText = SectorCardAdapter.percent(next.sector.change)
        changeColor = when {
            next.sector.change > 0.0 -> bull
            next.sector.change < 0.0 -> bear
            else -> muted
        }
        alpha = if (next.dimmed) 0.4f else 1f
        layoutEdge()
        if (before?.sector?.name != next.sector.name) requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, dp(HEIGHT_DP).toInt() + paddingTop + paddingBottom)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutEdge()
    }

    private fun layoutEdge() {
        val current = item ?: return
        if (width == 0) return
        rect.set(dp(1f), dp(1f), width - dp(1f), height - dp(1f))
        val glow = dp(18f)
        edge.set(rect.right - glow, rect.top, rect.right, rect.bottom)
        val color = if (current.flow >= 0f) bull else bear
        edgePaint.shader = LinearGradient(edge.left, 0f, edge.right, 0f,
            ColorUtils.setAlphaComponent(color, 0), ColorUtils.setAlphaComponent(color, (0x70 * abs(current.flow)).toInt() + 0x18),
            Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = item ?: return
        val radius = dp(5f)
        cardPaint.color = cardColor
        canvas.drawRoundRect(rect, radius, radius, cardPaint)

        // The flow: the edge glows, particles stream in (buying) or out (selling).
        val flow = current.flow
        if (current.flowReady && flow != 0f) {
            canvas.save()
            canvas.clipRect(rect)
            canvas.drawRect(edge, edgePaint)
            if (running && animationsOn) drawParticles(canvas, flow)
            canvas.restore()
        }

        // Name and move.
        val pad = dp(8f)
        val firstLine = rect.top + dp(6f) + namePaint.textSize
        canvas.drawText(nameText, rect.left + pad, firstLine, namePaint)
        changePaint.color = changeColor
        canvas.drawText(changeText, rect.right - pad, firstLine, changePaint)

        // One segment per member share.
        val sector = current.sector
        val count = sector.symbols.size
        if (count > 0) {
            val barTop = firstLine + dp(6f)
            val barBottom = barTop + dp(5f)
            val gap = if (count > 24) dp(0.5f) else dp(1.5f)
            val span = rect.width() - 2 * pad
            val segment = max(dp(1f), (span - gap * (count - 1)) / count)
            var x = rect.left + pad
            for (i in 0 until count) {
                segmentPaint.color = when {
                    i < sector.up -> bull
                    i < sector.up + sector.down -> bear
                    else -> ColorUtils.setAlphaComponent(muted, 0x80)
                }
                canvas.drawRect(x, barTop, min(x + segment, rect.right - pad), barBottom, segmentPaint)
                x += segment + gap
            }
        }

        // Border: bright when lit.
        borderPaint.strokeWidth = dp(if (current.lit) 1.5f else 1f)
        borderPaint.color = if (current.lit) ColorUtils.setAlphaComponent(textColor, 0xE0) else lineColor
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
    }

    /** Particles in lanes across the card: buying ([flow] > 0) enters at the right edge and fades as it runs left. */
    private fun drawParticles(canvas: Canvas, flow: Float) {
        val strength = abs(flow)
        val count = PARTICLES_MIN + ((PARTICLES_MAX - PARTICLES_MIN) * strength).toInt()
        val travelMs = (TRAVEL_SLOW_MS - (TRAVEL_SLOW_MS - TRAVEL_FAST_MS) * strength).toLong()
        val color = if (flow > 0f) bull else bear
        val run = rect.width() * 0.75f
        val t = now()
        for (k in 0 until count) {
            val lane = ((k * 0.618f) % 1f) * 0.8f + 0.1f
            val offset = (k * 0.37f + lane) % 1f
            val p = ((t % travelMs).toFloat() / travelMs + offset) % 1f
            // Buying: p 0 at the right edge moving left; selling: p 0 in the card moving right, out of the edge.
            val x = if (flow > 0f) rect.right - p * run else rect.right - run + p * run
            val fade = if (flow > 0f) 1f - p else p
            val y = rect.top + rect.height() * lane
            particlePaint.color = ColorUtils.setAlphaComponent(color, (0x30 + 0xB0 * fade).toInt())
            canvas.drawCircle(x, y, dp(1.2f + 0.6f * fade), particlePaint)
        }
    }

    companion object {
        private const val HEIGHT_DP = 34f
        private const val PARTICLES_MIN = 2
        private const val PARTICLES_MAX = 10
        private const val TRAVEL_SLOW_MS = 2_600f
        private const val TRAVEL_FAST_MS = 1_000f
    }
}

/**
 * बाज़ार's breadth: a thin vertical bar at the far left, filled green from the bottom by the share of moving shares
 * that are up today, the rest red. A change slides the fill (0.6 s).
 */
class BreadthBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : TickingView(context, attrs, defStyleAttr) {
    private var breadth = 0f
    private var from = 0f
    private var movedAt = 0L
    private var hasData = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()

    fun setBreadth(value: Float, any: Boolean) {
        val next = value.coerceIn(0f, 1f)
        if (hasData && next == breadth) return
        from = if (hasData) current() else 0f
        breadth = next
        hasData = any
        movedAt = now()
        animateFor(MOVE_MS)
        invalidate()
    }

    private fun current(): Float {
        if (!animationsOn || movedAt == 0L) return breadth
        val f = easeOut((now() - movedAt).toFloat() / MOVE_MS)
        return from + (breadth - from) * f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = width / 2f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        if (!hasData) {
            paint.color = lineColor
            canvas.drawRoundRect(rect, radius, radius, paint)
            return
        }
        paint.color = ColorUtils.setAlphaComponent(bear, 0xC0)
        canvas.drawRoundRect(rect, radius, radius, paint)
        val split = height * (1f - current())
        canvas.save()
        canvas.clipRect(0f, split, width.toFloat(), height.toFloat())
        paint.color = bull
        canvas.drawRoundRect(rect, radius, radius, paint)
        canvas.restore()
    }

    companion object {
        private const val MOVE_MS = 600L
    }
}
