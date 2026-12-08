package com.rohit.share_scan

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.tabs.TabLayout
import com.rohit.share_scan.Cr360Book.Fact
import com.rohit.share_scan.databinding.ItemCr360HistoryChartBinding
import com.rohit.share_scan.databinding.ItemCr360HistoryTableBinding
import com.rohit.share_scan.databinding.ItemDetailLevelBinding
import com.rohit.share_scan.databinding.ItemDetailScoreBinding
import com.rohit.share_scan.databinding.ItemDetailStatBinding
import com.rohit.share_scan.databinding.ItemNewsBinding
import com.rohit.share_scan.databinding.ItemProductTileBinding
import com.rohit.share_scan.databinding.SheetStockDetailBinding
import com.rohit.share_scan.databinding.SheetTradeWindowBinding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bottom sheet with everything one scan knows about a stock: header, then two tabs, जानकारी (price chart with the
 * trade-plan levels, how the score was built and the key numbers) and खबरें (its filings and articles,
 * [NewsRepository]), plus a chart button and buttons that open the stock in a trading app ([BrokerOpener]). A tap on the
 * chart opens the trade window ([openTrade]) with the targets by horizon and the [TradePlan].
 * Sections whose data the scan did not provide (no [PriceStructure], no score parts) stay hidden.
 */
class StockDetailSheet internal constructor(
    private val activity: AppCompatActivity,
    private val stock: ScanResult,
    private val chartSite: ChartSite = ChartSite.TRADINGVIEW,
    /** On the watchlist, so its plan drives breakout, target and stop alerts. */
    private val starred: Boolean = false,
    /** Watchlist alerts are on in Settings. */
    private val alerts: Boolean = false,
    /** Where the stock's alerts stand ([WatchAlerts]); null before its first check. */
    private val alert: WatchAlerts.State? = null,
    /** The stock's 360CR from the daily file; null when the file does not have it (yet). */
    private val cr360: Cr360Book.Entry? = null,
    /** The evening's बड़े पैसे की चाल file ([BigMoneyBook]); its card says when the file or the stock is missing. */
    private val bigMoney: BigMoneyBook = BigMoneyBook.EMPTY,
    /** The learned setups; once there are some, they take the place of the app's own setups and figures. */
    private val setups: SetupBook = SetupBook.EMPTY,
    /** Opens on the खबरें tab (from a 📰 mark or a news notification) rather than on जानकारी. */
    private val openOnNews: Boolean = false,
    /** Opens directly on this stock's own Footprint tab. */
    private val openOnOrderFlow: Boolean = false,
    /** Imported normalized executed trades; only this stock's symbol is read on this sheet. */
    private val orderFlowDataset: OrderFlowDataset? = null,
    /** Opens the CSV picker; importing returns to this same stock's Order Flow tab. */
    private val onImportOrderFlow: (() -> Unit)? = null,
    /** What the company makes ([ProductBook.of]), the main one first. */
    private val products: List<String> = emptyList(),
    /** Its logo, its website's picture and its products' photos, carried in the app; null when none were found. */
    private val photos: ProductPhotos.Company? = null,
    /** A product's tap: the list shows the companies making it ([Products] key); null leaves the products still. */
    private val onProduct: ((String) -> Unit)? = null,
) {
    private val dialog = BottomSheetDialog(activity)
    private val ui = SheetStockDetailBinding.inflate(activity.layoutInflater)
    /** The trade window ([openTrade]): the chart large, the targets by horizon and the trade plan, opened from the chart. */
    private val trade = SheetTradeWindowBinding.inflate(activity.layoutInflater)
    private var tradeDialog: BottomSheetDialog? = null
    private var intradayAsked = false
    /** The window's sizing, ticket, log, smart-money and odds ([TradeTools]), built when it first opens. */
    private var tools: TradeTools? = null
    /** The trade chart's closes, levels and colour, so the smart-money zones can be drawn on it once they come. */
    private var tradeCloses: List<Double> = emptyList()
    private var tradeLevels: List<PriceChartView.Level> = emptyList()
    private var tradeTrend = 0
    private val structure: PriceStructure? = stock.structure
    /** The learned stop and Target 1 for this stock ([SetupBook.planFor]); null keeps the app's own. */
    private val learnedPlan: PlanTuner.Choice? = setups.planFor(stock.setupMask)
    private val plan: TradePlan? = structure?.let { TradePlan.of(stock.price, it, learnedPlan?.shape ?: PlanShape.OWN) }
    /** The R/S history once its file came (null before, or when there is none). */
    private var history: Cr360History? = null
    private var historyCame = false
    /** The R/S card's parts and its insider and deals lines, each opening into the data behind it. */
    private val openers = ArrayList<Opener>()
    /** The valuation framework's part of the R/S card; null for a file built before the framework. */
    private val framework: Cr360FrameworkCard? = cr360?.let { Cr360Framework.of(it.facts) }?.let { Cr360FrameworkCard(activity, it, stock) }

    fun show(): BottomSheetDialog {
        bindHeader()
        bindTabs()
        bindOrderFlow()
        bindHorizons()
        bindProducts()
        bindChart()
        bindRange()
        bindPlan()
        bindNews()
        bindScore()
        bindCr360()
        bindCr360History()
        bindStats()
        // The R/S history and the key figures open and close on a tap on their headings, like the score's parts.
        fold(ui.detailCr360HistoryTitle, ui.detailCr360HistoryStatus, ui.detailCr360History)
        fold(ui.detailStatsTitle, ui.detailStats)
        bindMoat()
        BigMoneyCard(activity, bigMoney, stock.symbol).bind(ui.detailBigMoney)
        ui.detailNoStructure.isVisible = structure == null
        OpenApps.bind(activity, stock, chartSite, ui.detailOpenChart, ui.detailOpenGroww, ui.detailOpenAngelOne, ui.detailOpenZerodha)

        val height = (activity.resources.displayMetrics.heightPixels * 0.9f).toInt()
        dialog.setContentView(ui.root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
        if (activity.wearsFlat) ui.root.keepFlat()
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        watchLive()
        dialog.show()
        return dialog
    }

    /** The latest session from Yahoo ([IntradayRepository.session]): the live price and today's minutes; null until read. */
    private var session: IntradayRepository.Session? = null
    private var liveJob: Job? = null

    /** When the Order Flow tab's estimate was last drawn from fresh minutes. */
    private var flowDrawnAt = 0L

    /**
     * While the sheet is open and the app on the screen, in market hours: the price, today's chart and the Order Flow
     * estimate kept fresh every [DETAIL_MS] ([refreshLive]). Ends when the sheet closes.
     */
    private fun watchLive() {
        liveJob = activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    if (MarketClock.isOpen(MarketClock.now())) refreshLive()
                    delay(DETAIL_MS)
                }
            }
        }
        dialog.setOnDismissListener {
            liveJob?.cancel()
            stopFeed()
        }
    }

    /** Reads the latest session once, then shows it: price, the आज chart when picked, the Order Flow tab when open. */
    private suspend fun refreshLive() {
        val fresh = withContext(Dispatchers.IO) { runCatching { IntradayRepository.session(stock, DETAIL_MS) }.getOrNull() } ?: return
        session = fresh
        bindPrice(fresh.quote)
        if (chartToday) drawChart()
        val now = System.currentTimeMillis()
        val imported = orderFlowDataset?.barsBySymbol?.get(stock.symbol.uppercase(Locale.US)).orEmpty()
        if (ui.detailOrderFlowSection.isVisible && imported.isEmpty() && fresh.candles.isNotEmpty() && now - flowDrawnAt >= FLOW_MS) {
            flowCandles = fresh.candles
            flowDrawnAt = now
            // Live bars redraw themselves ([drawLive]); the estimate before them does not change.
            if (liveBars() == null) bindOrderFlow()
        }
    }

    /** The price and today's move: [quote]'s while it is fresh ([LiveQuotes]), with its time; else the scan's. */
    private fun bindPrice(quote: LiveQuote?) {
        val shown = LiveQuotes.applyTo(stock, quote, System.currentTimeMillis())
        ui.detailPrice.text = rupees(shown.price)
        val change = MoveText.both(activity, shown)
        // "● LIVE 10:42:15" on a line of its own for Yahoo's latest price, so the symbol keeps its room; "… · LIVE"
        // for a scan of the trading session (the template with nothing in its place gives the suffix).
        ui.detailChange.text = when {
            quote != null && shown !== stock ->
                android.text.SpannableStringBuilder(change).append(activity.getString(R.string.detail_live_at, "", LIVE_TIME.format(Instant.ofEpochMilli(quote.at))))
            stock.live -> android.text.SpannableStringBuilder(change).append(activity.getString(R.string.detail_live_change, ""))
            else -> change
        }
    }

    /** The chart shows today's minutes ([drawToday]) rather than the scan's daily closes. */
    private var chartToday = false
    private var monthsPeriod: CharSequence = ""
    private var monthsPeriodColor = 0

    /** The chart's आज / 3 महीने chips: आज first in market hours. Picking आज out of hours reads the last session once. */
    private fun bindRange() {
        if (!ui.detailChartSection.isVisible) return
        monthsPeriod = ui.detailChartPeriod.text
        monthsPeriodColor = ui.detailChartPeriod.currentTextColor
        val group = ui.detailChartRange
        fun chip(label: Int): Chip = (activity.layoutInflater.inflate(R.layout.chip_choice, group, false) as Chip).apply {
            id = View.generateViewId()
            setText(label)
            isCheckable = true
            group.addView(this)
        }
        val today = chip(R.string.detail_chart_today)
        val months = chip(R.string.detail_chart_months)
        chartToday = MarketClock.isOpen(MarketClock.now())
        group.check(if (chartToday) today.id else months.id)
        group.setOnCheckedStateChangeListener { _, checked ->
            chartToday = today.id in checked
            drawChart()
            if (chartToday && session == null) activity.lifecycleScope.launch { refreshLive() }
        }
    }

    /** The picked chart: today's minutes once two are in, else the daily closes [bindChart] drew. */
    private fun drawChart() {
        val today = session?.takeIf { chartToday }
        if (today != null && drawToday(today)) return
        ui.detailChart.setData(tradeCloses, tradeLevels, tradeTrend)
        ui.detailChartPeriod.text = monthsPeriod
        ui.detailChartPeriod.setTextColor(monthsPeriodColor)
    }

    /** Today's one-minute closes with the previous close as a level; false with fewer than two minutes. */
    private fun drawToday(today: IntradayRepository.Session): Boolean {
        val closes = today.candles.map { it.close }.filter { it.isFinite() && it > 0.0 }
        if (closes.size < 2) return false
        val previous = today.quote?.previousClose
        val change = previous?.let { ((today.quote?.price ?: closes.last()) / it - 1.0) * 100.0 }
        val trend = color(if ((change ?: (closes.last() - closes.first())) >= 0.0) R.color.bull else R.color.bear)
        val levels = previous?.let {
            listOf(PriceChartView.Level(it, activity.getString(R.string.detail_chart_previous_close, chartPrice(it)), color(R.color.neutral)))
        }.orEmpty()
        ui.detailChart.setData(closes, levels, trend)
        ui.detailChartPeriod.text = activity.getString(R.string.detail_chart_today_period, change?.let { StockFormat.signedChange(it) }.orEmpty())
        ui.detailChartPeriod.setTextColor(trend)
        ui.detailChart.contentDescription = ui.detailChartPeriod.text
        return true
    }

    private fun bindHeader() {
        val (tierLabel, tierColor, tierContainer) = when (StockFormat.tier(stock.score)) {
            StockFormat.Tier.STRONG -> Triple(R.string.tier_strong, R.color.bull, R.color.bull_container)
            StockFormat.Tier.WATCH -> Triple(R.string.tier_watch, R.color.warn, R.color.warn_container)
            StockFormat.Tier.WEAK -> Triple(R.string.tier_weak, R.color.neutral, R.color.neutral_container)
        }
        ui.detailSymbol.text = stock.symbol
        ui.detailExchange.setText(
            when (stock.market) {
                Market.NSE -> R.string.detail_exchange
                Market.NSE_SME -> R.string.detail_exchange_sme
                Market.BSE -> R.string.detail_exchange_bse
            },
        )
        val name = listOf(StockSearch.shortName(stock.name), stock.sector).filter { it.isNotBlank() }.joinToString(" · ")
        ui.detailName.isVisible = name.isNotEmpty()
        ui.detailName.text = name
        bindPrice(null)

        ui.detailTier.setText(tierLabel)
        ui.detailTier.setTextColor(color(tierColor))
        ui.detailTier.backgroundTintList = ColorStateList.valueOf(color(tierContainer))
        ui.detailScoreBar.setIndicatorColor(color(tierColor))
        ui.detailScoreBar.setProgressCompat((stock.score.coerceIn(0.0, 100.0) * 10).roundToInt(), false)
        ui.detailScore.text = activity.getString(R.string.detail_score, StockFormat.score(stock.score))
        ui.detailScore.setTextColor(color(tierColor))
    }

    /**
     * Entry, stop and target for each horizon: today's intraday call from the 5-minute candles ([IntradayPlan], fetched
     * as the sheet opens), the short-term trade plan, and the long-term buy price and fair value of the R/S framework.
     */
    private fun bindHorizons() {
        val plan = plan
        trade.detailHorizonShort.text = if (plan == null) {
            activity.getString(R.string.horizon_short_none)
        } else {
            val first = plan.targetSessions[0]
            val second = plan.targetSessions[1]
            activity.getString(
                R.string.horizon_short_plan,
                StockFormat.price(plan.entry),
                activity.getString(
                    if (plan.entryKind == TradePlan.EntryKind.BREAKOUT) R.string.horizon_short_on_breakout else R.string.horizon_short_now,
                ),
                StockFormat.price(plan.stop),
                StockFormat.price(plan.targets[0]),
                first.first,
                first.last,
                StockFormat.price(plan.targets[1]),
                second.first,
                second.last,
            )
        }
        val facts = cr360?.facts.orEmpty()
        val fair = facts[Cr360Book.Fact.FAIR_VALUE]?.takeIf { it > 0.0 }
        val buy = facts[Cr360Book.Fact.BUY_PRICE]?.takeIf { it > 0.0 }
        trade.detailHorizonLong.text = if (fair == null || buy == null || stock.price <= 0.0) {
            activity.getString(R.string.horizon_long_none)
        } else {
            val lines = mutableListOf(
                activity.getString(
                    R.string.horizon_long_plan,
                    StockFormat.price(buy),
                    StockFormat.price(fair),
                    StockFormat.signedChange((fair / stock.price - 1.0) * 100.0),
                ),
            )
            val framework = Cr360Framework.of(facts)
            // How far the price has to come to the buy price, or how far under it it already is.
            framework?.fromBuy(stock.price)?.let { gap ->
                lines += activity.getString(
                    if (gap <= 0) R.string.fw_price_below else R.string.fw_price_above,
                    StockFormat.price(stock.price),
                    Cr360Format.number(abs(gap), 1),
                )
            }
            val model = framework?.rawValue
            val own = framework?.ownValue
            if (model != null && own != null) {
                lines += activity.getString(R.string.horizon_long_blend, StockFormat.price(model), StockFormat.price(own))
            } else {
                facts[Cr360Book.Fact.HISTORY_FAIR_VALUE]?.takeIf { it > 0.0 }?.let {
                    lines += activity.getString(R.string.horizon_long_history, StockFormat.price(it))
                }
            }
            if (cr360?.state == Cr360Book.State.CAUTION || cr360?.state == Cr360Book.State.AVOID) {
                lines += activity.getString(R.string.horizon_long_weak)
            }
            lines.joinToString("\n")
        }
    }

    /** Today's intraday call, read from the 5-minute candles the first time the trade window opens. */
    private fun loadIntraday() {
        if (intradayAsked) return
        intradayAsked = true
        if (!stock.charted) {
            trade.detailHorizonIntraday.setText(R.string.horizon_failed)
            return
        }
        activity.lifecycleScope.launch {
            val answer = withContext(Dispatchers.IO) { runCatching { IntradayRepository.plan(stock) }.getOrNull() }
            val plan = answer?.plan
            tools?.intraday = plan
            trade.detailHorizonIntraday.text = when {
                answer == null -> activity.getString(R.string.horizon_failed)
                plan == null -> activity.getString(R.string.horizon_none)
                else -> IntradayText.describe(activity, plan)
            }
        }
    }

    /**
     * What the company makes, each a tile with its picture and name; a tap closes the sheet and lists the companies
     * making it. The company's logo, its website's picture and its products' photos, which the app carries where they
     * were found ([ProductPhotos]), come in as they are read; a long press on a photo says whose it is.
     */
    private fun bindProducts() {
        ui.detailProductsSection.isVisible = products.isNotEmpty() || photos?.brands.orEmpty().isNotEmpty()
        bindBrands()
        val onProduct = onProduct
        ui.detailProductsHint.isVisible = onProduct != null
        val px = activity.resources.displayMetrics.density
        photos?.logo?.let { file ->
            AssetImages.load(activity, ui.detailProductsLogo, file, (32 * px).toInt()) { ui.detailProductsLogo.isVisible = true }
        }
        photos?.banner?.let { file ->
            AssetImages.load(activity, ui.detailProductsBanner, file, activity.resources.displayMetrics.widthPixels) {
                ui.detailProductsBanner.isVisible = true
                ui.detailProductsCredit.isVisible = true
            }
        }
        for (key in products) {
            val tile = ItemProductTileBinding.inflate(activity.layoutInflater, ui.detailProducts, false)
            val name = ProductLabels.name(activity, key)
            tile.productName.text = name
            ProductLabels.image(key)?.let(tile.productImage::setImageResource)
            photos?.photos?.get(key)?.let { file ->
                AssetImages.load(activity, tile.productImage, file, (56 * px).toInt()) {
                    // A photo fills its frame; the drawn picture sat inside it.
                    tile.productImage.setPadding(0, 0, 0, 0)
                    tile.productImage.scaleType = ImageView.ScaleType.CENTER_CROP
                    ui.detailProductsCredit.isVisible = true
                }
                tile.root.setOnLongClickListener {
                    val credit = photos.credits[file] ?: activity.getString(R.string.detail_products_credit)
                    Toast.makeText(activity, credit, Toast.LENGTH_LONG).show()
                    true
                }
            }
            if (onProduct != null) {
                tile.root.contentDescription = activity.getString(R.string.product_chip_description, name)
                tile.root.setOnClickListener {
                    dialog.dismiss()
                    onProduct(key)
                }
            } else {
                tile.root.contentDescription = name
                tile.root.isClickable = false
            }
            ui.detailProducts.addView(tile.root)
        }
    }

    /**
     * A company whose brands the app carries ([ProductPhotos.Company.brands]): a bar under its products, and the
     * section's heading, open them in a window of their own ([BrandSheet]), as the chart opens the trade window.
     */
    private fun bindBrands() {
        val company = photos?.takeIf { it.brands.isNotEmpty() }
        ui.detailOpenBrands.isVisible = company != null
        if (company == null) return
        ui.detailOpenBrands.text = activity.getString(R.string.detail_open_brands, company.brands.sumOf { it.brands.size })
        val open = View.OnClickListener { BrandSheet(activity, stock.symbol, company).show() }
        ui.detailOpenBrands.setOnClickListener(open)
        ui.detailProductsHeader.setOnClickListener(open)
        val ripple = TypedValue().also { activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
        ui.detailProductsHeader.setBackgroundResource(ripple.resourceId)
    }

    private fun bindChart() {
        val structure = structure
        val closes = structure?.closes.orEmpty().filter { it.isFinite() && it > 0.0 }
        ui.detailOpenTrade.setOnClickListener { openTrade() }
        if (structure == null || closes.size < 2) {
            ui.detailChartSection.isVisible = false
            trade.tradeChartSection.isVisible = false
            return
        }
        ui.detailChartCard.setOnClickListener { openTrade() }
        val last = closes.last()
        val periodChange = (last / closes.first() - 1.0) * 100.0
        val trend = if (periodChange >= 0) R.color.bull else R.color.bear
        ui.detailChartPeriod.text = activity.getString(R.string.detail_chart_period, closes.size, StockFormat.change(periodChange))
        ui.detailChartPeriod.setTextColor(color(trend))
        trade.tradeChartPeriod.text = ui.detailChartPeriod.text
        trade.tradeChartPeriod.setTextColor(color(trend))

        // Most important first: the chart drops a later level that would sit on top of an earlier one, which
        // happens to the 20D high when the entry is the breakout trigger just above it. Target 3 stays in the
        // plan card only: at 4R it would squeeze the price line into a thin band.
        val plan = plan
        val levels = buildList {
            if (plan != null) {
                add(level(plan.entry, R.string.detail_chart_entry, R.color.brand_primary))
                add(level(plan.stop, R.string.detail_chart_stop, R.color.bear))
                plan.targets.take(CHART_TARGETS).forEachIndexed { index, target ->
                    add(
                        PriceChartView.Level(
                            target,
                            activity.getString(R.string.detail_chart_target, index + 1, chartPrice(target)),
                            color(R.color.bull),
                        ),
                    )
                }
            }
            if (structure.high20.isFinite() && structure.high20 > 0.0) {
                add(level(structure.high20, R.string.detail_chart_high20, R.color.warn))
            }
            stock.support?.let { add(level(it.level, R.string.detail_chart_support, R.color.neutral)) }
        }
        ui.detailChart.setData(closes, levels, color(trend))
        trade.tradeChart.setData(closes, levels, color(trend))
        tradeCloses = closes
        tradeLevels = levels
        tradeTrend = color(trend)
        val description = activity.getString(
            R.string.detail_chart_description,
            stock.symbol,
            closes.size,
            StockFormat.price(closes.min()),
            StockFormat.price(closes.max()),
            StockFormat.price(last),
        )
        ui.detailChart.contentDescription = description
        trade.tradeChart.contentDescription = description
        ui.detailChartCard.contentDescription = activity.getString(R.string.detail_open_trade_description, description)
    }

    /**
     * The trade window, over the detail: the chart large, the targets by horizon and the trade plan. Its ← and the
     * back button return to the detail; it is built once and shown again on the next tap.
     */
    private fun openTrade() {
        val shown = tradeDialog
        if (shown != null) {
            shown.show()
            shown.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            return
        }
        trade.tradeTitle.text = activity.getString(R.string.trade_window_title, stock.symbol)
        tools = TradeTools(activity, stock, plan, trade.tradeBody) { zones ->
            if (tradeCloses.size >= 2) trade.tradeChart.setData(tradeCloses, tradeLevels + zones, tradeTrend)
        }.also {
            it.bind()
            it.load()
        }
        loadIntraday()
        tradeDialog = activity.showSheet(trade.root, trade.sheetTopBar, onBack = {}, fullHeight = true)
    }

    private fun level(value: Double, @StringRes label: Int, @ColorRes colorId: Int) =
        PriceChartView.Level(value, activity.getString(label, chartPrice(value)), color(colorId))

    private fun bindPlan() {
        val plan = plan
        if (plan == null) {
            trade.detailPlanSection.isVisible = false
            return
        }
        val breakout = plan.entryKind == TradePlan.EntryKind.BREAKOUT
        trade.detailPlanRule.setText(if (breakout) R.string.detail_plan_rule_breakout else R.string.detail_plan_rule_market)
        val setup = BreakoutSetup.of(stock, plan)
        bindLearnedPlan(plan)
        if (setups.rules.isNotEmpty()) bindLearnedSetup() else bindSetup(setup)
        bindRally(plan)
        bindMistake()
        // The quick target's record: today's learned figures for breakouts like this one, else the app's own.
        val (quickHits, quickHitsWide) = setups.quickHits(setup) ?: (setup.quickHits to setup.quickHitsWide)

        addLevel(
            plan,
            plan.entry,
            activity.getString(R.string.detail_plan_entry),
            activity.getString(if (breakout) R.string.detail_plan_entry_breakout else R.string.detail_plan_entry_market),
            accent = R.color.brand_primary,
            container = R.color.primary_container,
            onContainer = R.color.on_primary_container,
        )
        val stopNote = when (plan.stopKind) {
            TradePlan.StopKind.STRUCTURE -> R.string.detail_plan_stop_structure
            TradePlan.StopKind.MAX_ATR -> R.string.detail_plan_stop_max_atr
            TradePlan.StopKind.MIN_ATR -> R.string.detail_plan_stop_min_atr
            TradePlan.StopKind.LEARNED -> R.string.detail_plan_stop_learned
        }
        addLevel(
            plan,
            plan.stop,
            activity.getString(R.string.detail_plan_stop),
            if (plan.stopKind == TradePlan.StopKind.LEARNED) activity.getString(stopNote, atrs(plan.risk / plan.atr)) else activity.getString(stopNote),
            accent = R.color.bear,
            container = R.color.bear_container,
            onContainer = R.color.bear,
        )
        if (plan.wideStop > 0.0) {
            addLevel(
                plan,
                plan.wideStop,
                activity.getString(R.string.detail_plan_wide_stop, multiple(TradePlan.WIDE_STOP_R)),
                activity.getString(R.string.detail_plan_wide_stop_note),
                accent = R.color.warn,
                container = R.color.warn_container,
                onContainer = R.color.warn,
            )
        }
        addLevel(
            plan,
            plan.quickTarget,
            activity.getString(R.string.detail_plan_quick_target, multiple(TradePlan.QUICK_TARGET_R)),
            activity.getString(R.string.detail_plan_target_note, StockFormat.price(plan.quickTarget - plan.entry)),
            accent = R.color.bull,
            container = R.color.bull_container,
            onContainer = R.color.bull,
            // The quick target's record is the app's own plan's; under a learned stop it would mislead.
            time = if (plan.stopKind == TradePlan.StopKind.LEARNED || learnedPlan?.shape?.own == false) {
                activity.getString(R.string.detail_plan_quick_time_learned, plan.quickSessions.first, plan.quickSessions.last)
            } else {
                activity.getString(
                    R.string.detail_plan_quick_time,
                    plan.quickSessions.first,
                    plan.quickSessions.last,
                    quickHits,
                    quickHitsWide,
                )
            },
            multiple = "+" + multiple(TradePlan.QUICK_TARGET_R),
        )
        plan.targets.forEachIndexed { index, target ->
            addLevel(
                plan,
                target,
                activity.getString(R.string.detail_plan_target, index + 1),
                activity.getString(R.string.detail_plan_target_note, StockFormat.price(target - plan.entry)),
                accent = R.color.bull,
                container = R.color.bull_container,
                onContainer = R.color.bull,
                time = plan.targetSessions[index].let { days ->
                    activity.getString(R.string.detail_plan_target_time, days.first, days.last)
                },
            )
        }

        trade.detailPlanRisk.text = activity.getString(R.string.detail_plan_risk, StockFormat.price(plan.risk), percent(plan.riskPercent))
        trade.detailPlanExtended.isVisible = plan.isExtended
        if (plan.isExtended) {
            trade.detailPlanExtended.text = activity.getString(
                R.string.detail_plan_extended,
                String.format(Locale.US, "%.1f", plan.extensionAtr),
            )
        }
        bindAlert()
    }

    /** How breakouts like this one did: on volume, STRONG the day before, or still to come. */
    private fun bindSetup(setup: BreakoutSetup.Kind) {
        val rvol = StockFormat.rvol(stock.rvol)
        val (text, tone) = when (setup) {
            BreakoutSetup.Kind.HIGH_PROBABILITY ->
                activity.getString(R.string.detail_setup_high, rvol, setup.quickHits, setup.quickHitsWide) to R.color.bull
            BreakoutSetup.Kind.VOLUME ->
                activity.getString(R.string.detail_setup_volume, rvol, setup.quickHits, setup.quickHitsWide) to R.color.bull
            BreakoutSetup.Kind.LOW_VOLUME ->
                activity.getString(R.string.detail_setup_low, rvol, setup.quickHits, setup.quickHitsWide) to R.color.warn
            BreakoutSetup.Kind.WAITING -> activity.getString(
                R.string.detail_setup_waiting,
                BreakoutSetup.Kind.VOLUME.quickHits,
                BreakoutSetup.Kind.VOLUME.quickHitsWide,
            ) to R.color.text_secondary
            BreakoutSetup.Kind.EXTENDED -> null to R.color.text_secondary
        }
        trade.detailPlanSetup.isVisible = text != null
        trade.detailPlanSetup.text = text.orEmpty()
        trade.detailPlanSetup.setTextColor(color(tone))
    }

    /**
     * The best learned setup that holds for this stock today, with how often its plans reached Target 1 in time against
     * every plan's rate; or, when none holds, that rate alone and the setups that do best.
     */
    private fun bindLearnedSetup() {
        val learned = setups.best(stock.setupMask)
        val market = SetupBook.percent(setups.holdout.takeIf { it.n > 0 } ?: setups.train)
        val text = if (learned != null) {
            val shown = setups.shown(learned)
            activity.getString(
                R.string.detail_setup_learned,
                SetupLabels.describe(activity, learned.conditions),
                shown.n,
                SetupBook.percent(shown),
                market,
            )
        } else {
            activity.getString(
                R.string.detail_setup_learned_none,
                market,
                setups.rules.take(2).joinToString(" • ") {
                    activity.getString(R.string.detail_setup_learned_top, SetupLabels.describe(activity, it.conditions), SetupBook.percent(setups.shown(it)))
                },
            )
        }
        trade.detailPlanSetup.isVisible = true
        trade.detailPlanSetup.text = text
        trade.detailPlanSetup.setTextColor(color(if (learned != null) R.color.bull else R.color.text_secondary))
    }

    /**
     * The stop, Target 1 and time the learner found did best for plans like this one ([plan] is drawn with them), with
     * their record against the app's own plan; or, when the app's own did best, that it did.
     */
    private fun bindLearnedPlan(plan: TradePlan) {
        val learned = learnedPlan
        val own = setups.ownPlan
        trade.detailPlanLearned.isVisible = learned != null
        if (learned == null) return
        val record = learned.all
        trade.detailPlanLearned.text = if (learned.shape.own || own == null) {
            activity.getString(R.string.detail_plan_learned_own, SetupBook.percent(record.stats), rs(record.averageR))
        } else {
            val stop = if (learned.shape.stopAtr > 0.0) {
                activity.getString(R.string.detail_plan_learned_stop_atr, atrs(learned.shape.stopAtr))
            } else {
                activity.getString(R.string.detail_plan_learned_stop_own)
            }
            activity.getString(
                R.string.detail_plan_learned,
                stop,
                multiple(learned.shape.targetR),
                plan.targetSessions.first().last,
                SetupBook.percent(record.stats),
                rs(record.averageR),
                SetupBook.percent(own.all.stats),
                rs(own.all.averageR),
            )
        }
    }

    /** The learned rally setup that holds for this stock today; or, when none does, what came before rallies most. */
    private fun bindRally(plan: TradePlan) {
        val rally = setups.rallySetup(stock.setupMask)
        val text = when {
            rally != null -> activity.getString(
                R.string.detail_rally_setup,
                SetupLabels.describe(activity, rally.conditions),
                SetupBook.percent(rally.all),
                PlanOutcome.RALLY_SESSIONS,
                atrs(PlanOutcome.RALLY_ATR),
                percent(PlanOutcome.RALLY_ATR * plan.atr / stock.price * 100.0),
                SetupBook.percent(setups.rallyBase),
            )
            setups.whyUp.isNotEmpty() -> activity.getString(
                R.string.detail_rally_why,
                setups.whyUp.filter { it.lift > 1.0 }.take(3).joinToString(", ") { activity.getString(SetupLabels.label(it.condition)) },
            ).takeIf { setups.whyUp.any { it.lift > 1.0 } }
            else -> null
        }
        trade.detailPlanRally.isVisible = text != null
        trade.detailPlanRally.text = text.orEmpty()
        trade.detailPlanRally.setTextColor(color(if (rally != null) R.color.bull else R.color.text_secondary))
    }

    /** "1.5", "2": ATRs to two places where they have them. */
    private fun atrs(value: Double): String = (Math.round(value * 100) / 100.0).toBigDecimal().stripTrailingZeros().toPlainString()

    /** "+0.32R", "−0.10R": an average result a trade, in R. */
    private fun rs(value: Double): String = String.format(Locale.US, "%+.2fR", value).replace("-", "−")

    /** A mistake learned from trades that went the wrong way, when one holds today: how often such trades failed, and how. */
    private fun bindMistake() {
        val mistake = setups.mistake(stock.setupMask)
        trade.detailPlanMistake.isVisible = mistake != null
        if (mistake == null) return
        val all = mistake.all
        trade.detailPlanMistake.text = activity.getString(
            R.string.detail_setup_mistake,
            SetupLabels.describe(activity, mistake.conditions),
            all.n,
            SetupBook.percent(all),
            SetupBook.percent(setups.holdout.takeIf { it.n > 0 } ?: setups.train),
            SetupBook.percentOf(all.stops, all.n),
            SetupBook.percentOf(all.n - all.wins - all.stops, all.n),
        )
    }

    /** "0.75R", "1.5R": a multiple of the risk to two places where it has them, unlike [TradePlan.formatR]. */
    private fun multiple(r: Double): String = r.toBigDecimal().stripTrailingZeros().toPlainString() + "R"

    /** What the watchlist alert will do for this stock, or how to get one. */
    private fun bindAlert() {
        val state = alert
        val entry = state?.entry
        val stop = state?.stop
        val text = when {
            !alerts -> null
            !starred -> activity.getString(R.string.detail_alert_star)
            state != null && state.phase == WatchAlerts.Phase.IN_TRADE && entry != null && stop != null ->
                activity.getString(
                    R.string.detail_alert_trade,
                    StockFormat.price(entry),
                    StockFormat.price(stop),
                    state.hits,
                    state.targets.size,
                )
            entry != null -> activity.getString(R.string.detail_alert_waiting, StockFormat.price(entry))
            else -> activity.getString(R.string.detail_alert_soon)
        }
        trade.detailAlert.isVisible = text != null
        trade.detailAlert.text = text.orEmpty()
        if (text != null) {
            trade.detailAlert.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_notifications_small, 0, 0, 0)
        }
    }

    private fun addLevel(
        plan: TradePlan,
        value: Double,
        name: String,
        note: String,
        @ColorRes accent: Int,
        @ColorRes container: Int,
        @ColorRes onContainer: Int,
        time: String? = null,
        multiple: String = TradePlan.formatR(plan.rMultiple(value)),
    ) {
        val row = ItemDetailLevelBinding.inflate(activity.layoutInflater, trade.detailLevels, true)
        val fromPrice = TradePlan.formatPercent(plan.fromPrice(value))
        row.levelDot.backgroundTintList = ColorStateList.valueOf(color(accent))
        row.levelName.text = name
        row.levelNote.text = note
        row.levelTime.isVisible = time != null
        row.levelTime.text = time.orEmpty()
        row.levelTime.setTextColor(color(onContainer))
        row.levelPrice.text = rupees(value)
        row.levelPercent.text = fromPrice
        row.levelR.text = multiple
        row.levelR.setTextColor(color(onContainer))
        row.levelR.backgroundTintList = ColorStateList.valueOf(color(container))
        val description = activity.getString(
            R.string.detail_plan_level_description,
            name,
            StockFormat.price(value),
            fromPrice,
            multiple,
        )
        row.root.contentDescription =
            if (time == null) description else activity.getString(R.string.detail_plan_level_time_description, description, time)
    }

    private fun bindScore() {
        val parts = stock.parts.filter { it.value.isFinite() && it.weight.isFinite() }
        if (parts.isEmpty()) {
            ui.detailScoreSection.isVisible = false
            return
        }
        // The support bonus comes on top of the weighted parts, which share 100%; it shows how much it can add.
        val totalWeight = parts.filter { it.key != ScoreKeys.SUPPORT }.sumOf { it.weight.coerceAtLeast(0.0) }
        for (part in parts.sortedByDescending { it.weight }) {
            val bonus = part.key == ScoreKeys.SUPPORT
            val row = ItemDetailScoreBinding.inflate(activity.layoutInflater, ui.detailScoreParts, true)
            val value = part.value.coerceIn(0.0, 100.0)
            val shown = String.format(Locale.US, "%.0f", value)
            val weight = when {
                bonus -> (part.weight * 100.0).roundToInt()
                totalWeight > 0.0 -> (part.weight.coerceAtLeast(0.0) / totalWeight * 100.0).roundToInt()
                else -> 0
            }
            val name = partName(part.key)
            val tone = when (StockFormat.tier(value)) {
                StockFormat.Tier.STRONG -> R.color.bull
                StockFormat.Tier.WATCH -> R.color.warn
                StockFormat.Tier.WEAK -> R.color.neutral
            }
            row.partName.text = name
            row.partValue.text = shown
            row.partValue.setTextColor(color(tone))
            row.partBar.setIndicatorColor(color(tone))
            row.partBar.setProgressCompat(value.roundToInt(), false)
            row.partWeight.isVisible = totalWeight > 0.0
            row.partWeight.text =
                activity.getString(if (bonus) R.string.detail_part_bonus else R.string.detail_part_weight, weight)
            row.root.contentDescription = activity.getString(R.string.detail_part_description, name, shown, weight)
            Opener(row.root, row.partName, name, detailBody(ui.detailScoreParts, inset = true), waits = false) {
                scoreDetail(part.key, value, it)
            }
        }
    }

    /**
     * What a part of the score opens into: the figures behind it and the points each gave ([ScoreFactors]), then the
     * latest sessions where they show; the support bonus from its floor. A scan saved before the figures were kept
     * says so.
     */
    private fun scoreDetail(key: String, value: Double, body: LinearLayout) {
        fun line(text: String) = body.addView(factView("• $text"))
        fun total(expression: String, raw: Double) {
            line(activity.getString(R.string.score_total, expression, Cr360Format.number(raw, 1), points(value)))
            if (raw < SOFT_LOW || raw > SOFT_HIGH) body.addView(noteView(R.string.score_soft_note))
        }
        if (key == ScoreKeys.SUPPORT) {
            supportDetail(::line)
            return
        }
        val f = stock.factors
        val s = structure
        if (f == null || s == null) {
            body.addView(noteView(R.string.score_detail_old))
            return
        }
        val swing = activity.getString(R.string.score_swing, Cr360Format.number(f.swingPct, 2))
        when (key) {
            ScoreKeys.BREAKOUT -> {
                line(swing)
                val gapPct = (s.high20 - stock.price) / s.high20 * 100.0
                line(
                    activity.getString(
                        if (f.highGap >= 0.0) R.string.score_breakout_high else R.string.score_breakout_high_above,
                        StockFormat.price(s.high20), StockFormat.price(stock.price), Cr360Format.number(abs(gapPct), 1),
                        Cr360Format.number(abs(f.highGap), 1), points(f.proximity),
                    ),
                )
                body.addView(noteView(R.string.score_breakout_high_rule))
                s.high10?.let { high10 ->
                    line(
                        activity.getString(
                            R.string.score_breakout_base, StockFormat.price(s.low10), StockFormat.price(high10),
                            Cr360Format.number(f.baseWidthPct, 1), Cr360Format.number(f.baseWidthPct / f.swingPct, 1), points(f.narrow),
                        ),
                    )
                }
                line(activity.getString(R.string.score_breakout_calm, Cr360Format.number(f.calm, 2), points(f.calmed)))
                line(activity.getString(R.string.score_breakout_tight, points(f.tightness)))
                line(activity.getString(R.string.score_breakout_position, points(f.position)))
                line(
                    activity.getString(
                        R.string.score_breakout_total, points(f.proximity), points(f.tightness), points(f.position),
                        Cr360Format.number(f.breakoutRaw, 1), points(value),
                    ),
                )
                if (f.breakoutRaw < SOFT_LOW || f.breakoutRaw > SOFT_HIGH) body.addView(noteView(R.string.score_soft_note))
                baseTable(body, f, s)
            }
            ScoreKeys.TREND -> {
                line(swing)
                val above50 = f.above50
                val stacked = f.stacked
                fun term(label: String, swings: Double, weight: Double) = line(
                    activity.getString(
                        R.string.score_trend_term, label, Cr360Format.signed(swings, 2), Cr360Format.number(weight, 2),
                        Cr360Format.signed(weight * swings, 1),
                    ),
                )
                term(activity.getString(R.string.score_trend_above20, StockFormat.price(s.sma20)), f.above20, 6.0)
                term(activity.getString(R.string.score_trend_slope), f.slope20, 8.0)
                val expression = if (above50 != null && stacked != null && s.sma50 != null) {
                    term(activity.getString(R.string.score_trend_above50, StockFormat.price(s.sma50)), above50, 4.0)
                    term(activity.getString(R.string.score_trend_stacked), stacked, 5.0)
                    "50 " + listOf(6.0 * f.above20, 8.0 * f.slope20, 4.0 * above50, 5.0 * stacked).joinToString(" ") { addend(it) }
                } else {
                    body.addView(noteView(R.string.score_trend_short))
                    "50 + 1.75 × (" + Cr360Format.number(6.0 * f.above20, 1) + " " + addend(8.0 * f.slope20) + ")"
                }
                body.addView(noteView(R.string.score_trend_limits))
                total(expression, f.trendRaw)
            }
            ScoreKeys.VOLUME -> {
                line(
                    activity.getString(
                        R.string.score_volume_rvol, StockFormat.shares(stock.volume), StockFormat.shares(f.average20),
                        Cr360Format.number(stock.rvol, 2), points(f.expansion),
                    ),
                )
                if (stock.live) body.addView(noteView(R.string.score_volume_live))
                line(activity.getString(R.string.score_volume_quiet, Cr360Format.number(f.quiet, 2), points(f.dryUp)))
                line(
                    activity.getString(
                        R.string.score_volume_total, points(f.expansion), points(f.dryUp), Cr360Format.number(f.volumeRaw, 1), points(value),
                    ),
                )
                if (f.volumeRaw < SOFT_LOW || f.volumeRaw > SOFT_HIGH) body.addView(noteView(R.string.score_soft_note))
                sessionsTable(body, f, s)
            }
            ScoreKeys.LIQUIDITY -> {
                line(activity.getString(R.string.score_liquidity_median, StockFormat.crore(f.medianTurnoverCr)))
                body.addView(noteView(R.string.score_liquidity_scale))
                line(activity.getString(R.string.score_total_simple, Cr360Format.number(f.liquidityRaw, 1), points(value)))
                if (f.liquidityRaw < SOFT_LOW || f.liquidityRaw > SOFT_HIGH) body.addView(noteView(R.string.score_soft_note))
                sessionsTable(body, f, s)
            }
            ScoreKeys.MOMENTUM -> {
                line(activity.getString(R.string.score_momentum_5d, Cr360Format.signed(stock.change5d, 2), Cr360Format.signed(4.0 * stock.change5d, 1)))
                line(activity.getString(R.string.score_momentum_20d, Cr360Format.signed(f.change20, 2), Cr360Format.signed(1.5 * f.change20, 1)))
                total("50 " + addend(4.0 * stock.change5d) + " " + addend(1.5 * f.change20), f.momentumRaw)
                sessionsTable(body, f, s)
            }
        }
    }

    /** The support bonus: the floor, how long it stood and how often it held, and what that adds. */
    private fun supportDetail(line: (String) -> Unit) {
        val floor = stock.support
        if (floor == null) {
            line(activity.getString(R.string.score_support_none))
            return
        }
        val agePoints = min(floor.ageSessions / SupportFloors.FULL_AGE, 1.0) * 70.0
        val touchPoints = min(floor.touches / SupportFloors.FULL_TOUCHES, 1.0) * 30.0
        line(activity.getString(R.string.score_support_level, StockFormat.price(floor.level), Cr360Format.number(floor.distancePct(stock.price), 1)))
        line(activity.getString(R.string.score_support_age, floor.ageSessions, StockFormat.supportAge(floor), points(agePoints)))
        line(activity.getString(R.string.score_support_touches, floor.touches, points(touchPoints)))
        line(
            activity.getString(
                R.string.score_support_total, points(floor.strength), Cr360Format.number(floor.strength * BreakoutSignals.SUPPORT_BONUS, 1),
            ),
        )
    }

    /** The latest sessions' close, change, volume against the 20-session average and rupee value, newest first. */
    private fun sessionsTable(parent: LinearLayout, f: ScoreFactors, s: PriceStructure) {
        val count = minOf(f.volumes.size, s.closes.size - 1)
        if (count <= 0) return
        val card = historyCard(parent, R.string.score_recent_title)
        historyRow(
            card.historyTable, header = true,
            activity.getString(R.string.score_col_day), activity.getString(R.string.score_col_close),
            activity.getString(R.string.score_col_change), activity.getString(R.string.score_col_volume),
            activity.getString(R.string.score_col_times), activity.getString(R.string.score_col_turnover),
        )
        val closes = s.closes
        for (back in 0 until count) {
            val i = closes.size - 1 - back
            val volume = f.volumes[f.volumes.size - 1 - back]
            val change = (closes[i] / closes[i - 1] - 1.0) * 100.0
            // The latest session's multiple is the score's own: a live day's volume is judged as a full day's.
            val times = if (back == 0) stock.rvol else if (f.average20 > 0.0) volume / f.average20 else Double.NaN
            historyRow(
                card.historyTable, header = false,
                sessionDay(s, i, back), StockFormat.price(closes[i]), toned(Cr360Format.signed(change, 1) + "%", change),
                StockFormat.shares(volume), if (times.isFinite()) Cr360Format.number(times, 2) else activity.getString(R.string.stat_empty),
                Cr360Format.amount(closes[i] * volume / CRORE),
            )
        }
        card.historyNote.setText(R.string.score_recent_note)
        card.historyNote.isVisible = true
    }

    /** The latest 10-session base: each session's high, low and close, newest first. */
    private fun baseTable(parent: LinearLayout, f: ScoreFactors, s: PriceStructure) {
        val count = minOf(f.highs.size, f.lows.size, s.closes.size)
        if (count <= 0) return
        val card = historyCard(parent, R.string.score_base_title)
        historyRow(
            card.historyTable, header = true,
            activity.getString(R.string.score_col_day), activity.getString(R.string.score_col_high),
            activity.getString(R.string.score_col_low), activity.getString(R.string.score_col_close),
        )
        for (back in 0 until count) {
            val i = s.closes.size - 1 - back
            historyRow(
                card.historyTable, header = false,
                sessionDay(s, i, back), StockFormat.price(f.highs[f.highs.size - 1 - back]),
                StockFormat.price(f.lows[f.lows.size - 1 - back]), StockFormat.price(s.closes[i]),
            )
        }
    }

    /** A session's date ("27 Oct") from the chart's dates, or how many sessions back when the scan had none. */
    private fun sessionDay(s: PriceStructure, index: Int, back: Int): String =
        s.closeDays.getOrNull(index)?.takeIf { s.closeDays.size == s.closes.size }?.let { Cr360Format.day(LocalDate.ofEpochDay(it).toString()) }
            ?: StockFormat.sessionsAgo(back)

    /** A change in green when up, red when down. */
    private fun toned(text: String, change: Double): CharSequence = SpannableString(text).apply {
        val tone = when {
            change > 0.0 -> R.color.bull
            change < 0.0 -> R.color.bear
            else -> return@apply
        }
        setSpan(ForegroundColorSpan(color(tone)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Whole points, with a true minus sign: "92", "−40". */
    private fun points(value: Double): String = Cr360Format.number(value, 0)

    /** A term of a sum: "+ 7.2", "− 3.1". */
    private fun addend(value: Double): String = if (value < 0) "− " + Cr360Format.number(abs(value), 1) else "+ " + Cr360Format.number(value, 1)

    /** The 360CR card: score and verdict, how much data it had, its ten parts and the figures behind them. */
    private fun bindCr360() {
        val entry = cr360
        if (entry == null) {
            ui.detailCr360Score.text = activity.getString(R.string.stat_empty)
            ui.detailCr360State.isVisible = false
            ui.detailCr360Data.text = activity.getString(R.string.detail_cr360_missing)
            ui.detailCr360Facts.isVisible = false
            return
        }
        val stateLabel = entry.state.label
        val tone = entry.state.tone
        ui.detailCr360Score.text = entry.score?.let { activity.getString(R.string.detail_cr360_score, String.format(Locale.US, "%.0f", it)) }
            ?: activity.getString(R.string.stat_empty)
        ui.detailCr360Score.setTextColor(color(tone))
        ui.detailCr360State.text = activity.getString(stateLabel)
        ui.detailCr360State.setTextColor(color(tone))
        val data = activity.getString(
            R.string.detail_cr360_data,
            entry.confidence.roundToInt(),
            Cr360Format.month(entry.quarter),
            Cr360Format.day(entry.checked),
        )
        // Since the framework's file, a part without data counts as the middle 50 in the score; say which ones.
        val unknown = if (framework != null) Cr360Book.unknownParts(entry, stock.sector) else emptyList()
        ui.detailCr360Data.text = if (unknown.isEmpty()) {
            data
        } else {
            data + "\n" + activity.getString(R.string.detail_cr360_unknown, unknown.joinToString(", ") { activity.getString(it.label) })
        }
        framework?.let { card ->
            ui.detailCr360Framework.isVisible = true
            card.bind(ui.detailCr360Framework)
            ui.detailCr360FrameworkOpen.isVisible = true
            val label = activity.getString(R.string.fw_open)
            openers += Opener(ui.detailCr360FrameworkOpen, ui.detailCr360FrameworkOpen, label, ui.detailCr360FrameworkBody, waits = false) {
                card.calculation(it, titled = false)
            }
        }
        val facts = cr360Facts(entry.facts)
        for (part in Cr360Book.Part.entries) {
            val value = entry.parts[part] ?: continue
            val row = ItemDetailScoreBinding.inflate(activity.layoutInflater, ui.detailCr360Parts, true)
            val name = activity.getString(part.label)
            val partTone = when (StockFormat.tier(value.toDouble())) {
                StockFormat.Tier.STRONG -> R.color.bull
                StockFormat.Tier.WATCH -> R.color.warn
                StockFormat.Tier.WEAK -> R.color.neutral
            }
            row.partName.text = name
            row.partValue.text = value.toString()
            row.partValue.setTextColor(color(partTone))
            row.partBar.setIndicatorColor(color(partTone))
            row.partBar.setProgressCompat(value.coerceIn(0, 100), false)
            row.partWeight.text = activity.getString(R.string.detail_part_weight, part.weight)
            row.root.contentDescription = activity.getString(R.string.detail_part_description, name, value.toString(), part.weight)
            openers += Opener(row.root, row.partName, name, detailBody(ui.detailCr360Parts, inset = true)) { partDetail(part, facts, it) }
        }
        val lines = facts.lines()
        ui.detailCr360Facts.isVisible = lines.isNotEmpty()
        for (line in lines) {
            val view = factView("• ${line.text}")
            ui.detailCr360Facts.addView(view)
            val trades = line.trades ?: continue
            openers += Opener(view, view, "• ${line.text}", detailBody(ui.detailCr360Facts, inset = false)) {
                addTrades(it, deal = trades == TradeKind.DEALS)
            }
        }
    }

    /** A line of the R/S card's figures; the insider and deals lines open into their [trades]. */
    private class FactLine(val text: String, val trades: TradeKind? = null)

    private enum class TradeKind { INSIDER, DEALS }

    /** The R/S card's figures, a sentence each; null where the file has none. */
    private class Facts(
        val profit: String?,
        val growth: String?,
        val margin: String?,
        val debt: String?,
        val promoter: String?,
        val institutions: String?,
        val insider: String?,
        val deals: String?,
        val pe: String?,
        val historyPe: String?,
        val fair: String?,
        val position: String?,
        val volatility: String?,
    ) {
        /** The lines under the parts, in order. */
        fun lines(): List<FactLine> = listOfNotNull(
            profit?.let { FactLine(it) },
            growth?.let { FactLine(it) },
            join(margin, debt)?.let { FactLine(it) },
            join(promoter, institutions)?.let { FactLine(it) },
            insider?.let { FactLine(it, TradeKind.INSIDER) },
            deals?.let { FactLine(it, TradeKind.DEALS) },
            join(pe, historyPe)?.let { FactLine(it) },
            fair?.let { FactLine(it) },
            join(position, volatility)?.let { FactLine(it) },
        )

        private fun join(vararg texts: String?): String? = texts.filterNotNull().takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun cr360Facts(f: Map<Fact, Double>): Facts {
        fun s(key: Fact, digits: Int = 1) = f[key]?.let { Cr360Format.number(it, digits) }
        fun signed(key: Fact, digits: Int = 1) = f[key]?.let { Cr360Format.signed(it, digits) }
        val quarters = f[Fact.QUARTERS]?.roundToInt()
        val periods = activity.getString(if (f[Fact.HALF_YEARLY] == 1.0) R.string.cr360_half_years else R.string.cr360_quarters)
        val dash = activity.getString(R.string.stat_empty)
        return Facts(
            profit = f[Fact.PROFITABLE_QUARTERS]?.let { pq ->
                quarters?.let { activity.getString(R.string.cr360_fact_profit, it, pq.roundToInt(), periods) }
            },
            growth = if (quarters != null && (f[Fact.REVENUE_CHANGE] != null || f[Fact.PROFIT_CHANGE] != null)) {
                activity.getString(R.string.cr360_fact_growth, signed(Fact.REVENUE_CHANGE, 0)?.let { "$it%" } ?: dash,
                    signed(Fact.PROFIT_CHANGE, 0)?.let { "$it%" } ?: dash, quarters, periods)
            } else {
                null
            },
            margin = s(Fact.NET_MARGIN)?.let { activity.getString(R.string.cr360_fact_margin, "$it%") },
            debt = s(Fact.DEBT_TO_EQUITY, 2)?.let { activity.getString(R.string.cr360_fact_debt, it) },
            promoter = s(Fact.PROMOTER, 2)?.let { activity.getString(R.string.cr360_fact_promoter, it, signed(Fact.PROMOTER_CHANGE, 2) ?: "0") },
            institutions = if (f[Fact.FII_CHANGE] != null || f[Fact.DII_CHANGE] != null) {
                val fii = signed(Fact.FII_CHANGE, 2) ?: "0"
                val dii = signed(Fact.DII_CHANGE, 2) ?: "0"
                val span = f[Fact.HOLDING_QUARTERS]?.roundToInt()
                if (span != null) activity.getString(R.string.cr360_fact_institutions_span, fii, dii, span)
                else activity.getString(R.string.cr360_fact_institutions, fii, dii)
            } else {
                null
            },
            insider = if (f[Fact.INSIDER_BUY_CR] != null || f[Fact.INSIDER_SELL_CR] != null) {
                activity.getString(R.string.cr360_fact_insider, s(Fact.INSIDER_BUY_CR) ?: "0", s(Fact.INSIDER_SELL_CR) ?: "0")
            } else {
                null
            },
            deals = if ((f[Fact.DEAL_BUY_CR] ?: 0.0) + (f[Fact.DEAL_SELL_CR] ?: 0.0) > 0.0) {
                activity.getString(R.string.cr360_fact_deals, s(Fact.DEAL_BUY_CR) ?: "0", s(Fact.DEAL_SELL_CR) ?: "0")
            } else {
                null
            },
            pe = s(Fact.PE)?.let { activity.getString(R.string.cr360_fact_pe, it) },
            historyPe = s(Fact.HISTORY_PE, 0)?.let { activity.getString(R.string.cr360_fact_history_pe, it) },
            // The framework's intrinsic value (the score's), or before it the sector's multiples; and the company's own P/E.
            fair = listOfNotNull(
                f[Fact.FAIR_VALUE]?.let {
                    val id = if (Fact.MODEL in f) R.string.cr360_fair_framework else R.string.cr360_fair_sector
                    activity.getString(id, StockFormat.price(it), signed(Fact.UPSIDE, 0)?.let { u -> "$u%" } ?: "")
                },
                f[Fact.HISTORY_FAIR_VALUE]?.let {
                    activity.getString(R.string.cr360_fair_history, StockFormat.price(it), signed(Fact.HISTORY_UPSIDE, 0)?.let { u -> "$u%" } ?: "")
                },
            ).takeIf { it.isNotEmpty() }?.let { activity.getString(R.string.cr360_fact_fair_value, it.joinToString(" · ")) },
            position = s(Fact.POSITION_3Y, 0)?.let { activity.getString(R.string.cr360_fact_position, it) },
            volatility = s(Fact.VOLATILITY, 0)?.let { activity.getString(R.string.cr360_fact_volatility, it) },
        )
    }

    private fun factView(text: CharSequence): TextView = TextView(activity).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(color(R.color.text_primary))
        fontFeatureSettings = "tnum"
        setLineSpacing(4 * resources.displayMetrics.density, 1f)
    }

    private fun noteView(@StringRes text: Int): TextView = factView(activity.getString(text)).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(color(R.color.text_secondary))
    }

    /**
     * The long-term checklist ([Moat]) from the R/S figures: each check passed (✓), failed (✗) or without data (–), and
     * how many passed; the lines open on a tap on the title.
     */
    private fun bindMoat() {
        val facts = cr360?.facts
        val views = listOf(ui.detailMoatTitle, ui.detailMoatSummary, ui.detailMoat)
        if (facts.isNullOrEmpty()) {
            views.forEach { it.isVisible = false }
            return
        }
        val lines = Moat.lines(facts)
        val (passed, known) = Moat.score(lines)
        ui.detailMoatSummary.text = activity.getString(
            when {
                known == 0 -> R.string.moat_none
                passed * 10 >= known * 8 -> R.string.moat_strong
                passed * 10 >= known * 5 -> R.string.moat_fair
                else -> R.string.moat_weak
            },
            passed,
            known,
        )
        for (line in lines) {
            val value = line.value
            val shown = when (line.check) {
                Moat.Check.ROCE, Moat.Check.MARGIN, Moat.Check.PROMOTER, Moat.Check.PLEDGE -> value?.let { Cr360Format.number(it, 1) }
                Moat.Check.PROMOTER_HOLDING -> value?.let { Cr360Format.signed(it, 1) }
                Moat.Check.STEADY_PROFIT -> value?.let { Cr360Format.number(it * 100.0, 0) }
                Moat.Check.DEBT, Moat.Check.INTEREST_COVER, Moat.Check.CASH -> value?.let { Cr360Format.number(it, 2) }
                Moat.Check.AUDITOR -> null
            } ?: "—"
            val label = when (line.check) {
                Moat.Check.ROCE -> activity.getString(R.string.moat_roce, shown)
                Moat.Check.DEBT -> activity.getString(R.string.moat_debt, shown)
                Moat.Check.INTEREST_COVER -> activity.getString(R.string.moat_icr, shown)
                Moat.Check.CASH -> activity.getString(R.string.moat_cash, shown)
                Moat.Check.STEADY_PROFIT -> activity.getString(R.string.moat_steady, shown)
                Moat.Check.MARGIN -> activity.getString(R.string.moat_margin, shown)
                Moat.Check.PROMOTER -> activity.getString(R.string.moat_promoter, shown)
                Moat.Check.PROMOTER_HOLDING -> activity.getString(R.string.moat_promoter_change, shown)
                Moat.Check.PLEDGE -> activity.getString(R.string.moat_pledge, shown)
                Moat.Check.AUDITOR -> activity.getString(if (line.pass == true) R.string.moat_auditor_ok else R.string.moat_auditor_bad)
            }.let { if (value == null && line.check != Moat.Check.AUDITOR) "${it.replace("—%", "—")} · ${activity.getString(R.string.moat_unknown)}" else it }
            val (mark, tone) = when (line.pass) {
                true -> "✓" to R.color.bull
                false -> "✗" to R.color.bear
                null -> "–" to R.color.text_secondary
            }
            ui.detailMoat.addView(factView("$mark $label").apply { setTextColor(color(tone)) })
        }
        fold(ui.detailMoatTitle, ui.detailMoat)
    }

    /**
     * A section that opens and closes on a tap on its [title]: [body] shows only while it is open, ▾ or ▴ follows the
     * title. It starts closed.
     */
    private fun fold(title: TextView, vararg body: View) {
        val text = title.text.toString()
        fun open(open: Boolean) {
            body.forEach { it.isVisible = open }
            title.text = SpannableStringBuilder(text).apply {
                val start = length
                append(if (open) " ▴" else " ▾")
                setSpan(ForegroundColorSpan(MaterialColors.getColor(title, androidx.appcompat.R.attr.colorPrimary)), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            androidx.core.view.ViewCompat.setStateDescription(title, activity.getString(if (open) R.string.detail_fold_open else R.string.detail_fold_closed))
        }
        val ripple = TypedValue().also { activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
        title.setBackgroundResource(ripple.resourceId)
        title.setOnClickListener { open(!body.first().isVisible) }
        open(false)
    }

    /** Where a part or line opens, right after it in [parent]; [inset] lines it up with the parts' own padding. */
    private fun detailBody(parent: ViewGroup, inset: Boolean): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        val density = resources.displayMetrics.density
        val side = if (inset) (16 * density).roundToInt() else 0
        setPadding(side, (4 * density).roundToInt(), side, (8 * density).roundToInt())
        parent.addView(this)
    }

    /**
     * A part or a line of the R/S card that opens, on a tap on [tap], into the data behind it right under it ([body]),
     * and closes again; ▾ or ▴ follows its [text] in [label]. The data is put in the first time it opens, once the R/S
     * history file came; opened before, it says the data is coming and fills when the file does.
     */
    private inner class Opener(
        tap: View,
        private val label: TextView,
        private val text: CharSequence,
        private val body: LinearLayout,
        /** Waits for the R/S history file; a score part has its data at hand. */
        private val waits: Boolean = true,
        private val build: (LinearLayout) -> Unit,
    ) {
        private var built = false

        init {
            val ripple = TypedValue().also { activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
            tap.setBackgroundResource(ripple.resourceId)
            tap.setOnClickListener { open(!body.isVisible) }
            open(false)
        }

        private fun open(open: Boolean) {
            body.isVisible = open
            label.text = SpannableStringBuilder(text).apply {
                val start = length
                append(if (open) " ▴" else " ▾")
                setSpan(ForegroundColorSpan(MaterialColors.getColor(label, androidx.appcompat.R.attr.colorPrimary)), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (open) fill()
        }

        fun fill() {
            if (built || !body.isVisible) return
            body.removeAllViews()
            if (waits && !historyCame) {
                body.addView(noteView(R.string.cr360_open_loading))
                return
            }
            build(body)
            if (body.childCount == 0) body.addView(noteView(R.string.cr360_part_no_detail))
            built = true
        }
    }

    /** What a part of the R/S card opens into: its figures, then the history table, chart or trades behind it. */
    private fun partDetail(part: Cr360Book.Part, facts: Facts, body: LinearLayout) {
        fun lines(vararg texts: String?) = texts.filterNotNull().forEach { body.addView(factView("• $it")) }
        val quarters = history?.quarters.orEmpty()
        val years = history?.years.orEmpty()
        val holders = history?.holders.orEmpty()
        val chart = history?.chart
        when (part) {
            Cr360Book.Part.FINANCIAL_QUALITY -> {
                lines(facts.profit, facts.margin)
                if (quarters.isNotEmpty()) addQuarters(body, quarters)
            }
            Cr360Book.Part.GROWTH -> {
                lines(facts.growth)
                if (quarters.isNotEmpty()) addQuarters(body, quarters)
            }
            Cr360Book.Part.CASHFLOW -> if (years.isNotEmpty()) addYears(body, years)
            Cr360Book.Part.BALANCE_SHEET -> {
                lines(facts.debt)
                if (years.isNotEmpty()) addYears(body, years)
            }
            Cr360Book.Part.OWNERSHIP -> {
                lines(facts.promoter, facts.institutions)
                if (holders.isNotEmpty()) addHolders(body, holders)
            }
            Cr360Book.Part.INSIDER_DEALS -> {
                lines(facts.insider)
                addTrades(body, deal = false)
                if (facts.deals != null || history?.deals.orEmpty().isNotEmpty()) {
                    lines(facts.deals ?: activity.getString(R.string.cr360_trades_deals_heading))
                    addTrades(body, deal = true)
                }
            }
            Cr360Book.Part.VALUATION -> {
                lines(facts.pe, facts.historyPe, facts.fair)
                framework?.calculation(body)
            }
            Cr360Book.Part.PRICE -> {
                lines(facts.position)
                chart?.let { addHistoryChart(body, it) }
            }
            Cr360Book.Part.STABILITY -> {
                lines(facts.volatility)
                chart?.let { addHistoryChart(body, it) }
            }
            Cr360Book.Part.TECHNICAL_RISK -> {
                lines(facts.position, facts.volatility)
                chart?.let { addHistoryChart(body, it) }
            }
        }
    }

    /**
     * Every insider trade (or bulk/block deal) of the stock as one sheet ([TradeTableView]): newest first, every
     * column, scrolling sideways; a note on what the columns mean, or that there is no list yet.
     */
    private fun addTrades(parent: ViewGroup, deal: Boolean) {
        val trades = history?.let { if (deal) it.deals else it.insider }.orEmpty()
        if (trades.isEmpty()) {
            parent.addView(noteView(R.string.cr360_trades_none))
            return
        }
        val buy = activity.getString(R.string.cr360_trades_buy)
        val sell = activity.getString(R.string.cr360_trades_sell)
        val dash = activity.getString(R.string.stat_empty)
        val rows = TradeSheet.newestFirst(trades)
        val table = TradeTableView(activity)
        table.show(
            header = activity.resources.getStringArray(
                if (deal) R.array.cr360_trades_deals_columns else R.array.cr360_trades_insider_columns,
            ).toList(),
            rows = rows.map { TradeSheet.cells(it, deal, buy, sell, dash) },
            buys = rows.map { it.buy },
            figures = if (deal) TradeSheet.DEALS_FIGURES else TradeSheet.INSIDER_FIGURES,
            side = if (deal) TradeSheet.DEALS_SIDE else TradeSheet.INSIDER_SIDE,
        )
        parent.addView(
            HorizontalScrollView(activity).apply {
                isScrollbarFadingEnabled = false
                val gap = (6 * resources.displayMetrics.density).roundToInt()
                setPadding(0, gap, 0, gap)
                addView(table)
            },
        )
        parent.addView(noteView(if (deal) R.string.cr360_trades_deals_note else R.string.cr360_trades_insider_note))
    }

    /** जानकारी, खबरें and this NSE stock's own Footprint; reselecting a tab returns to its top. */
    private fun bindTabs() {
        if (stock.market != Market.NSE && ui.detailTabs.tabCount > TAB_ORDER_FLOW) {
            ui.detailTabs.removeTabAt(TAB_ORDER_FLOW)
        }
        ui.detailTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = showTab(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = ui.detailScroll.smoothScrollTo(0, 0)
        })
        when {
            openOnOrderFlow && stock.market == Market.NSE -> ui.detailTabs.getTabAt(TAB_ORDER_FLOW)?.select()
            openOnNews -> ui.detailTabs.getTabAt(TAB_NEWS)?.select()
            else -> showTab(TAB_OVERVIEW)
        }
    }

    private fun showTab(position: Int) {
        ui.detailOverview.isVisible = position == TAB_OVERVIEW
        ui.detailNewsSection.isVisible = position == TAB_NEWS
        val flow = position == TAB_ORDER_FLOW && stock.market == Market.NSE
        ui.detailOrderFlowSection.isVisible = flow
        ui.detailScroll.scrollTo(0, 0)
        // Angel One's feed runs only while this tab is on the screen.
        if (flow) startFeed() else stopFeed()
        // The estimate's candles are read the first time the tab is opened, for a stock with no imported trades.
        val imported = orderFlowDataset?.barsBySymbol?.get(stock.symbol.uppercase(Locale.US)).orEmpty()
        if (flow && imported.isEmpty() && flowCandles == null && !flowLoading) loadFlow()
    }

    /** Reads the latest session's one-minute candles for the estimate, then draws the tab again. */
    private fun loadFlow() {
        if (flowLoading) return
        flowLoading = true
        flowFailed = false
        bindOrderFlow()
        activity.lifecycleScope.launch {
            val candles = withContext(Dispatchers.IO) { runCatching { IntradayRepository.minutes(stock) }.getOrNull() }
            flowLoading = false
            if (candles != null) flowCandles = candles else flowFailed = true
            bindOrderFlow()
        }
    }

    /** Angel One's live footprint while the Order Flow tab is open and the feed runs ([startFeed]); else null. */
    private var liveFlow: LiveFootprint? = null
    private var feedJob: Job? = null
    private var feedState: AngelFeed.State? = null
    /** Angel One lists no NSE cash share by this symbol. */
    private var liveNoToken = false
    /** Angel One is set up but the market is shut, so no feed runs. */
    private var liveClosed = false
    /** Ticks came since the chart was last drawn. */
    private var liveDirty = false
    /** The drawn chart, its scroll and summary line, for [drawLive] to update in place; set by [bindOrderFlow]. */
    private var liveChart: FootprintCanvasView? = null
    private var liveScroll: HorizontalScrollView? = null
    private var liveSummary: TextView? = null
    private var liveChartIsLive = false

    /**
     * Opens Angel One's feed for this NSE share when the user has added keys: while the app is on the screen and
     * the market open, the feed runs ([AngelFeed.run]) and the chart is redrawn at most once a second; at 15:30, on
     * another tab, on closing the sheet or locking the phone it is closed.
     */
    private fun startFeed() {
        if (feedJob != null || stock.market != Market.NSE || !AngelVault.isSaved(activity)) return
        val app = activity.applicationContext
        feedJob = activity.lifecycleScope.launch {
            val token = withContext(Dispatchers.IO) { runCatching { AngelTokens.book(app).token(stock.symbol) }.getOrNull() }
            launch(Dispatchers.IO) { runCatching { AngelTokens.refreshIfStale(app) } }
            if (token == null) {
                liveNoToken = true
                bindOrderFlow()
                return@launch
            }
            val footprint = LiveFootprint(stock.symbol)
            liveFlow = footprint
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val now = MarketClock.now()
                liveClosed = !MarketClock.isOpen(now)
                if (liveClosed) {
                    feedState = null
                    bindOrderFlow()
                    return@repeatOnLifecycle
                }
                val untilClose = java.time.Duration.between(now, now.with(MarketClock.CLOSE)).toMillis()
                coroutineScope {
                    val drawer = launch {
                        while (true) {
                            delay(LIVE_DRAW_MS)
                            if (liveDirty) {
                                liveDirty = false
                                drawLive()
                            }
                        }
                    }
                    withTimeoutOrNull(untilClose) {
                        AngelFeed.run(app, token, onState = { state ->
                            // A new connection's first snapshot only sets the baseline: the gap is not counted.
                            if (state == AngelFeed.State.Connecting) footprint.resetBaseline()
                            feedState = state
                            bindOrderFlow()
                        }) { tick ->
                            // A snapshot stamped far from now (a feed glitch) is counted at the phone's time.
                            val now = System.currentTimeMillis()
                            val stamped = if (abs(tick.exchangeMillis - now) > TICK_SKEW_MS) tick.copy(exchangeMillis = now) else tick
                            if (footprint.add(stamped)) liveDirty = true
                        }
                    }
                    drawer.cancel()
                }
                if (!MarketClock.isOpen(MarketClock.now())) {
                    liveClosed = true
                    feedState = null
                    bindOrderFlow()
                }
            }
        }
    }

    /** Closes the feed and forgets its bars: the next time the tab opens, the live part starts again. */
    private fun stopFeed() {
        feedJob?.cancel()
        feedJob = null
        liveFlow = null
        feedState = null
        liveNoToken = false
        liveClosed = false
        liveDirty = false
    }

    /** The live bars and when the feed started, once some volume has been counted; null otherwise. */
    private fun liveBars(): Pair<List<OrderFlowBar>, java.time.Instant>? {
        val flow = liveFlow ?: return null
        val since = flow.liveSince ?: return null
        return flow.bars().takeIf { it.isNotEmpty() }?.let { it to since }
    }

    /** The estimate up to the feed's start, then the live bars, in the chosen candle length. */
    private fun liveDrawn(live: Pair<List<OrderFlowBar>, java.time.Instant>): LiveFlow.Drawn {
        val estimate = flowCandles?.let { OrderFlowBars.estimate(stock.symbol, it, flowMinutes, Int.MAX_VALUE) }.orEmpty()
        return LiveFlow.combine(estimate, live.first, live.second, flowMinutes, FLOW_BARS)
    }

    /** New ticks: the chart and its summary updated in place, following the latest bar when already at the end. */
    private fun drawLive() {
        val chart = liveChart
        val scroll = liveScroll
        val summary = liveSummary
        val live = liveBars()
        if (chart == null || scroll == null || summary == null || live == null || !liveChartIsLive || !chart.isAttachedToWindow) {
            bindOrderFlow()
            return
        }
        val drawn = liveDrawn(live)
        val step = OrderFlowBars.rowStep(drawn.bars)
        val rows = OrderFlowBars.rebin(drawn.bars, step)
        val atEnd = scroll.scrollX + scroll.width >= chart.width - scroll.width / 4
        chart.setBars(rows, step, drawn.cumulative, drawn.estimateCount, liveFeed = true)
        summary.text = flowSummary(rows, drawn.cumulative)
        if (atEnd) scroll.post { scroll.fullScroll(View.FOCUS_RIGHT) }
    }

    /** "10:42 · Vol … · Δ … · Cum Δ … · POC …" for the latest of [rows]. */
    private fun flowSummary(rows: List<OrderFlowBar>, cumulative: List<Long>): String {
        val latest = rows.last()
        return activity.getString(
            R.string.orderflow_summary,
            MarketClock.now(latest.start.toEpochMilli()).toLocalTime().toString(),
            FootprintCanvasView.compact(latest.totalVolume),
            FootprintCanvasView.signed(latest.delta),
            FootprintCanvasView.signed(cumulative.lastOrNull() ?: 0L),
            latest.poc?.setScale(2)?.toPlainString() ?: "—",
        )
    }

    /** Angel One's line on the tab, with its colour; null when there is nothing to say. */
    private fun angelLine(live: Boolean): Pair<String, Int>? = when {
        stock.market != Market.NSE -> null
        !AngelVault.isSaved(activity) ->
            if (AngelVault.isOffered(activity)) activity.getString(R.string.angel_hint) to R.color.text_secondary else null
        liveNoToken -> activity.getString(R.string.angel_no_token, stock.symbol) to R.color.text_secondary
        liveClosed -> activity.getString(R.string.angel_market_closed) to R.color.text_secondary
        else -> when (val state = feedState) {
            null -> null
            AngelFeed.State.Connecting -> activity.getString(R.string.angel_connecting) to R.color.text_secondary
            AngelFeed.State.Live -> if (live) null else activity.getString(R.string.angel_live) to R.color.bull
            is AngelFeed.State.Failed -> when (state.code) {
                "AUTH" -> activity.getString(R.string.angel_failed_auth)
                "ELSEWHERE" -> activity.getString(R.string.angel_failed_elsewhere)
                "NO_KEYS" -> activity.getString(R.string.angel_failed_keys)
                else -> activity.getString(R.string.angel_failed, state.message.ifBlank { state.code })
            } to R.color.warn
        }
    }

    /** The Order Flow tab's candle length, in minutes ([FLOW_MINUTES]). */
    private var flowMinutes = FLOW_MINUTES_DEFAULT

    /** The latest session's one-minute candles, for the estimate; null until read. */
    private var flowCandles: List<IntradayPlan.Candle>? = null
    private var flowLoading = false
    private var flowFailed = false

    /**
     * This NSE stock's footprint: its imported executed trades ([OrderFlowCsv]) when the file has them, else an
     * estimate from Yahoo's one-minute candles ([OrderFlowBars.estimate]), which the tab says plainly is not the
     * exchange's order flow. The candles are read when the tab is first opened ([loadFlow]).
     */
    private fun bindOrderFlow() {
        val content = ui.detailOrderFlow
        content.removeAllViews()
        liveChart = null
        liveScroll = null
        liveSummary = null
        liveChartIsLive = false
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        fun line(value: String, size: Float = 13f, bold: Boolean = false, @ColorRes tone: Int = R.color.text_primary): TextView =
            TextView(activity).apply {
                text = value
                textSize = size
                setTextColor(color(tone))
                if (bold) setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(8), dp(6), dp(8), dp(6))
            }.also { content.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }

        line(activity.getString(R.string.orderflow_stock_title, stock.symbol), 18f, true)
        val imported = orderFlowDataset?.barsBySymbol?.get(stock.symbol.uppercase(Locale.US)).orEmpty()
        // Angel One's live bars first, while the feed has counted some; then imported trades; then the estimate.
        val live = liveBars()
        val real = imported.isNotEmpty() && live == null
        line(
            when {
                live != null -> activity.getString(R.string.angel_live)
                real -> activity.getString(R.string.orderflow_source_csv, orderFlowDataset?.sourceName.orEmpty())
                else -> activity.getString(R.string.orderflow_source_estimate)
            },
            12f,
            tone = if (live != null || real) R.color.bull else R.color.warn,
        )
        angelLine(live != null)?.let { (text, tone) -> line(text, 12f, tone = tone) }
        if (orderFlowDataset != null && !real && live == null) line(activity.getString(R.string.orderflow_stock_csv_missing, stock.symbol), 12f)

        // The candle length: 1, 3, 5 or 15 minutes.
        val lengths = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        FLOW_MINUTES.forEach { minutes ->
            lengths.addView(com.google.android.material.button.MaterialButton(
                activity,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle,
            ).apply {
                text = activity.getString(R.string.orderflow_minutes, minutes)
                isAllCaps = false
                isCheckable = true
                isChecked = minutes == flowMinutes
                setOnClickListener {
                    flowMinutes = minutes
                    bindOrderFlow()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        }
        content.addView(lengths, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(8), dp(4), dp(8), dp(4))
        })

        // Every candle of the session, for the cumulative delta from the open; the last few are drawn. Live: the
        // estimate up to the feed's start, faint, then the live bars, the cumulative delta counted from LIVE.
        val mixed = live?.let { liveDrawn(it) }
        val session = if (real) {
            OrderFlowBars.aggregate(imported, flowMinutes)
        } else {
            flowCandles?.let { OrderFlowBars.estimate(stock.symbol, it, flowMinutes, Int.MAX_VALUE) }.orEmpty()
        }
        val cumulative = mixed?.cumulative ?: OrderFlowBars.cumulativeDeltas(session).takeLast(FLOW_BARS)
        val drawn = if (mixed != null) {
            mixed.bars
        } else if (real) {
            session.takeLast(FLOW_BARS)
        } else {
            flowCandles?.let { OrderFlowBars.estimate(stock.symbol, it, flowMinutes, FLOW_BARS) }.orEmpty()
        }
        val latest = drawn.lastOrNull()
        when {
            latest != null -> {
                val step = OrderFlowBars.rowStep(drawn)
                val rows = OrderFlowBars.rebin(drawn, step)
                liveSummary = line(flowSummary(rows, cumulative), 13f, true)
                val panel = FootprintCanvasView.panel(
                    activity,
                    rows,
                    step,
                    cumulative,
                    activity.getString(R.string.orderflow_read_note),
                    estimateCount = mixed?.estimateCount ?: 0,
                    liveFeed = mixed != null,
                )
                content.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                liveScroll = panel
                liveChart = panel.getChildAt(0) as? FootprintCanvasView
                liveChartIsLive = mixed != null
                line(activity.getString(R.string.orderflow_read_note), 12f, tone = R.color.text_secondary)
                when {
                    mixed != null -> line(activity.getString(R.string.angel_live_note), 12f, tone = R.color.text_secondary)
                    !real -> line(activity.getString(R.string.orderflow_estimate_note), 12f, tone = R.color.text_secondary)
                }
            }
            flowLoading -> line(activity.getString(R.string.orderflow_loading), 13f)
            flowFailed -> line(activity.getString(R.string.orderflow_failed), 13f, tone = R.color.warn)
            flowCandles != null -> line(activity.getString(R.string.orderflow_no_candles), 13f)
        }
        if (!real && live == null) {
            val refresh = com.google.android.material.button.MaterialButton(
                activity,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle,
            ).apply {
                text = activity.getString(R.string.orderflow_refresh)
                isAllCaps = false
                isEnabled = !flowLoading
                setOnClickListener { loadFlow() }
            }
            content.addView(refresh, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(12), dp(8), dp(12), 0)
            })
        }
        val import = com.google.android.material.button.MaterialButton(activity).apply {
            text = activity.getString(R.string.orderflow_import)
            isAllCaps = false
            setOnClickListener { onImportOrderFlow?.invoke() }
            isVisible = onImportOrderFlow != null
        }
        content.addView(import, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(12), dp(8), dp(12), dp(12))
        })
    }

    /** The stock's news: its exchange filings and newspapers' articles ([NewsRepository]), newest first. */
    private fun bindNews() {
        activity.lifecycleScope.launch {
            val news = withContext(Dispatchers.IO) { runCatching { NewsRepository.stock(stock) }.getOrNull() }
            showNews(news)
            // A volume spike with no news is the framework's operator red flag.
            framework?.news(news?.takeUnless { it.failed }?.items)
        }
    }

    /**
     * At least [StockNews.TAB_MIN] items ([StockNews.forTab]), up to [NEWS_SHOWN], then the rest behind "और N
     * ख़बरें"; routine filings (notices in newspapers, trading windows, certificates) fold away at the end. The tab
     * names how many there are, with a dot when one came since the last close.
     */
    private fun showNews(news: NewsRepository.Result?) {
        val list = ui.detailNews
        list.removeAllViews()
        if (news == null || news.failed) {
            ui.detailNewsStatus.setText(R.string.news_failed)
            return
        }
        if (news.items.isEmpty()) {
            ui.detailNewsStatus.setText(R.string.news_none)
            return
        }
        ui.detailNewsStatus.setText(if (news.wide) R.string.news_subtitle_wide else R.string.news_subtitle)
        val now = System.currentTimeMillis()
        addEvents(list, Catalysts.upcoming(news.items, MarketClock.now(now).toLocalDate()))
        val (shown, routine) = StockNews.forTab(news.items)
        shown.take(NEWS_SHOWN).forEach { addNews(list, it, now) }
        foldedNews(list, shown.drop(NEWS_SHOWN), now) { activity.getString(R.string.news_more, it) }
        foldedNews(list, routine, now) { activity.getString(R.string.news_routine, it) }
        ui.detailTabs.getTabAt(TAB_NEWS)?.let { tab ->
            tab.text = activity.getString(R.string.detail_tab_news_count, news.items.size)
            if (shown.any { !it.routine && StockNews.timing(it.at, now) != null }) {
                tab.orCreateBadge.backgroundColor = color(R.color.brand_primary)
            }
        }
    }

    /** The company's coming events from its filings ([Catalysts]), above the news; nothing when it named none. */
    private fun addEvents(parent: LinearLayout, events: List<Catalysts.Event>) {
        if (events.isEmpty()) return
        val day = java.time.format.DateTimeFormatter.ofPattern("d MMM, EEE").withLocale(activity.dateLocale())
        val lines = SpannableStringBuilder()
        val title = activity.getString(R.string.events_title)
        lines.append(title)
        lines.setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        for (event in events) {
            lines.append("\n")
            lines.append(
                activity.getString(
                    R.string.events_line,
                    day.format(event.day),
                    activity.getString(
                        when (event.kind) {
                            Catalysts.Kind.RESULTS -> R.string.events_results
                            Catalysts.Kind.DIVIDEND -> R.string.events_dividend
                            Catalysts.Kind.MEETING -> R.string.events_meeting
                            Catalysts.Kind.BONUS -> R.string.events_bonus
                            Catalysts.Kind.SPLIT -> R.string.events_split
                            Catalysts.Kind.BUYBACK -> R.string.events_buyback
                            Catalysts.Kind.RIGHTS -> R.string.events_rights
                            Catalysts.Kind.BOARD -> R.string.events_board
                        },
                    ),
                ),
            )
        }
        parent.addView(
            TextView(activity).apply {
                text = lines
                setTextColor(color(R.color.text_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setLineSpacing(0f, 1.2f)
                val pad = (12 * resources.displayMetrics.density).roundToInt()
                setPadding(pad, pad, pad, pad)
                setBackgroundResource(R.drawable.bg_icon_tile)
                backgroundTintList = ColorStateList.valueOf(color(R.color.warn_container))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                val m = (8 * activity.resources.displayMetrics.density).roundToInt()
                setMargins(m, m, m, m)
            },
        )
    }

    /** [items] behind a line that opens them in place; nothing when there are none. */
    private fun foldedNews(parent: LinearLayout, items: List<NewsItem>, now: Long, label: (Int) -> String) {
        if (items.isEmpty()) return
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isVisible = false
        }
        val more = TextView(activity).apply {
            text = label(items.size)
            setTextColor(ContextCompat.getColor(activity, R.color.brand_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            val pad = (8 * resources.displayMetrics.density).roundToInt()
            setPadding(pad, pad, pad, pad)
            val ripple = TypedValue().also { activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
            setBackgroundResource(ripple.resourceId)
        }
        more.setOnClickListener {
            if (box.childCount == 0) items.forEach { addNews(box, it, now) }
            box.isVisible = true
            more.isVisible = false
        }
        parent.addView(more)
        parent.addView(box)
    }

    private fun addNews(parent: LinearLayout, item: NewsItem, now: Long) {
        val row = ItemNewsBinding.inflate(activity.layoutInflater, parent, true)
        val (kindText, kindContainer) = NewsLabels.colors(item.kind)
        row.newsKind.setText(NewsLabels.label(item.kind))
        row.newsKind.setTextColor(ContextCompat.getColor(activity, kindText))
        row.newsKind.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, kindContainer))
        val timing = StockNews.timing(item.at, now)
        row.newsTiming.isVisible = timing != null
        timing?.let {
            val (text, container) = NewsLabels.timingColors(it)
            row.newsTiming.setText(NewsLabels.timing(it))
            row.newsTiming.setTextColor(ContextCompat.getColor(activity, text))
            row.newsTiming.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, container))
        }
        row.newsWhen.text = NewsLabels.whenText(activity, item.at, now)
        row.newsTitle.text = item.title
        row.newsSource.text = when {
            !item.official -> item.source
            item.pdf -> activity.getString(R.string.news_source_filing, item.source)
            else -> activity.getString(R.string.news_source_filing_page, item.source)
        }
        row.root.setOnClickListener {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, item.url.toUri()))
            } catch (error: ActivityNotFoundException) {
                Toast.makeText(activity, R.string.news_open_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** The R/S history, fetched off the main thread: its file comes the first time a stock in it is opened. */
    private fun bindCr360History() {
        if (cr360 == null) {
            ui.detailCr360HistorySection.isVisible = false
            return
        }
        activity.lifecycleScope.launch {
            val history = withContext(Dispatchers.IO) { runCatching { Cr360Repository.history(activity, stock.symbol) }.getOrNull() }
            showCr360History(history)
        }
    }

    private fun showCr360History(history: Cr360History?) {
        historyCame = true
        this.history = history
        openers.forEach { it.fill() }  // a part or line opened before the file came
        if (history == null || (history.quarters.isEmpty() && history.holders.isEmpty() && history.years.isEmpty())) {
            ui.detailCr360HistoryStatus.setText(R.string.detail_cr360_history_missing)
            return
        }
        ui.detailCr360HistoryStatus.setText(R.string.detail_cr360_history_subtitle)
        val section = ui.detailCr360History
        if (history.holders.isNotEmpty()) addHolders(section, history.holders)
        if (history.quarters.isNotEmpty()) addQuarters(section, history.quarters)
        if (history.years.isNotEmpty()) addYears(section, history.years)
        history.chart?.let { addHistoryChart(section, it) }
    }

    /** Shareholding by quarter, newest first; FII and DII show their step from the quarter before (▲ bought, ▼ sold). */
    private fun addHolders(parent: ViewGroup, holders: List<Cr360History.Holding>) {
        val card = historyCard(parent, R.string.cr360_history_holders_title)
        historyRow(
            card.historyTable, header = true,
            activity.getString(R.string.cr360_history_quarter),
            activity.getString(R.string.cr360_history_promoter),
            "FII",
            "DII",
            activity.getString(R.string.cr360_history_public),
        )
        for (i in holders.indices.reversed()) {
            val row = holders[i]
            val before = holders.getOrNull(i - 1)
            historyRow(
                card.historyTable, header = false,
                Cr360History.label(row.period),
                holding(row.promoter, null),
                holding(row.fii, before?.fii),
                holding(row.dii, before?.dii),
                holding(row.public, null),
            )
        }
        val first = holders.first()
        val last = holders.last()
        val summary = if (holders.size >= 2 && first.fii != null && last.fii != null && first.dii != null && last.dii != null) {
            "\n" + activity.getString(
                R.string.cr360_history_holders_summary,
                Cr360History.label(first.period), Cr360History.label(last.period),
                Cr360Format.number(first.fii, 2), Cr360Format.number(last.fii, 2), Cr360Format.signed(last.fii - first.fii, 2),
                Cr360Format.number(first.dii, 2), Cr360Format.number(last.dii, 2), Cr360Format.signed(last.dii - first.dii, 2),
            )
        } else {
            ""
        }
        card.historyNote.text = activity.getString(R.string.cr360_history_holders_note) + summary
        card.historyNote.isVisible = true
    }

    /** A holding in %, with its step from the quarter before under it when there is one. */
    private fun holding(value: Double?, before: Double?): CharSequence {
        if (value == null) return activity.getString(R.string.stat_empty)
        val text = SpannableStringBuilder(Cr360Format.number(value, 2))
        if (before != null) {
            val step = value - before
            val label = Cr360Format.step(step)
            val start = text.length
            text.append("\n").append(label)
            val tone = when {
                label == "0" -> R.color.text_secondary
                step > 0 -> R.color.bull
                else -> R.color.bear
            }
            text.setSpan(ForegroundColorSpan(color(tone)), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(RelativeSizeSpan(0.85f), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return text
    }

    /** Results by quarter (or half-year), newest first, in ₹ crore; a loss in red. */
    private fun addQuarters(parent: ViewGroup, quarters: List<Cr360History.Quarter>) {
        val halfYearly = cr360?.facts?.get(Fact.HALF_YEARLY) == 1.0
        val card = historyCard(parent, if (halfYearly) R.string.cr360_history_halves_title else R.string.cr360_history_quarters_title)
        historyRow(
            card.historyTable, header = true,
            activity.getString(if (halfYearly) R.string.cr360_history_half else R.string.cr360_history_quarter),
            activity.getString(R.string.cr360_history_sales),
            activity.getString(R.string.cr360_history_profit),
            activity.getString(R.string.cr360_history_eps),
        )
        for (row in quarters.asReversed()) {
            historyRow(
                card.historyTable, header = false,
                Cr360History.label(row.period),
                amount(row.sales),
                amount(row.profit, signedTone = true),
                row.eps?.let { Cr360Format.number(it, 2) } ?: activity.getString(R.string.stat_empty),
            )
        }
    }

    /** Yearly results, cash flow and debt, newest first, in ₹ crore. */
    private fun addYears(parent: ViewGroup, years: List<Cr360History.Year>) {
        val card = historyCard(parent, R.string.cr360_history_years_title)
        historyRow(
            card.historyTable, header = true,
            activity.getString(R.string.cr360_history_year),
            activity.getString(R.string.cr360_history_sales),
            activity.getString(R.string.cr360_history_profit),
            activity.getString(R.string.cr360_history_operating_cash),
            activity.getString(R.string.cr360_history_free_cash),
            activity.getString(R.string.cr360_history_debt),
        )
        for (row in years.asReversed()) {
            historyRow(
                card.historyTable, header = false,
                Cr360History.yearLabel(row.period),
                amount(row.sales),
                amount(row.profit, signedTone = true),
                amount(row.operatingCash, signedTone = true),
                amount(row.freeCash, signedTone = true),
                amount(row.debt),
            )
        }
    }

    /** Three years of month-end closes, with the highest and lowest month-end and today's. */
    private fun addHistoryChart(parent: ViewGroup, chart: Cr360History.Chart) {
        val months = chart.closes.mapIndexedNotNull { i, close ->
            close?.takeIf { it.isFinite() && it > 0.0 }?.let { Cr360History.monthAfter(chart.firstMonth, i) to it }
        }
        if (months.size < 2) return
        val card = ItemCr360HistoryChartBinding.inflate(activity.layoutInflater, parent, true)
        fitInPart(card.root, parent)
        val closes = months.map { it.second }
        val high = months.maxBy { it.second }
        val low = months.minBy { it.second }
        val trend = if (closes.last() >= closes.first()) R.color.bull else R.color.bear
        card.historyChart.setData(closes, emptyList(), color(trend))
        card.historyChartNote.text = activity.getString(
            R.string.cr360_history_chart_note,
            StockFormat.price(closes.last()),
            StockFormat.price(high.second), Cr360History.label(high.first),
            StockFormat.price(low.second), Cr360History.label(low.first),
        )
        card.historyChart.contentDescription = activity.getString(
            R.string.cr360_history_chart_description,
            Cr360History.label(months.first().first), Cr360History.label(months.last().first),
            StockFormat.price(low.second), StockFormat.price(high.second), StockFormat.price(closes.last()),
        )
    }

    private fun historyCard(parent: ViewGroup, @StringRes title: Int): ItemCr360HistoryTableBinding =
        ItemCr360HistoryTableBinding.inflate(activity.layoutInflater, parent, true).also {
            it.historyTitle.setText(title)
            fitInPart(it.root, parent)
        }

    /** A history card opened under an R/S part sits in the part's own padding rather than the section's margins. */
    private fun fitInPart(card: View, parent: ViewGroup) {
        if (parent == ui.detailCr360History) return
        (card.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.marginStart = 0
            it.marginEnd = 0
            card.layoutParams = it
        }
    }

    /** One table row: the first cell is the period, the rest are figures aligned to the right. */
    private fun historyRow(table: TableLayout, header: Boolean, vararg cells: CharSequence) {
        val row = TableRow(activity)
        cells.forEachIndexed { index, cell ->
            row.addView(
                TextView(activity).apply {
                    text = cell
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (header) 11f else 12f)
                    setTextColor(color(if (header) R.color.text_secondary else R.color.text_primary))
                    if (header) setTypeface(typeface, Typeface.BOLD)
                    fontFeatureSettings = "tnum"
                    gravity = if (index == 0) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.END or Gravity.CENTER_VERTICAL
                    val pad = (4 * resources.displayMetrics.density).roundToInt()
                    setPadding(pad, pad, pad, pad)
                },
            )
        }
        table.addView(row)
    }

    /** A ₹ crore figure; with [signedTone], a negative one (a loss, cash going out) in red. */
    private fun amount(value: Double?, signedTone: Boolean = false): CharSequence {
        if (value == null) return activity.getString(R.string.stat_empty)
        val text = Cr360Format.amount(value)
        if (!signedTone || value >= 0) return text
        return SpannableString(text).apply { setSpan(ForegroundColorSpan(color(R.color.bear)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    private fun partName(key: String): String = when (key) {
        ScoreKeys.LIQUIDITY -> activity.getString(R.string.detail_part_liquidity)
        ScoreKeys.VOLUME -> activity.getString(R.string.detail_part_volume)
        ScoreKeys.MOMENTUM -> activity.getString(R.string.detail_part_momentum)
        ScoreKeys.BREAKOUT -> activity.getString(R.string.detail_part_breakout)
        ScoreKeys.TREND -> activity.getString(R.string.detail_part_trend)
        ScoreKeys.SUPPORT -> activity.getString(R.string.detail_part_support)
        else -> key.replaceFirstChar { it.uppercaseChar() }
    }

    private class Stat(
        val label: String,
        val value: String,
        val note: String? = null,
        @ColorRes val noteColor: Int = R.color.text_secondary,
    )

    private fun bindStats() {
        val stats = buildList {
            stock.marketCapCr?.takeIf { it.isFinite() && it > 0.0 }?.let {
                add(Stat(activity.getString(R.string.detail_stat_market_cap), StockFormat.crore(it)))
            }
            if (stock.volume.isFinite() && stock.volume > 0.0) {
                add(
                    Stat(
                        activity.getString(R.string.detail_stat_volume),
                        StockFormat.shares(stock.volume),
                        activity.getString(if (stock.live) R.string.detail_stat_volume_live_note else R.string.detail_stat_volume_note),
                    ),
                )
                add(
                    Stat(
                        activity.getString(R.string.detail_stat_turnover),
                        StockFormat.crore(stock.turnoverCr),
                        activity.getString(R.string.detail_stat_turnover_note),
                    ),
                )
            }
            if (stock.rvol.isFinite() && stock.rvol > 0.0) {
                add(
                    Stat(
                        activity.getString(R.string.detail_stat_rvol),
                        activity.getString(R.string.detail_stat_rvol_value, StockFormat.rvol(stock.rvol)),
                        activity.getString(if (stock.live) R.string.detail_stat_rvol_live_note else R.string.detail_stat_rvol_note),
                        if (stock.rvol >= StockFormat.SPIKE_RVOL) R.color.warn else R.color.text_secondary,
                    ),
                )
            }
            stock.support?.let { floor ->
                val note = activity.getString(
                    if (floor.long) R.string.detail_stat_support_long_note else R.string.detail_stat_support_note,
                    StockFormat.supportAge(floor),
                    floor.touches,
                    percent(maxOf(0.0, floor.distancePct(stock.price))),
                )
                add(
                    Stat(
                        activity.getString(R.string.detail_stat_support),
                        rupees(floor.level),
                        note,
                        if (floor.long) R.color.bull else R.color.text_secondary,
                    ),
                )
            }
            structure?.let { addAll(structureStats(it)) }
        }
        if (stats.isEmpty()) {
            ui.detailStatsSection.isVisible = false
            return
        }
        for (pair in stats.chunked(2)) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
            }
            ui.detailStats.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            pair.forEach { addStat(row, it) }
            // An odd last tile keeps half the width, like the tiles above it.
            if (pair.size == 1) {
                ItemDetailStatBinding.inflate(activity.layoutInflater, row, true).root.visibility = View.INVISIBLE
            }
        }
    }

    /** 20D high, ATR and moving averages: only the ones the scanner filled with usable numbers. */
    private fun structureStats(structure: PriceStructure): List<Stat> {
        val price = stock.price
        if (!(price > 0.0)) return emptyList()
        val stats = mutableListOf<Stat>()
        if (structure.high20.isFinite() && structure.high20 > 0.0) {
            val distance = (price / structure.high20 - 1.0) * 100.0
            val above = distance >= 0.0
            stats += Stat(
                activity.getString(R.string.detail_stat_high20),
                rupees(structure.high20),
                activity.getString(
                    if (above) R.string.detail_stat_high20_above else R.string.detail_stat_high20_below,
                    percent(distance),
                ),
                if (above) R.color.bull else R.color.text_secondary,
            )
        }
        if (structure.atr14.isFinite() && structure.atr14 > 0.0) {
            stats += Stat(
                activity.getString(R.string.detail_stat_atr),
                rupees(structure.atr14),
                activity.getString(R.string.detail_stat_atr_note, percent(structure.atr14 / price * 100.0)),
            )
        }
        movingAverage(R.string.detail_stat_sma20, structure.sma20)?.let { stats += it }
        structure.sma50?.let { sma -> movingAverage(R.string.detail_stat_sma50, sma)?.let { stats += it } }
        structure.rsi14?.takeIf { it.isFinite() }?.let { stats += rsiStat(it) }
        val macd = structure.macd?.takeIf { it.isFinite() }
        val signal = structure.macdSignal?.takeIf { it.isFinite() }
        if (macd != null && signal != null) stats += macdStat(macd, signal, structure.macdCrossAge)
        return stats
    }

    /** RSI (14) with the zone it is in: overbought, rising, weak or oversold. */
    private fun rsiStat(rsi: Double): Stat {
        val (note, tone) = when {
            rsi >= 70.0 -> R.string.detail_stat_rsi_overbought to R.color.warn
            rsi >= 50.0 -> R.string.detail_stat_rsi_strong to R.color.bull
            rsi >= 30.0 -> R.string.detail_stat_rsi_weak to R.color.text_secondary
            else -> R.string.detail_stat_rsi_oversold to R.color.warn
        }
        return Stat(activity.getString(R.string.detail_stat_rsi), StockFormat.score(rsi).removeSuffix(".0"), activity.getString(note), tone)
    }

    /** MACD against its signal line: rising or falling, when it last crossed above, and which side of zero it is. */
    private fun macdStat(macd: Double, signal: Double, crossAge: Int?): Stat {
        val above = macd > signal
        val cross = if (above && crossAge != null) {
            activity.getString(R.string.detail_stat_macd_crossed, StockFormat.sessionsAgo(crossAge))
        } else {
            activity.getString(R.string.detail_stat_macd_below)
        }
        val zero = activity.getString(if (macd >= 0.0) R.string.detail_stat_macd_zero_above else R.string.detail_stat_macd_zero_below)
        return Stat(
            activity.getString(R.string.detail_stat_macd),
            activity.getString(if (above) R.string.detail_stat_macd_bull else R.string.detail_stat_macd_bear),
            "$cross · $zero",
            if (above) R.color.bull else R.color.bear,
        )
    }

    private fun movingAverage(@StringRes label: Int, sma: Double): Stat? {
        if (!sma.isFinite() || sma <= 0.0) return null
        val distance = (stock.price / sma - 1.0) * 100.0
        val above = distance >= 0.0
        return Stat(
            activity.getString(label),
            rupees(sma),
            activity.getString(if (above) R.string.detail_stat_sma_above else R.string.detail_stat_sma_below, percent(distance)),
            if (above) R.color.bull else R.color.bear,
        )
    }

    private fun addStat(row: LinearLayout, stat: Stat) {
        val tile = ItemDetailStatBinding.inflate(activity.layoutInflater, row, true)
        tile.statLabel.text = stat.label
        tile.statValue.text = stat.value
        tile.statNote.isVisible = stat.note != null
        tile.statNote.text = stat.note.orEmpty()
        tile.statNote.setTextColor(color(stat.noteColor))
        tile.root.contentDescription = listOfNotNull(stat.label, stat.value, stat.note).joinToString(", ")
    }

    @ColorInt
    private fun color(@ColorRes id: Int): Int = ContextCompat.getColor(activity, id)

    private fun rupees(value: Double): String = activity.getString(R.string.item_price, StockFormat.price(value))

    /** Short labels for the chart pills: no paise once the price reaches four digits. */
    private fun chartPrice(value: Double): String =
        if (value >= 1_000.0) StockFormat.count(value.roundToInt()) else StockFormat.price(value)

    /** Unsigned, one decimal: the surrounding text says above or below. */
    private fun percent(value: Double): String = String.format(Locale.US, "%.1f%%", abs(value))

    private companion object {
        /** How often the open sheet's live price and today's chart are read ([watchLive]). */
        const val DETAIL_MS = 15_000L

        /** How often the Order Flow tab's estimate is drawn again from fresh minutes. */
        const val FLOW_MS = 60_000L

        val LIVE_TIME: java.time.format.DateTimeFormatter =
            java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US).withZone(MarketClock.INDIA)

        /** Targets drawn on the chart; all of them are listed in the plan card. */
        const val CHART_TARGETS = 2

        /** Raw points outside these are eased towards 0 and 100 ([BreakoutSignals.soft]). */
        const val SOFT_LOW = 15.0
        const val SOFT_HIGH = 85.0

        /** News items shown at once; the rest open behind "और N ख़बरें". */
        const val NEWS_SHOWN = 20

        /** The खबरें tab's place; जानकारी is first. */
        const val TAB_NEWS = 1
        const val TAB_ORDER_FLOW = 2
        const val TAB_OVERVIEW = 0

        /** The Order Flow tab's candle lengths, in minutes; [FLOW_MINUTES_DEFAULT] first shown. */
        val FLOW_MINUTES = listOf(1, 3, 5, 15)
        const val FLOW_MINUTES_DEFAULT = 5

        /** Candles drawn on the Order Flow tab; older ones scroll in sideways. */
        const val FLOW_BARS = 12

        /** The live footprint is drawn again at most this often. */
        const val LIVE_DRAW_MS = 1_000L

        /** A live snapshot's exchange time further than this from the phone's clock is not trusted. */
        const val TICK_SKEW_MS = 10 * 60_000L
    }
}