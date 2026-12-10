package com.rohit.share_scan

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.ChipGroup
import com.rohit.share_scan.databinding.ChipChoiceBinding
import com.rohit.share_scan.databinding.ItemHelpBinding
import com.rohit.share_scan.databinding.SheetListBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 🎯 संभावना, from the main screen's chip or the evening's notice: one tab per target that passed its check
 * ([SambhavnaBook.shown]), each with what the target means, how its check went, a card per named share (the chance,
 * the target, how the rest did, why, how many like it got there) and the target's track record at the bottom. A tab
 * with no names says "आज कोई पक्का share नहीं". A fresh file is fetched as the sheet opens when one is due.
 */
class SambhavnaSheet(
    private val activity: AppCompatActivity,
    private var book: SambhavnaBook,
    private val onSymbol: (String) -> Unit,
    /** A fresh file was fetched: the list's marks follow it. */
    private val onFresh: (SambhavnaBook) -> Unit,
) {
    private val ui = SheetListBinding.inflate(activity.layoutInflater)
    private val dp = activity.resources.displayMetrics.density
    private var tab: SambhavnaBook.Kind? = null
    private var checked = false

    fun show(): BottomSheetDialog {
        ui.listTitle.setText(R.string.sambhavna_title)
        val dialog = activity.showSheet(ui.root, ui.sheetTopBar, null, fullHeight = true)
        render()
        activity.lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    SambhavnaRepository.book(activity)
                    SambhavnaRepository.refreshIfStale(activity)
                }
            }
            checked = true
            book = SambhavnaRepository.current().takeIf { it.session != null } ?: book
            onFresh(book)
            if (dialog.isShowing) render()
        }
        return dialog
    }

    private fun render() {
        ui.listItems.removeAllViews()
        if (book.session == null) {
            ui.listSubtitle.text = activity.getString(if (checked) R.string.sambhavna_no_file else R.string.sambhavna_loading)
            return
        }
        ui.listSubtitle.text = SambhavnaText.subtitle(activity, book, MarketClock.now().toLocalDate())
        val shown = book.shown
        val target = shown.firstOrNull { it.kind == tab } ?: shown.firstOrNull()
        tab = target?.kind
        if (target == null) {
            text(activity.getString(R.string.sambhavna_no_tabs), R.color.text_secondary, 13.5f, top = 8)
        } else {
            if (shown.size > 1) addTabs(shown)
            text(SambhavnaText.body(activity, target.kind), R.color.text_secondary, 13f, top = 12)
            target.check?.let { c ->
                text(
                    activity.getString(
                        R.string.sambhavna_check, c.named, SambhavnaText.pct(c.hit), SambhavnaText.pct(c.lost), SambhavnaText.pct(c.random),
                        SambhavnaNumbers.signed(c.mean),
                    ),
                    R.color.text_secondary,
                    12.5f,
                    top = 6,
                )
            }
            if (target.picks.isEmpty()) {
                text(activity.getString(R.string.sambhavna_none), R.color.text_primary, 15f, top = 16)
                text(activity.getString(R.string.sambhavna_none_body), R.color.text_secondary, 12.5f, top = 4)
            }
            target.picks.forEach { addCard(target, it) }
            addRecord(target)
        }
        val held = book.held.filter { it.hidden != "record" }
        if (held.isNotEmpty()) {
            text(activity.getString(R.string.sambhavna_held, held.joinToString(", ") { SambhavnaText.tab(activity, it.kind) }), R.color.text_secondary, 12f, top = 16)
        }
        val paused = book.held.filter { it.hidden == "record" }
        if (paused.isNotEmpty()) {
            text(activity.getString(R.string.sambhavna_held_record, paused.joinToString(", ") { SambhavnaText.tab(activity, it.kind) }), R.color.warn, 12f, top = 8)
        }
        text(activity.getString(R.string.sambhavna_caution), R.color.text_secondary, 11f, top = 16)
    }

    private fun addTabs(shown: List<SambhavnaBook.Target>) {
        val group = ChipGroup(activity).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        for (each in shown) {
            val chip = ChipChoiceBinding.inflate(activity.layoutInflater, group, true).root
            chip.id = View.generateViewId()
            chip.text = SambhavnaText.tab(activity, each.kind)
            chip.isChecked = each.kind == tab
            chip.setOnClickListener {
                if (tab != each.kind) {
                    tab = each.kind
                    render()
                }
            }
        }
        ui.listItems.addView(group, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun addCard(target: SambhavnaBook.Target, pick: SambhavnaBook.Pick) {
        val card = ItemHelpBinding.inflate(activity.layoutInflater, ui.listItems, true)
        card.helpTitle.text = activity.getString(R.string.sambhavna_card_title, pick.symbol, StockFormat.price(pick.close), SambhavnaText.pct(pick.pastHit))
        card.helpTitle.setTextColor(ContextCompat.getColor(activity, R.color.bull))
        val gain = SambhavnaText.pct(target.gain)
        val lines = listOfNotNull(
            activity.getString(R.string.sambhavna_card_target, SambhavnaText.targetPrice(pick, target), gain, SambhavnaText.within(activity, target.kind)),
            target.check?.restUp?.let { activity.getString(R.string.sambhavna_card_rest, SambhavnaText.pct(it)) },
            activity.getString(R.string.sambhavna_card_why, SambhavnaText.why(activity, pick)),
            activity.getString(
                R.string.sambhavna_card_past,
                StockFormat.count(pick.pastNamed),
                StockFormat.count(Math.round(pick.pastNamed * pick.pastHit).toInt()),
            ),
        )
        card.helpBody.text = lines.joinToString("\n")
        card.helpBody.isVisible = true
        card.root.setOnClickListener { onSymbol(pick.symbol) }
    }

    private fun addRecord(target: SambhavnaBook.Target) {
        val r = target.record ?: return
        val sessions = r.sessions ?: 30
        if (r.named == 0) {
            text(activity.getString(R.string.sambhavna_record_empty, sessions), R.color.text_secondary, 12.5f, top = 16)
        } else {
            val hits = Math.round(r.named * (r.hit ?: 0.0)).toInt()
            text(
                activity.getString(R.string.sambhavna_record, sessions, r.named, hits, SambhavnaText.pct(r.hit), SambhavnaText.pct(r.lost)),
                R.color.text_primary,
                13f,
                top = 16,
            )
        }
        r.locked?.takeIf { it > 0 }?.let {
            text(activity.getString(R.string.sambhavna_record_locked, SambhavnaText.pct(it)), R.color.text_secondary, 12f, top = 2)
        }
        r.pending?.takeIf { it > 0 }?.let {
            text(activity.getString(R.string.sambhavna_record_pending, it), R.color.text_secondary, 12f, top = 2)
        }
    }

    private fun text(value: String, colour: Int, size: Float, top: Int = 10): TextView {
        val view = TextView(activity).apply {
            text = value
            setTextColor(ContextCompat.getColor(activity, colour))
            textSize = size
        }
        ui.listItems.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (top * dp).toInt()
        })
        return view
    }
}
