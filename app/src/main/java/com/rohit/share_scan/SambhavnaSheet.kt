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
 * 🎯 संभावना, from the main screen's chip or the evening's notice: one tab per target whose check ran
 * ([SambhavnaBook.tabs]), each with what the target means, how its check went, a card per named share (the chance,
 * the target, how the rest did, why, how many like it got there) and the target's track record at the bottom. A
 * target that failed its check or record ([SambhavnaBook.Target.held]) has its tab marked ⚠ and a warning on top, and
 * the sheet opens on one that passed. A tab with no names says "आज कोई पक्का share नहीं". The कल 5% उछाल tab also
 * shows its signs, how all shares with its base signs did against the learning's top 10, and what the risers had in
 * common, above its numbered names. A fresh file is fetched as the sheet opens when one is due.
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
        val tabs = book.tabs
        val target = tabs.firstOrNull { it.kind == tab } ?: tabs.firstOrNull { it.kind == book.opening }
        tab = target?.kind
        if (target == null) {
            text(activity.getString(R.string.sambhavna_no_tabs), R.color.text_secondary, 13.5f, top = 8)
        } else {
            if (tabs.size > 1) addTabs(tabs)
            if (target.held) addWarning(target)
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
            target.signs?.let {
                addSigns(target, it)
                addCommon(it)
            }
            if (target.picks.isEmpty()) {
                text(activity.getString(R.string.sambhavna_none), R.color.text_primary, 15f, top = 16)
                val why = if (target.signs != null) R.string.sambhavna_jump_none else R.string.sambhavna_none_body
                text(activity.getString(why), R.color.text_secondary, 12.5f, top = 4)
            }
            val numbered = target.signs != null
            target.picks.forEachIndexed { i, pick -> addCard(target, pick, if (numbered) i + 1 else null) }
            addRecord(target)
        }
        val unchecked = book.unchecked
        if (unchecked.isNotEmpty()) {
            text(activity.getString(R.string.sambhavna_held, unchecked.joinToString(", ") { SambhavnaText.tab(activity, it.kind) }), R.color.text_secondary, 12f, top = 16)
        }
        text(activity.getString(R.string.sambhavna_caution), R.color.text_secondary, 11f, top = 16)
    }

    private fun addTabs(tabs: List<SambhavnaBook.Target>) {
        val group = ChipGroup(activity).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        for (each in tabs) {
            val chip = ChipChoiceBinding.inflate(activity.layoutInflater, group, true).root
            chip.id = View.generateViewId()
            val name = SambhavnaText.tab(activity, each.kind)
            chip.text = if (each.held) activity.getString(R.string.sambhavna_tab_held, name) else name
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

    /** A held tab's warning: why its names do not count, from its check, or from its live record when that held it. */
    private fun addWarning(target: SambhavnaBook.Target) {
        val r = target.record
        val warning = if (target.hidden == "record" && r != null && r.named > 0) {
            activity.getString(R.string.sambhavna_held_live, r.sessions ?: 30, r.named, SambhavnaText.pct(r.hit), SambhavnaText.pct(r.lost))
        } else {
            val c = target.check ?: return
            activity.getString(R.string.sambhavna_held_check, c.named, SambhavnaText.pct(c.hit), SambhavnaText.pct(c.lost))
        }
        text(warning, R.color.bear, 13f, top = 12)
    }

    /**
     * The jump tab's signs: how every share with the four base signs did in the check against the learning's top 10 a
     * day, the signs tonight's names all carry, and what the weekly learning added (or the best it tried that did not
     * hold on unseen sessions).
     */
    private fun addSigns(target: SambhavnaBook.Target, signs: SambhavnaBook.Signs) {
        val evenings = target.check?.evenings
        target.pool?.let { p ->
            val perDay = evenings?.takeIf { it > 0 }?.let { Math.round(p.named.toDouble() / it).toString() } ?: "—"
            text(
                activity.getString(R.string.sambhavna_jump_pool, StockFormat.count(p.named), perDay, SambhavnaText.pct(p.hit), SambhavnaText.pct(p.lost)),
                R.color.text_secondary,
                12.5f,
                top = 6,
            )
        }
        target.top10?.let { t ->
            text(activity.getString(R.string.sambhavna_jump_top10, SambhavnaText.pct(t.hit), SambhavnaText.pct(t.lost)), R.color.text_secondary, 12.5f, top = 4)
        }
        text(activity.getString(R.string.sambhavna_signs_title), R.color.text_primary, 14f, top = 14)
        val lines = signs.base.mapNotNull { SambhavnaText.sign(activity, it, withDay = false) } + signs.added.mapNotNull { SambhavnaText.sign(activity, it) }
        text(lines.joinToString("\n"), R.color.text_primary, 13f, top = 4)
        if (signs.unknown > 0) text(activity.getString(R.string.sambhavna_signs_unknown, signs.unknown), R.color.text_secondary, 12f, top = 2)
        if (signs.added.isEmpty()) {
            val tried = signs.tried?.let { SambhavnaText.sign(activity, it, withDay = false) }
            val none = activity.getString(R.string.sambhavna_signs_none_added)
            text(if (tried != null) none + "\n" + activity.getString(R.string.sambhavna_signs_tried) + "\n" + tried else none, R.color.text_secondary, 12f, top = 4)
        }
    }

    /** What the shares that rose 2, 3 and 5% the next day had in common before it, against the rest. */
    private fun addCommon(signs: SambhavnaBook.Signs) {
        val parts = signs.common.mapNotNull { (rise, rows) ->
            val lines = rows.take(COMMON_LINES).mapNotNull { SambhavnaText.common(activity, it) }
            if (lines.isEmpty()) null else (listOf(activity.getString(R.string.sambhavna_common_rise, rise)) + lines).joinToString("\n")
        }
        if (parts.isEmpty()) return
        text(activity.getString(R.string.sambhavna_common_title), R.color.text_primary, 14f, top = 18)
        text(parts.joinToString("\n\n"), R.color.text_secondary, 12.5f, top = 4)
    }

    private fun addCard(target: SambhavnaBook.Target, pick: SambhavnaBook.Pick, number: Int? = null) {
        val card = ItemHelpBinding.inflate(activity.layoutInflater, ui.listItems, true)
        val title = activity.getString(R.string.sambhavna_card_title, pick.symbol, StockFormat.price(pick.close), SambhavnaText.pct(pick.pastHit))
        card.helpTitle.text = number?.let { activity.getString(R.string.sambhavna_card_numbered, it, title) } ?: title
        card.helpTitle.setTextColor(ContextCompat.getColor(activity, if (target.held) R.color.warn else R.color.bull))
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

    private companion object {
        /** Of each rise's list, the codes shown, most telling first. */
        const val COMMON_LINES = 3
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
