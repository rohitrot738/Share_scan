package com.rohit.share_scan

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.view.MenuCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.rohit.share_scan.databinding.ChipTargetPickBinding
import com.rohit.share_scan.databinding.ItemHelpBinding
import com.rohit.share_scan.databinding.SheetListBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 🎯 संभावना, from the main screen's tile or the evening's notice: one tab per target whose check ran
 * ([SambhavnaBook.tabs]), each with what the target means, how its check went, a card per named share (the chance,
 * the target, how the rest did, why, how many like it got there) and the target's track record at the bottom. A
 * target that failed its check or record ([SambhavnaBook.Target.held]) has its tab marked ⚠ and a warning on top, and
 * the sheet opens on one that passed. A tab with no names says "आज कोई पक्का share नहीं". The कल 5% उछाल tab also
 * shows its signs, how all shares with its base signs did against the learning's top 10, and what the risers had in
 * common, above its numbered names. A fresh file is fetched as the sheet opens when one is due.
 *
 * The tabs are picked from one drop-down at the top (the targets, then the two checks). After the targets come two
 * more tabs: 🔍 उछाल की जाँच (the latest session's 8%+ risers and what the evening before knew
 * of each, [SambhavnaBook.jumps]) and 🚀 उछाल शुरू (the morning table, [SambhavnaBook.early], and today's 2–8% risers
 * the scans found, [EarlyToday]); the latter is marked ⚠ when its table failed its check or is stale.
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
    private var extra: Extra? = null
    private var checked = false
    /** The folded cards opened while the sheet is open ([foldCard]). */
    private val open = mutableSetOf<String>()

    /** The tabs after the targets'. */
    private enum class Extra { JUMPS, EARLY }

    fun show(): BottomSheetDialog {
        ui.sheetTopBar.sheetTitle.setText(R.string.sambhavna_title)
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
        val today = MarketClock.now().toLocalDate()
        ui.listSubtitle.text = SambhavnaText.subtitle(activity, book, today)
        val tabs = book.tabs
        val early = ScanEngine.earlyToday(activity)
        val extras = buildList {
            if (book.jumps != null) add(Extra.JUMPS)
            if (book.early != null || (early.date == today && early.items.isNotEmpty())) add(Extra.EARLY)
        }
        var showing = extra?.takeIf { it in extras }
        val target = if (showing != null) null else tabs.firstOrNull { it.kind == tab } ?: tabs.firstOrNull { it.kind == book.opening }
        if (target == null && showing == null) showing = extras.firstOrNull()
        tab = target?.kind ?: tab
        extra = showing
        if (tabs.size + extras.size > 1) addTabs(tabs, extras, target?.kind, showing, today)
        if (showing == Extra.JUMPS) {
            book.jumps?.let(::addJumps)
        } else if (showing == Extra.EARLY) {
            addEarly(book.early, early, today)
        } else if (target == null) {
            text(activity.getString(R.string.sambhavna_no_tabs), R.color.text_secondary, 13.5f, top = 8)
        } else {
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
            if (target.kind == SambhavnaBook.Kind.QUIET5) addQuietPool(target)
            if (target.picks.isEmpty()) {
                text(activity.getString(R.string.sambhavna_none), R.color.text_primary, 15f, top = 16)
                val why = if (target.signs != null) R.string.sambhavna_jump_none else R.string.sambhavna_none_body
                text(activity.getString(why), R.color.text_secondary, 12.5f, top = 4)
            }
            val numbered = target.signs != null
            target.picks.forEachIndexed { i, pick -> addCard(target, pick, if (numbered) i + 1 else null) }
            addRecord(target)
            addCandles(target)
        }
        if (showing != null) return
        val unchecked = book.unchecked
        if (unchecked.isNotEmpty()) {
            text(activity.getString(R.string.sambhavna_held, unchecked.joinToString(", ") { SambhavnaText.tab(activity, it.kind) }), R.color.text_secondary, 12f, top = 16)
        }
        text(activity.getString(R.string.sambhavna_caution), R.color.text_secondary, 11f, top = 16)
    }

    /**
     * The targets and the two tabs after them in one drop-down instead of rows of chips over the names: a chip with
     * the one showing (⚠ before a held one) and ▾, and the list it opens with the targets, then 🔍 and 🚀 under a line,
     * the one showing ticked.
     */
    private fun addTabs(tabs: List<SambhavnaBook.Target>, extras: List<Extra>, selected: SambhavnaBook.Kind?, showing: Extra?, today: java.time.LocalDate) {
        class Choice(val name: String, val group: Int, val on: Boolean, val pick: () -> Unit)
        fun label(name: String, held: Boolean) = if (held) activity.getString(R.string.sambhavna_tab_held, name) else name
        val choices = tabs.map { each ->
            Choice(label(SambhavnaText.tab(activity, each.kind), each.held), TARGETS, showing == null && each.kind == selected) {
                tab = each.kind
                extra = null
            }
        } + extras.map { each ->
            val (name, held) = when (each) {
                Extra.JUMPS -> activity.getString(R.string.jumps_tab) to false
                Extra.EARLY -> activity.getString(R.string.early_tab) to (book.early?.let { !it.passes || !it.fresh(today) } ?: true)
            }
            Choice(label(name, held), CHECKS, showing == each) { extra = each }
        }
        val chip = ChipTargetPickBinding.inflate(activity.layoutInflater, ui.listItems, false).root
        // None showing only when the opening target is missing from the file: the chip then just asks for one.
        val now = choices.firstOrNull { it.on }?.name ?: activity.getString(R.string.sambhavna_pick)
        chip.text = now
        chip.contentDescription = activity.getString(R.string.sambhavna_pick_described, now)
        fun open() {
            val popup = PopupMenu(activity, chip)
            choices.forEachIndexed { index, choice -> popup.menu.add(choice.group, index, index, choice.name).isChecked = choice.on }
            popup.menu.setGroupCheckable(TARGETS, true, true)
            popup.menu.setGroupCheckable(CHECKS, true, true)
            MenuCompat.setGroupDividerEnabled(popup.menu, true)
            popup.setOnMenuItemClickListener { item ->
                val choice = choices[item.itemId]
                if (!choice.on) {
                    choice.pick()
                    render()
                }
                true
            }
            popup.show()
        }
        chip.setOnClickListener { open() }
        chip.setOnCloseIconClickListener { open() }
        ui.listItems.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** 🔍 उछाल की जाँच: how many risers were foreseen, a card for each, what the risers had in common. */
    private fun addJumps(j: SambhavnaBook.Jumps) {
        text(activity.getString(R.string.jumps_body, j.session?.let(BigMoneyText::day) ?: "—"), R.color.text_secondary, 13f, top = 12)
        // With no chances kept the evening before, there is no top-50 count to give.
        val summary = if (j.kept) {
            activity.getString(R.string.jumps_summary, j.count, j.caught, j.top50)
        } else {
            activity.getString(R.string.jumps_summary_unkept, j.count, j.caught)
        }
        text(summary, R.color.text_primary, 14f, top = 8)
        if (!j.kept) text(activity.getString(R.string.jumps_not_kept), R.color.text_secondary, 12f, top = 2)
        j.log30?.takeIf { it.sessions > 1 }?.let {
            text(activity.getString(R.string.jumps_log, it.sessions, it.risers, it.caught, it.top50), R.color.text_secondary, 12.5f, top = 4)
        }
        if (j.risers.isEmpty()) text(activity.getString(R.string.jumps_none), R.color.text_primary, 15f, top = 16)
        j.risers.forEach(::addRiser)
        if (j.count > j.risers.size) {
            text(activity.getString(R.string.jumps_more, j.count - j.risers.size, j.risers.size), R.color.text_secondary, 12f, top = 8)
        }
        val lines = j.common.take(COMMON_LINES + 2).mapNotNull { SambhavnaText.common(activity, it) }
        if (lines.isNotEmpty()) {
            text(activity.getString(R.string.jumps_common_title), R.color.text_primary, 14f, top = 18)
            text(lines.joinToString("\n"), R.color.text_secondary, 12.5f, top = 4)
        }
        text(activity.getString(R.string.jumps_caution), R.color.text_secondary, 11f, top = 16)
    }

    private fun addRiser(r: SambhavnaBook.Riser) {
        val card = ItemHelpBinding.inflate(activity.layoutInflater, ui.listItems, true)
        card.helpTitle.text = activity.getString(R.string.jumps_card_title, r.symbol, SambhavnaNumbers.signed(r.rise))
        val foreseen = r.named.isNotEmpty() || (r.rank ?: Int.MAX_VALUE) <= JUMP_TOP
        card.helpTitle.setTextColor(ContextCompat.getColor(activity, if (foreseen) R.color.bull else R.color.text_primary))
        val deal = r.dealNet5?.let { v ->
            if (SambhavnaSigns.noDeal("deal_net5", v)) {
                activity.getString(R.string.jumps_card_no_deal)
            } else {
                SambhavnaSigns.number("deal_net5", v)?.let {
                    activity.getString(if (SambhavnaSigns.netSell("deal_net5", v)) R.string.sambhavna_unit_net_sell else R.string.sambhavna_unit_net_buy, it)
                }
            }
        }
        // Each part only when its store had numbers for that session, so a gap in a store adds no row of dashes.
        val news = listOfNotNull(
            if (r.deliv != null || deal != null) {
                activity.getString(R.string.jumps_card_news, r.deliv?.let { SambhavnaSigns.number("deliv", it) } ?: "—", deal ?: "—")
            } else {
                null
            },
            if (r.filings != null || r.filingsDay != null) {
                activity.getString(R.string.jumps_card_filings, r.filings?.toString() ?: "—", r.filingsDay?.toString() ?: "—")
            } else {
                null
            },
        ).joinToString(" · ").ifEmpty { null }
        val lines = listOfNotNull(
            activity.getString(R.string.jumps_card_open, r.gap?.let(SambhavnaNumbers::signed) ?: "—", r.vol?.let(::oneDecimal) ?: "—"),
            when {
                r.locked -> activity.getString(R.string.jumps_card_locked)
                r.atHigh -> activity.getString(R.string.jumps_card_at_high)
                else -> null
            },
            r.secChg1?.takeIf { r.sector.isNotEmpty() }?.let { activity.getString(R.string.jumps_card_sector, r.sector, SambhavnaNumbers.signed(it)) },
            if (r.chance != null && r.rank != null) {
                activity.getString(R.string.jumps_card_chance, SambhavnaText.pct(r.chance), StockFormat.count(r.rank))
            } else {
                activity.getString(R.string.jumps_card_no_chance)
            },
            r.signs?.let { activity.getString(R.string.jumps_card_signs, it) },
            if (r.named.isNotEmpty()) {
                activity.getString(R.string.jumps_card_named, r.named.joinToString(", ") { SambhavnaText.tab(activity, it) })
            } else {
                activity.getString(R.string.jumps_card_not_named)
            },
            news,
        )
        card.helpBody.text = lines.joinToString("\n")
        card.helpBody.isVisible = true
        card.root.setOnClickListener { onSymbol(r.symbol) }
    }

    /** 🚀 उछाल शुरू: the table and its check, then today's 2–8% risers from the latest morning scan. */
    private fun addEarly(table: EarlyBook?, early: EarlyToday, today: java.time.LocalDate) {
        if (table == null) {
            text(activity.getString(R.string.early_no_table), R.color.text_secondary, 13f, top = 12)
        } else {
            val c = table.check
            val warning = when {
                !table.fresh(today) -> activity.getString(R.string.early_stale, table.to?.let(BigMoneyText::day) ?: "—")
                c == null -> activity.getString(R.string.early_no_check, table.sessions)
                // No cell alerting leaves no hit or mean to quote, only why there were no alerts.
                !c.passes && c.alerts == 0 -> activity.getString(R.string.early_held_none, c.sessions)
                !c.passes -> activity.getString(R.string.early_held, c.sessions, c.alerts, SambhavnaText.pct(c.hit), SambhavnaNumbers.signed(c.mean))
                else -> null
            }
            warning?.let { text(it, R.color.bear, 13f, top = 12) }
            text(activity.getString(R.string.early_body, table.sessions), R.color.text_secondary, 13f, top = 12)
            table.base?.let { text(activity.getString(R.string.early_base, StockFormat.count(it.n), SambhavnaText.pct(it.hit)), R.color.text_secondary, 12.5f, top = 6) }
            if (c != null && c.passes) {
                text(
                    activity.getString(R.string.early_check, c.sessions, c.alerts, SambhavnaText.pct(c.hit), SambhavnaNumbers.signed(c.mean), SambhavnaText.pct(c.lost)),
                    R.color.text_secondary,
                    12.5f,
                    top = 4,
                )
            }
            addEarlyTimes(table)
        }
        val items = if (early.date == today) early.items else emptyList()
        if (items.isEmpty()) {
            text(activity.getString(R.string.early_none_today), R.color.text_primary, 15f, top = 16)
        } else {
            text(activity.getString(R.string.early_today, early.time ?: "—"), R.color.text_primary, 14f, top = 16)
            items.forEach(::addEarlyCard)
        }
        text(activity.getString(R.string.early_caution), R.color.text_secondary, 11f, top = 16)
    }

    private fun addEarlyCard(i: EarlyToday.Item) {
        val card = ItemHelpBinding.inflate(activity.layoutInflater, ui.listItems, true)
        card.helpTitle.text = activity.getString(if (i.alert) R.string.early_card_alert else R.string.early_card_title, i.symbol, SambhavnaNumbers.signed(i.rise))
        card.helpTitle.setTextColor(ContextCompat.getColor(activity, if (i.alert) R.color.bull else R.color.text_primary))
        val off = if (i.offHigh > -0.0005) {
            activity.getString(R.string.early_at_high)
        } else {
            activity.getString(R.string.early_off_high, String.format(java.util.Locale.US, "%.1f%%", -i.offHigh * 100))
        }
        val lines = listOfNotNull(
            activity.getString(R.string.early_card_now, i.k, oneDecimal(i.pace), off),
            if (i.jumper) activity.getString(R.string.early_card_jumper) else null,
            if (i.n > 0) {
                activity.getString(R.string.early_card_cell, StockFormat.count(i.n), SambhavnaText.pct(i.hit), SambhavnaNumbers.signed(i.mean))
            } else {
                activity.getString(R.string.early_card_no_cell)
            },
        )
        card.helpBody.text = lines.joinToString("\n")
        card.helpBody.isVisible = true
        card.root.setOnClickListener { onSymbol(i.symbol) }
    }

    /**
     * A card that opens on a tap: [title] and [titleOpen] (▾ / ▴) over [body]. Closed at first, so the names stay
     * near the top; [open] remembers it while the sheet is open.
     */
    private fun foldCard(title: String, titleOpen: String, body: String, key: String) {
        val card = ItemHelpBinding.inflate(activity.layoutInflater, ui.listItems, true)
        fun show() {
            val on = key in open
            card.helpTitle.text = if (on) titleOpen else title
            card.helpBody.isVisible = on
        }
        card.helpBody.text = body
        show()
        card.root.setOnClickListener {
            if (!open.remove(key)) open.add(key)
            show()
        }
    }

    /**
     * 🕯 किस candle से कितना सही: the target's names learned with each other candle added, against the daily learning on
     * the same windows, and which it kept; before its first comparison, how much data each candle has.
     */
    private fun addCandles(target: SambhavnaBook.Target) {
        val c = target.candles
        val lines = mutableListOf(activity.getString(R.string.candles_intro))
        book.candlesMade?.let { lines += activity.getString(R.string.candles_made, BigMoneyText.day(it)) }
        if (c == null) {
            lines += activity.getString(R.string.candles_none)
            SambhavnaSigns.CANDLES.forEach { frame ->
                lines += waiting(frame, book.candleDays[frame] ?: 0, book.candlesNeeded)
            }
        } else {
            lines += if (c.kept.isEmpty()) {
                activity.getString(R.string.candles_kept_none)
            } else {
                activity.getString(R.string.candles_kept_line, c.kept.joinToString(", ") { SambhavnaText.candle(activity, it) })
            }
            // The compared candles first, the ones still gathering data (⏳) after them.
            c.rows.sortedBy { it.status == SambhavnaBook.CandleStatus.WAITING || it.hit == null }.forEach { r ->
                val name = SambhavnaText.candle(activity, r.frame)
                lines += if (r.status == SambhavnaBook.CandleStatus.WAITING || r.hit == null) {
                    waiting(r.frame, r.sessions, r.needed)
                } else {
                    val verdict = activity.getString(
                        when (r.status) {
                            SambhavnaBook.CandleStatus.KEPT -> R.string.candles_kept
                            SambhavnaBook.CandleStatus.BETTER -> R.string.candles_better
                            else -> R.string.candles_no_gain
                        },
                    )
                    activity.getString(
                        R.string.candles_row, name, SambhavnaText.pct(r.hit), SambhavnaText.pct(r.baseHit), SambhavnaText.pct(r.lost),
                        SambhavnaText.pct(r.baseLost), StockFormat.count(r.named ?: 0),
                    ) + " · " + verdict
                }
            }
        }
        foldCard(
            activity.getString(R.string.candles_title), activity.getString(R.string.candles_title_open),
            lines.joinToString("\n"), "candles:${target.kind.id}",
        )
    }

    /** "⏳ 5 मिनट: 60 दिन का data, तुलना 189 दिन पर", or ready for Saturday's comparison. */
    private fun waiting(frame: String, sessions: Int, needed: Int): String {
        val name = SambhavnaText.candle(activity, frame)
        return if (sessions < needed) {
            activity.getString(R.string.candles_waiting, name, sessions, needed)
        } else {
            activity.getString(R.string.candles_ready, name, sessions)
        }
    }

    /** ⏱ किस समय कितना सही: each checkpoint's past chances and the check's notices at it. */
    private fun addEarlyTimes(table: EarlyBook) {
        val times = table.times.ifEmpty { EarlyMove.CHECKPOINTS.map { EarlyBook.Time(it, 0, null, null, 0, null) } }
        val lines = listOf(activity.getString(R.string.early_times_intro)) + times.map { t ->
            val clock = java.time.LocalTime.of(9, 15).plusMinutes(t.k.toLong()).toString()
            when {
                t.n == 0 || t.hit == null -> activity.getString(R.string.early_time_empty, clock, t.k)
                t.alerts > 0 -> activity.getString(
                    R.string.early_time_row, clock, t.k, StockFormat.count(t.n), SambhavnaText.pct(t.hit), t.alerts, SambhavnaText.pct(t.alertHit),
                )
                else -> activity.getString(R.string.early_time_row_quiet, clock, t.k, StockFormat.count(t.n), SambhavnaText.pct(t.hit))
            }
        }
        foldCard(activity.getString(R.string.early_times_title), activity.getString(R.string.early_times_title_open), lines.joinToString("\n"), "times")
    }

    private fun oneDecimal(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)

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

    /** The quiet tab's yardstick: how every quiet share did in the check, which its five names have to beat. */
    private fun addQuietPool(target: SambhavnaBook.Target) {
        val p = target.pool ?: return
        val evenings = target.check?.evenings
        val perDay = evenings?.takeIf { it > 0 }?.let { Math.round(p.named.toDouble() / it).toString() } ?: "—"
        text(
            activity.getString(R.string.sambhavna_quiet_pool, StockFormat.count(p.named), perDay, SambhavnaText.pct(p.hit), SambhavnaText.pct(p.lost)),
            R.color.text_secondary,
            12.5f,
            top = 6,
        )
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
        val fall = target.kind.fall
        card.helpTitle.setTextColor(ContextCompat.getColor(activity, if (target.held) R.color.warn else if (fall) R.color.bear else R.color.bull))
        val gain = SambhavnaText.pct(target.gain)
        val lines = listOfNotNull(
            activity.getString(
                if (fall) R.string.sambhavna_card_target_fall else R.string.sambhavna_card_target,
                SambhavnaText.targetPrice(pick, target),
                gain,
                SambhavnaText.within(activity, target.kind),
            ),
            target.check?.restUp?.let {
                activity.getString(if (fall) R.string.sambhavna_card_rest_fall else R.string.sambhavna_card_rest, SambhavnaText.pct(it))
            },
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
            val locked = if (target.kind.fall) R.string.sambhavna_record_locked_fall else R.string.sambhavna_record_locked
            text(activity.getString(locked, SambhavnaText.pct(it)), R.color.text_secondary, 12f, top = 2)
        }
        r.pending?.takeIf { it > 0 }?.let {
            text(activity.getString(R.string.sambhavna_record_pending, it), R.color.text_secondary, 12f, top = 2)
        }
    }

    private companion object {
        /** The drop-down's two parts: the targets, and 🔍 / 🚀 under a line. */
        const val TARGETS = 1
        const val CHECKS = 2
        /** Of each rise's list, the codes shown, most telling first. */
        const val COMMON_LINES = 3

        /** "Foreseen" by chance: in the top 50 that evening, as the learner counts it. */
        const val JUMP_TOP = 50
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
