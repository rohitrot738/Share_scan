package com.rohit.share_scan

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rohit.share_scan.databinding.ItemOrderBlockRowBinding
import java.util.Locale

/**
 * One Order Block board ([OrderBlockBoard.Board.bullish] or [OrderBlockBoard.Board.bearish]): rank, symbol, today's
 * change and a strength bar as long as the share's strength against the board's strongest.
 *
 * Rows are diffed by symbol, so a share that changes rank slides to its new place. A new price comes as the payload
 * [PRICE_UP] or [PRICE_DOWN]: the change cell flashes green or red for 0.9 s and the bar slides to its new length. A
 * share seen for the first time rises in (40 ms apart down the board) with its bar growing from 0. The top
 * [OrderBlockBoard.HIGHLIGHT] rows get a glowing border; while [live], row 1's border pulses and glints run along the
 * bars.
 */
class OrderBlockBoardAdapter(private val onTap: (OrderBlockBoard.Entry) -> Unit) :
    ListAdapter<OrderBlockBoardAdapter.Item, OrderBlockBoardAdapter.Holder>(DIFF) {

    /** A board row: its [rank] (1 first) and its bar's length, 0..1 of the board's strongest. */
    data class Item(val rank: Int, val entry: OrderBlockBoard.Entry, val fraction: Float)

    private val attached = HashSet<Holder>()
    private val seen = HashSet<String>()

    /** True while the screen is started in market hours: row 1's pulse and the bars' glints run. */
    var live = false
        set(value) {
            if (field == value) return
            field = value
            attached.forEach { it.setLive(value) }
        }

    /** Shows [entries], strongest first. */
    fun submit(entries: List<OrderBlockBoard.Entry>) {
        val top = entries.maxOfOrNull { it.strength } ?: 0.0
        submitList(entries.mapIndexed { i, entry -> Item(i + 1, entry, if (top > 0.0) (entry.strength / top).toFloat() else 0f) })
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemOrderBlockRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        holder.bind(item, rise = seen.add(item.entry.symbol), position = position)
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) return onBindViewHolder(holder, position)
        val direction = payloads.lastOrNull { it == PRICE_UP || it == PRICE_DOWN }
        holder.update(getItem(position), up = direction?.let { it == PRICE_UP })
    }

    override fun onViewAttachedToWindow(holder: Holder) {
        attached += holder
        holder.setLive(live)
    }

    override fun onViewDetachedFromWindow(holder: Holder) {
        attached -= holder
        holder.setLive(false)
    }

    override fun onViewRecycled(holder: Holder) = holder.clear()

    inner class Holder(private val ui: ItemOrderBlockRowBinding) : RecyclerView.ViewHolder(ui.root) {
        private val context = ui.root.context
        private val density = context.resources.displayMetrics.density
        @ColorInt private val bull = ContextCompat.getColor(context, R.color.terminal_bull)
        @ColorInt private val bear = ContextCompat.getColor(context, R.color.terminal_bear)
        @ColorInt private val line = ContextCompat.getColor(context, R.color.terminal_line)
        @ColorInt private val muted = ContextCompat.getColor(context, R.color.terminal_muted)
        private val stroke = (density).toInt().coerceAtLeast(1)
        private val border = GradientDrawable().apply {
            cornerRadius = 6 * density
            setColor(ContextCompat.getColor(context, R.color.terminal_bg))
        }
        private val flashBackground = GradientDrawable().apply { cornerRadius = 3 * density }
        private var item: Item? = null
        @ColorInt private var sideColor = bull
        private var live = false
        private var flash: ValueAnimator? = null
        private var pulse: ValueAnimator? = null

        init {
            ui.row.background = border
            ui.change.background = flashBackground
            ui.row.setOnClickListener { item?.let { onTap(it.entry) } }
        }

        /** A full bind; [rise] when the share is new on this board. */
        fun bind(item: Item, rise: Boolean, position: Int) {
            clear()
            show(item)
            ui.bar.glintOffsetMs = position * GLINT_STAGGER_MS
            val animate = rise && ValueAnimator.areAnimatorsEnabled()
            ui.bar.setFraction(item.fraction, animate = animate, delayMs = position * RISE_STAGGER_MS, from = if (animate) 0f else item.fraction)
            if (animate) {
                ui.row.alpha = 0f
                ui.row.translationY = RISE_DP * density
                ui.row.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(position * RISE_STAGGER_MS)
                    .setDuration(RISE_MS)
                    .setInterpolator(DecelerateInterpolator(1.5f))
                    .start()
            }
        }

        /** A partial bind: a new rank, length or price; [up] true or false when the price moved. */
        fun update(item: Item, up: Boolean?) {
            show(item)
            ui.bar.setFraction(item.fraction, animate = true)
            if (up != null) flash(up)
        }

        fun setLive(live: Boolean) {
            this.live = live
            ui.bar.setLive(live)
            pulse()
        }

        fun clear() {
            flash?.cancel()
            flash = null
            flashBackground.setColor(Color.TRANSPARENT)
            pulse?.cancel()
            pulse = null
            ui.row.animate().cancel()
            ui.row.alpha = 1f
            ui.row.translationY = 0f
        }

        private fun show(item: Item) {
            this.item = item
            val entry = item.entry
            sideColor = if (entry.side == OrderBlockBoard.Side.BEARISH) bear else bull
            val change = String.format(Locale.US, "%+.2f%%", entry.change)
            val strength = String.format(Locale.US, "%.2f", entry.strength)
            ui.rank.text = String.format(Locale.US, "%02d", item.rank)
            ui.rank.setTextColor(if (highlighted()) sideColor else muted)
            ui.symbol.text = entry.symbol
            ui.change.text = change
            ui.change.setTextColor(if (entry.change >= 0.0) bull else bear)
            ui.strength.text = strength
            ui.bar.setColor(sideColor)
            ui.row.contentDescription = context.getString(R.string.ob_row_desc, item.rank, entry.symbol, change, strength)
            if (pulse == null) border.setStroke(stroke, borderColor())
            pulse()
        }

        private fun highlighted(): Boolean = (item?.rank ?: Int.MAX_VALUE) <= OrderBlockBoard.HIGHLIGHT

        @ColorInt
        private fun borderColor(): Int = if (highlighted()) ColorUtils.setAlphaComponent(sideColor, 0x99) else line

        /** Row 1's border pulses while live; every other row (and row 1 when not live) holds still. */
        private fun pulse() {
            val wanted = live && item?.rank == 1 && ValueAnimator.areAnimatorsEnabled()
            if (wanted && pulse == null) {
                pulse = ValueAnimator.ofInt(0x44, 0xEE).apply {
                    duration = PULSE_MS / 2
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener { border.setStroke(stroke, ColorUtils.setAlphaComponent(sideColor, it.animatedValue as Int)) }
                    start()
                }
            } else if (!wanted && pulse != null) {
                pulse?.cancel()
                pulse = null
                border.setStroke(stroke, borderColor())
            }
        }

        private fun flash(up: Boolean) {
            if (!ValueAnimator.areAnimatorsEnabled()) return
            flash?.cancel()
            val color = if (up) bull else bear
            flash = ValueAnimator.ofInt(0x70, 0).apply {
                duration = FLASH_MS
                addUpdateListener { flashBackground.setColor(ColorUtils.setAlphaComponent(color, it.animatedValue as Int)) }
                start()
            }
        }
    }

    /**
     * The boards' item animator: rows slide to a new rank as usual, but a new row is left to its own rise-in
     * ([Holder.bind]), which animates the same alpha and translation the default add would.
     */
    class BoardItemAnimator : DefaultItemAnimator() {
        override fun animateAdd(holder: RecyclerView.ViewHolder): Boolean {
            dispatchAddFinished(holder)
            return false
        }
    }

    companion object {
        const val PRICE_UP = "price_up"
        const val PRICE_DOWN = "price_down"

        /** A row whose rank or bar changed but not its price. */
        private const val MOVED = "moved"

        private const val FLASH_MS = 900L
        private const val PULSE_MS = 3_200L
        private const val RISE_MS = 320L
        private const val RISE_STAGGER_MS = 40L
        private const val RISE_DP = 14f
        private const val GLINT_STAGGER_MS = 180L

        private val DIFF = object : DiffUtil.ItemCallback<Item>() {
            override fun areItemsTheSame(oldItem: Item, newItem: Item) = oldItem.entry.symbol == newItem.entry.symbol

            override fun areContentsTheSame(oldItem: Item, newItem: Item) = oldItem == newItem

            override fun getChangePayload(oldItem: Item, newItem: Item): Any = when {
                newItem.entry.price > oldItem.entry.price -> PRICE_UP
                newItem.entry.price < oldItem.entry.price -> PRICE_DOWN
                else -> MOVED
            }
        }
    }
}
