package com.rohit.share_scan

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.rohit.share_scan.HorizonNav.onRoom
import com.rohit.share_scan.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {
    private val scan: ScanViewModel by viewModels()
    private val updates: UpdateViewModel by viewModels()
    private lateinit var settings: AppSettings
    private lateinit var ui: ActivityMainBinding
    private val adapter = StockAdapter(
        onOpen = { openChart(it) },
        onStar = { scan.toggleStar(it.symbol) },
        onNews = { openChart(it, onNews = true) },
        onChart = { openStockChart(it, settings.chartSite) },
    )
    private var shownResults: List<ScanResult>? = null
    private var shownFilters: ScanFilters? = null
    private var shownSort: SortMode? = null
    private var shownAscending: Boolean? = null
    private var shownWatchlistOnly: Boolean? = null
    private var shownScanMode: ScanMode? = null
    private var shownSupportReach: Double? = null
    private var shownQuery: String? = null
    private var shownProduct: String? = null
    /** The product the list's product chip shows, so its picture is set once per product. */
    private var shownProductChip: String? = null
    private var shownWatchlist: Set<String>? = null
    private var shownQuotes: Map<String, LiveQuote>? = null
    private var shownCr360: Cr360Book? = null
    private val closeSearchOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeSearch()
    }

    /** On the update screen Back leaves the app: nothing under it can be used until the new version is in. */
    private val leaveOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = finish()
    }

    /** The login the app waits for, while it is up ([requireLogin]). */
    private var loginGate: BottomSheetDialog? = null

    /** A copy's warning while it is up ([warnOfCopy]); the login waits until it is closed. */
    private var copyWarning: AlertDialog? = null

    /** Shows or puts away [loginGate] as the account signs in or out. */
    private val loginWatch = FirebaseAuth.AuthStateListener { requireLogin() }
    /** In the watchlist, Back goes to the full list rather than out of the app. */
    private val leaveWatchlistOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = scan.setWatchlistOnly(false)
    }
    /** With a product picked, Back shows every company again. */
    private val clearProductOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = scan.setProduct(null)
    }
    private var filterSheet: BottomSheetDialog? = null
    private var detailSheet: BottomSheetDialog? = null
    /** The menu or whichever of its sheets is open; only one shows at a time. */
    private var menuSheet: BottomSheetDialog? = null
    private var shownRing = -1
    /**
     * The Space Glass background's screen (Menu → Background): the slim header, the scan panel and the floating bar,
     * read when the screen is created. The list itself is drawn in [listStyle].
     */
    private var compact = false
    /** The plain look's cards, chips and sliders in place of the glass: Space Glass's table and Horizon. */
    private val flat: Boolean get() = compact || settings.background.plain
    /** How the list draws its stocks: Menu → Layout's pick, or the background's own (cards, or the compact table). */
    private var listStyle = ItemStyle.CARD
    /** Room on either side of the list beyond the system bars': the bento grid's tiles keep their gutter. */
    private var listSide = 0
    /** The room Horizon's bar takes from the bottom (upright) or the start (the rail); none in the other looks. */
    private var navBottom = 0
    /** Horizon's home above the list; null in the other looks. */
    private var horizon: HorizonHome? = null
    private var navStart = 0
    /** The compact list's scan controls (the Breakout/Support chips and the scan board), shown in [scanPanel]. */
    private var panelContent: LinearLayout? = null
    private var scanPanel: BottomSheetDialog? = null
    private var compactShare: Chip? = null
    private var radarSpin: ObjectAnimator? = null
    /** A notification's stock, opened once the list holds it. */
    private var pendingSymbol: String? = null
    /** The pending stock opens on its खबरें tab (a news notification's). */
    private var pendingNews = false
    private var sectorSheet: BottomSheetDialog? = null
    private var watchlistSheet: BottomSheetDialog? = null
    private var clearDialog: AlertDialog? = null
    private var orderFlowDataset: OrderFlowDataset? = null
    /** Stock to reopen on its own Order Flow tab after a CSV import launched from its detail sheet. */
    private var pendingOrderFlowStock: ScanResult? = null
    private val orderFlowPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) lifecycleScope.launch {
            val loaded = runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        val source = uri.lastPathSegment?.substringAfterLast(':') ?: "CSV"
                        OrderFlowCsv.decode(reader, source)
                    } ?: error("Could not open the selected CSV file")
                }
            }
            loaded.onSuccess {
                orderFlowDataset = it
                val stock = pendingOrderFlowStock
                pendingOrderFlowStock = null
                if (stock != null) openChart(stock, onOrderFlow = true) else openOrderFlow(fromMenu = true)
            }.onFailure {
                pendingOrderFlowStock = null
                Toast.makeText(this@MainActivity, getString(R.string.orderflow_import_error, it.message ?: "Invalid CSV"), Toast.LENGTH_LONG).show()
            }
        }
    }
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        // The picked theme has to be in place before any view (or the window background) is created.
        settings = AppSettings(this)
        setTheme(settings.themeStyle())
        // The glass mode goes over the theme: cards, sheets, chips and switches read their glass from it. Glass
        // switched off, or Horizon, lays flat, solid surfaces over it instead.
        theme.applyStyle(if (settings.background.wearsGlass(settings.glassEnabled)) settings.glassStyle.overlay else GLASS_OFF_OVERLAY, true)
        // The picked font over all of it; the phone's own lays nothing.
        settings.font.overlay?.let {
            theme.applyStyle(R.style.ThemeOverlay_ShareScan_Font, true)
            theme.applyStyle(it, true)
        }
        super.onCreate(savedInstanceState)
        // Hinglish stays the app's language on a phone set to another one, until a language is picked.
        Languages.settle(this)
        Languages.applyWords(this)
        enableEdgeToEdge()
        ui = ActivityMainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        offerCrashReport()
        if (CopyCheck.result(this) == CopyCheck.Result.COPY) warnOfCopy()
        // Menu → Background picks the background and the layout with it: the Milky Way behind the cards, or Space
        // Glass's grid and price line behind the compact table. Either wears the theme's colours; the hidden view never
        // bakes or animates.
        compact = settings.background.compact
        // Horizon has no sky at all: its plain day or night is the window's own background.
        ui.galaxySky.isVisible = !compact && !settings.background.plain
        ui.spaceSky.isVisible = compact
        // Menu → Layout draws the list on either background; its cards wear the background's glass or flat look.
        listStyle = settings.listLayout.style(settings.background)
        adapter.style = listStyle
        adapter.flat = flat
        adapter.productIcons = settings.productIcons
        if (listStyle == ItemStyle.BENTO) {
            ui.results.layoutManager = GridLayoutManager(this, BENTO_COLUMNS)
            listSide = resources.getDimensionPixelSize(R.dimen.bento_side)
        }
        ui.galaxySky.palette = settings.theme.skyPalette
        if (settings.theme != ThemeChoice.SPACE_GLASS) ui.spaceSky.tintWith(this)
        // Horizon shows no sky, so neither one runs behind it.
        ui.galaxySky.animate = settings.skyAnimation && !settings.background.plain
        ui.spaceSky.animate = settings.skyAnimation && !settings.background.plain
        // The version running, beside the name.
        updates.installedName.takeIf { it.isNotEmpty() }?.let {
            ui.appVersion.text = getString(R.string.header_version, it)
            ui.appVersion.isVisible = true
        }
        ui.hero.clipToOutline = true
        // The scan board, its button and the empty-state circle wear the Filters chip's glass; so do the stock
        // cards (StockAdapter) and the filter sheet's sliders and button (FilterSheet).
        ui.hero.wearChipGlass(HERO_CORNER_DP, tintBoost = 1.5f)
        ui.startButton.wearChipGlass(START_BUTTON_CORNER_DP, tintBoost = 1.8f, ripple = true)
        ui.emptyCircle.wearChipGlass(null, tintBoost = 2f)
        // Frosted glass: the Milky Way behind the scan board is drawn blurred, and follows the board as the bar scrolls.
        // Space Glass's compact table keeps the board in its scan panel, off the screen behind it.
        if (settings.background.wearsGlass(settings.glassEnabled) && !compact) {
            val glass = settings.glassStyle
            ui.galaxySky.frost(ui.hero, glass.heroFrost, glass.heroShade, HERO_CORNER_DP * resources.displayMetrics.density)
        }
        ui.appBar.addOnOffsetChangedListener { _, _ -> (if (compact) ui.spaceSky else ui.galaxySky).invalidate() }
        ui.results.adapter = adapter
        if (compact) setUpCompact()
        if (settings.background.plain) {
            setUpHorizonNav()
            buildScanPanel()
            horizon = HorizonHome(this, ui, scan).also { it.setUp() }
        }
        applyWindowInsets()
        setUpListTools()
        if (compact || settings.background.plain) {
            styleBarChips()
            styleScanPanel()
        }
        ui.updateAction.setOnClickListener { updates.proceed() }
        // After the list's own Back handlers (setUpListTools), so it comes first while the update screen is up.
        onBackPressedDispatcher.addCallback(this, leaveOnBack)
        ui.menuButton.setOnClickListener { openMenu() }
        ui.paperButton.setOnClickListener { openPaper(fromMenu = false) }
        ui.sectorChip.setOnClickListener { openSectors(fromMenu = false) }
        if (savedInstanceState == null) {
            intent.getStringExtra(Notifier.EXTRA_SYMBOL)?.let { openFromNotification(it, intent.getBooleanExtra(Notifier.EXTRA_NEWS, false)) }
            if (intent.getBooleanExtra(Notifier.EXTRA_INSTALL, false)) updates.installWhenReady()
            if (intent.getBooleanExtra(Notifier.EXTRA_PAPER, false)) openPaper(fromMenu = false)
            if (intent.getBooleanExtra(Notifier.EXTRA_BIG_MONEY, false)) openBigMoney(fromMenu = false)
            if (intent.getBooleanExtra(Notifier.EXTRA_SAMBHAVNA, false)) openSambhavna()
            if (intent.getBooleanExtra(HorizonNav.EXTRA_MENU, false)) openMenu()
        }
        // The paper account's background checks go on while it has orders waiting or shares open.
        if (PaperEngine.watched(PaperStore.load(this)).isNotEmpty()) PaperWorker.schedule(this)
        if ((settings.liveScan && settings.liveAlerts) || settings.watchAlerts || settings.newsAlerts || settings.bigMoneyAlerts ||
            settings.sambhavnaAlerts
        ) {
            askToNotify(again = false)
        }

        ui.startButton.setOnClickListener {
            // While a scan runs the same button stops it.
            if (scan.uiState.value.isRunning) {
                scan.stopScan()
            } else {
                ui.appBar.setExpanded(true, true)
                scan.startScan()
            }
        }
        ui.clearScanButton.setOnClickListener { askToClear() }
        ui.filterChip.setOnClickListener {
            filterSheet?.dismiss()
            val state = scan.uiState.value
            // Each scan keeps its own filters: the Support scan's count among the stocks on a long floor.
            filterSheet = if (state.scanMode == ScanMode.SUPPORT) {
                FilterSheet(
                    this,
                    state,
                    state.supportFilters,
                    state.supportReached.map { it.stock },
                    ScanFilters(limit = 0),
                    scan::setSupportFilters,
                    flat = flat,
                    top = filterTop(state),
                )
            } else {
                FilterSheet(this, state, state.filters, state.results, ScanFilters(), scan::setFilters, flat = flat, top = filterTop(state))
            }.show()
        }
        // The sort chip, or its ▾, opens the sorts in a drop-down.
        ui.sortChip.setOnClickListener { pickSortFrom(ui.sortChip) }
        ui.sortChip.setOnCloseIconClickListener { pickSortFrom(ui.sortChip) }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { scan.uiState.collect { render(it) } }
                launch { updates.offer.collect { renderUpdate(it) } }
                launch { updates.installRequests.collect { install(it) } }
                launch { updates.checkResults.collect { showUpdateCheck(it) } }
                launch { pollQuotes() }
                launch {
                    // Keeps the elapsed-time clock in the hero card ticking during a scan, and the market's state
                    // (LIVE or closed) current while the screen is up.
                    var tick = 0
                    while (true) {
                        delay(1_000)
                        val state = scan.uiState.value
                        if (state.isRunning || ++tick % MARKET_REFRESH_S == 0) renderHero(state)
                    }
                }
            }
        }
    }

    /**
     * Live prices while the screen is up ([LiveQuotes]): every [LIVE_LIST_MS] in market hours, the shares on the screen
     * and the watchlist's, unless a scan is bringing fresh prices of its own. Out of market hours it asks for nothing
     * and only lets the last prices go stale. Ends with the screen ([repeatOnLifecycle]).
     */
    private suspend fun pollQuotes() {
        while (true) {
            val state = scan.uiState.value
            val now = System.currentTimeMillis()
            if (MarketClock.isOpen(MarketClock.now(now)) && !state.isRunning && state.results.isNotEmpty()) {
                val rows = (state.results + state.watchExtras).associateBy { it.symbol }
                val stocks = LiveQuotes.pick(visibleSymbols(), state.watchlist).mapNotNull { rows[it] }
                val fresh = withContext(Dispatchers.IO) { runCatching { IntradayRepository.quotes(stocks) }.getOrNull().orEmpty() }
                scan.putQuotes(fresh)
            } else {
                scan.putQuotes(emptyMap(), now)
            }
            // Just opened, the kept scan still on its way from disk: ask again as soon as it is in.
            val waiting = state.results.isEmpty() && state.reading
            delay(if (waiting && MarketClock.isOpen(MarketClock.now(now))) LIVE_FIRST_MS else LIVE_LIST_MS)
        }
    }

    /** The symbols of the cards on the screen now. */
    private fun visibleSymbols(): List<String> {
        val manager = ui.results.layoutManager as? LinearLayoutManager ?: return emptyList()
        val first = manager.findFirstVisibleItemPosition()
        val last = manager.findLastVisibleItemPosition()
        val rows = adapter.currentList
        // Not laid out yet (the first round after opening): the top cards, which are the ones about to show.
        if (first == RecyclerView.NO_POSITION || last < first) return rows.take(FIRST_CARDS).map { it.stock.symbol }
        return (first..last).mapNotNull { rows.getOrNull(it)?.stock?.symbol }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Notifier.EXTRA_SYMBOL)?.let { openFromNotification(it, intent.getBooleanExtra(Notifier.EXTRA_NEWS, false)) }
        if (intent.getBooleanExtra(Notifier.EXTRA_INSTALL, false)) updates.installWhenReady()
        if (intent.getBooleanExtra(Notifier.EXTRA_PAPER, false)) openPaper(fromMenu = false)
        if (intent.getBooleanExtra(Notifier.EXTRA_BIG_MONEY, false)) openBigMoney(fromMenu = false)
        if (intent.getBooleanExtra(Notifier.EXTRA_SAMBHAVNA, false)) openSambhavna()
        // Horizon's bar on बाज़ार or Order Block: Menu comes back here and opens.
        if (intent.getBooleanExtra(HorizonNav.EXTRA_MENU, false)) openMenu()
    }

    /**
     * A notification's stock: opened at once when the list holds it, or as soon as the kept scan is read from disk; if it
     * is not there by then (or a scan under way does not bring it), the user is told rather than left with the bare list.
     */
    private fun openFromNotification(symbol: String, news: Boolean) {
        pendingSymbol = symbol
        pendingNews = news
        // Until the screen is up the list's first render opens it.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) openPending(scan.uiState.value)
        lifecycleScope.launch {
            // On a fresh start the whole list takes seconds to read; the stock's own row is found first, and opens
            // once the R/S and learned-setup files are in (or a moment has passed without them).
            if (!ScanEngine.read.value) {
                val row = withContext(Dispatchers.IO) { ScanEngine.peek(this@MainActivity, symbol) }
                if (row != null && pendingSymbol == symbol) {
                    withTimeoutOrNull(BOOKS_WAIT_MS) {
                        scan.uiState.first { it.cr360 !== Cr360Book.EMPTY && it.setups !== SetupBook.EMPTY }
                    }
                    lifecycle.withStarted {
                        if (pendingSymbol == symbol) {
                            pendingSymbol = null
                            openChart(row, onNews = news)
                        }
                    }
                }
            }
            ScanEngine.read.first { it }
            scan.uiState.first { !it.isRunning }
            // The list renders the kept or finished scan a moment later.
            delay(PENDING_GRACE_MS)
            if (pendingSymbol == symbol) {
                pendingSymbol = null
                Toast.makeText(this@MainActivity, getString(R.string.notify_open_missing, symbol), Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AppScreen.open = true
        // The scan's result is on the screen now.
        Notifier.cancelScanDone(this)
        // Signed in, the watchlist follows the account; a change from another phone shows here at once.
        CloudWatchlist.start(this) { scan.showWatchlist(it) }
        // The app is for signed-in users: signed out (or after signing out or deleting the account), it asks first.
        AccountManager.auth(this)?.addAuthStateListener(loginWatch)
        requireLogin()
        // Back after a while: a release that came out meanwhile is required too.
        updates.checkIfDue()
        // Once a day, this phone counts towards how many use the app (seen by its maker alone).
        UsageCounter.checkIn(this, updates.installedName)
        // 🎯 संभावना's evening names, when they came out while the app was away.
        scan.refreshSambhavna()
    }

    override fun onStop() {
        AppScreen.open = false
        CloudWatchlist.stop(this)
        AccountManager.auth(this)?.removeAuthStateListener(loginWatch)
        super.onStop()
    }

    override fun onDestroy() {
        radarSpin?.cancel()
        closeSheets()
        super.onDestroy()
    }

    /** Every sheet and dialog the screen has open, the login included. */
    private fun closeSheets() {
        filterSheet?.dismiss()
        detailSheet?.dismiss()
        menuSheet?.dismiss()
        menuSheet = null
        loginGate?.dismiss()
        loginGate = null
        sectorSheet?.dismiss()
        watchlistSheet?.dismiss()
        clearDialog?.dismiss()
        scanPanel?.dismiss()
    }

    private fun render(state: ScanUiState) {
        renderHero(state)
        renderStats(state)
        renderResults(state)
        horizon?.render(state)
        // Only the user's own scan keeps the screen awake; live mode's run on their own.
        ui.root.keepScreenOn = state.isRunning && !state.runningAuto && settings.keepScreenOn
        openPending(state)
    }

    /**
     * A share tapped in बड़े पैसे की चाल: its detail when the list has it with a chart, else as a share without one
     * ([openUncharted]), with its name and exchange when the scan listed it.
     */
    private fun openBigMoneyShare(symbol: String) {
        val state = scan.uiState.value
        (state.results + state.watchExtras).firstOrNull { it.symbol == symbol && it.charted }?.let {
            openChart(it)
            return
        }
        openUncharted(
            state.unscanned.firstOrNull { it.symbol == symbol }
                ?: ScanResult(symbol = symbol, price = 0.0, score = 0.0, rvol = 0.0, change5d = 0.0),
        )
    }

    /**
     * A share the list has no chart for (one the scan listed but Yahoo did not chart, or a starred one not charted
     * yet): its chart is fetched now, the way the watchlist's extra stocks are, and its detail opened. With no chart to
     * be had (a new listing under the sessions the scan needs, or none on Yahoo) the share's own sheet opens
     * ([UnchartedShareSheet]): why, its बड़े पैसे की चाल card when it has one, and the buttons to other apps.
     */
    private fun openUncharted(stock: ScanResult) {
        val symbol = stock.symbol
        val money = scan.uiState.value.bigMoney
        if (money.of(symbol)?.tooNewToChart == true) {
            UnchartedShareSheet(this, money, stock, settings.chartSite).show()
            return
        }
        Toast.makeText(this, getString(R.string.big_money_share_loading, symbol), Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val row = withContext(Dispatchers.IO) {
                runCatching { NseScanner.refresh(listOf(stock)) }.getOrNull()?.firstOrNull()?.takeIf { it.charted }
            }
            lifecycle.withStarted {
                val book = scan.uiState.value.bigMoney
                // Without a chart, the share's own sheet: why, its Big Money card if it has one, and the buttons that
                // open it in a trading app or on the chart site.
                if (row != null) openChart(row) else UnchartedShareSheet(this@MainActivity, book, stock, settings.chartSite).show()
            }
        }
    }

    /**
     * The error a crash left last time ([CrashLog]), or else the end Android recorded that no error handler saw (a
     * native crash, the app stuck: [ExitHistory]), offered once: sent or copied, it tells which line failed. Its first
     * lines show in the window.
     */
    private fun offerCrashReport() {
        val app = applicationContext
        val title = getString(R.string.crash_title)
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                runCatching {
                    val found = CrashLog.take(app.filesDir)?.also { ExitHistory.markSeen(app) }
                        ?: ExitHistory.report(app, BuildConfig.VERSION_NAME, "${Build.MANUFACTURER} ${Build.MODEL}")
                    // Kept in Menu → सूचनाएँ too, to send again after the window is closed.
                    found?.also {
                        val entry = NotificationLog.Entry(System.currentTimeMillis(), NotificationLog.Kind.CRASH, title, it, null, NotificationLog.Opens.CRASH)
                        NotificationInbox.record(app, entry)
                    }
                }.getOrNull()
            } ?: return@launch
            lifecycle.withStarted { showCrashReport(report) }
        }
    }

    private fun showCrashReport(report: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.crash_title)
            .setMessage(getString(R.string.crash_body) + "\n\n" + report.lines().take(CRASH_PREVIEW_LINES).joinToString("\n"))
            .setPositiveButton(R.string.crash_send) { _, _ ->
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.crash_subject))
                    .putExtra(Intent.EXTRA_TEXT, report)
                runCatching { startActivity(Intent.createChooser(send, getString(R.string.crash_send))) }
            }
            .setNeutralButton(R.string.crash_copy) { _, _ ->
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(getString(R.string.crash_subject), report))
                Toast.makeText(this, R.string.crash_copied, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.sheet_close, null)
            .show()
    }

    /** Opens the stock a notification named, once the list (or the watchlist's stocks outside it) holds it. */
    private fun openPending(state: ScanUiState) {
        val symbol = pendingSymbol ?: return
        val stock = state.results.firstOrNull { it.symbol == symbol }
            ?: state.watchExtras.firstOrNull { it.symbol == symbol }
            ?: return
        pendingSymbol = null
        openChart(stock, onNews = pendingNews)
    }

    /**
     * Asks Android (13 and later) for permission to post the alerts. On its own the app asks once; [again] asks
     * whenever the user turns an alert on, and Android itself stops asking after the user said no twice.
     */
    private fun askToNotify(again: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || Notifier.canPost(this)) return
        val prefs = getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        if (!again && prefs.getBoolean(Prefs.NOTIFY_ASKED, false)) return
        prefs.edit { putBoolean(Prefs.NOTIFY_ASKED, true) }
        notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** The hero's top line: whether the market trades now and how fresh the list is, and whether live mode is on. */
    private fun renderMarket(state: ScanUiState) {
        val now = MarketClock.now()
        val phase = MarketClock.phase(now)
        val open = phase == MarketClock.Phase.OPEN
        val today = state.savedAt > 0 && MarketClock.now(state.savedAt).toLocalDate() == now.toLocalDate()
        val quoted = state.quotes.values.filter { LiveQuotes.isFresh(it, now.toInstant().toEpochMilli()) }.maxOfOrNull { it.at }
        val market = when {
            open && quoted != null -> getString(R.string.hero_live, clockTime(quoted))
            open && state.live && today -> getString(R.string.hero_live, clockTime(state.savedAt))
            open -> getString(R.string.hero_open)
            phase == MarketClock.Phase.BEFORE_OPEN -> getString(R.string.hero_before_open)
            else -> getString(R.string.hero_closed)
        }
        ui.heroLabel.text = if (settings.liveScan) getString(R.string.hero_auto, market, settings.liveInterval) else market
        ui.heroLabel.setTextColor(
            if (open) ContextCompat.getColor(this, R.color.bull) else if (settings.background.plain) flatMuted() else ContextCompat.getColor(this, R.color.hero_text_muted),
        )
    }

    /** "आज 11:42" for today, otherwise the day as well: "शुक्र 16 अक्टू 15:30". */
    internal fun whenScanned(millis: Long): String {
        val at = MarketClock.now(millis)
        return if (at.toLocalDate() == MarketClock.now().toLocalDate()) {
            getString(R.string.time_today, clockTime(millis))
        } else {
            DAY_TIME.withLocale(dateLocale()).format(at)
        }
    }

    /** Where the internet cut the scan, "991/2,663"; when that was, for one kept from an earlier start, whose count is gone. */
    internal fun lostWhere(state: ScanUiState): String =
        if (state.done < state.total) "${StockFormat.count(state.done)}/${StockFormat.count(state.total)}" else whenScanned(state.savedAt)

    private fun clockTime(millis: Long): String = CLOCK.format(Instant.ofEpochMilli(millis).atZone(MarketClock.INDIA))

    private fun renderHero(state: ScanUiState) {
        renderMarket(state)
        val support = state.scanMode == ScanMode.SUPPORT
        val clock = StockFormat.duration(state.elapsedAt(SystemClock.elapsedRealtime()))
        when (state.phase) {
            // A fresh start: the kept scan is on its way from disk, not missing.
            ScanPhase.IDLE -> if (state.reading) {
                showStatus(
                    getString(R.string.status_reading_title),
                    getString(R.string.status_reading_body),
                    R.drawable.ic_radar,
                    0,
                )
            } else {
                showStatus(
                    getString(if (support) R.string.support_ready_title else R.string.status_ready_title),
                    getString(if (support) R.string.support_ready_body else R.string.status_ready_body),
                    if (support) R.drawable.ic_support else R.drawable.ic_radar,
                    0,
                )
            }
            ScanPhase.LOADING -> showStatus(
                getString(if (state.runningAuto) R.string.status_auto_title else R.string.status_loading_title),
                getString(R.string.status_loading_body, clock),
                R.drawable.ic_radar,
                0,
            )
            ScanPhase.SCANNING -> showStatus(
                getString(if (state.runningAuto) R.string.status_auto_title else R.string.status_scanning_title),
                getString(
                    R.string.status_scanning_body,
                    StockFormat.count(state.done),
                    StockFormat.count(state.total),
                    clock,
                ),
                null,
                state.percent,
            )
            // A stopped scan keeps its ring where it stopped, so the share of stocks checked shows at a glance.
            ScanPhase.DONE -> if (state.stopped) {
                showStatus(
                    getString(if (state.lost) R.string.status_lost_title else R.string.status_stopped_title),
                    if (state.lost && state.done == state.total) {
                        getString(R.string.status_done_saved_body, state.visible.count { !it.unscanned }, whenScanned(state.savedAt))
                    } else if (state.total > 0 && !state.earlyStop) {
                        getString(
                            R.string.status_stopped_body,
                            StockFormat.count(state.done),
                            StockFormat.count(state.total),
                            clock,
                        )
                    } else {
                        getString(R.string.status_stopped_early_body)
                    },
                    R.drawable.ic_stop,
                    state.percent,
                )
            } else if (support) {
                showStatus(
                    getString(R.string.support_done_title),
                    getString(R.string.support_done_body, state.supportStocks.size, whenScanned(state.savedAt)),
                    R.drawable.ic_support,
                    100,
                )
            } else {
                showStatus(
                    getString(if (state.autoResults) R.string.status_auto_done_title else R.string.status_done_title),
                    getString(
                        if (state.narrowed) R.string.status_done_sectors_body else R.string.status_done_saved_body,
                        // The shares without a chart are in the list, but not among its candidates.
                        state.visible.count { !it.unscanned },
                        whenScanned(state.savedAt),
                    ),
                    R.drawable.ic_check,
                    100,
                )
            }
            ScanPhase.FAILED -> showStatus(
                getString(R.string.status_failed_title),
                state.error?.let { getString(R.string.status_failed_detail, scanFailure(it)) }
                    ?: getString(R.string.status_failed_body),
                R.drawable.ic_error,
                0,
            )
        }

        val (label, icon) = scanButtonOf(state)
        ui.startButton.setText(label)
        ui.startButton.setIconResource(icon)
        // A running scan's button stops it; it rests only while a stop finishes the requests under way.
        ui.startButton.isEnabled = !state.stopping
        // Nothing to clear without a scan, nor while one runs: it would put a scan straight back.
        ui.clearScanButton.isVisible = state.results.isNotEmpty() && !state.isRunning
        if (compact) renderPill(state)
    }

    /** The scan button's label and icon for [state]: SCAN, Stop, Rescan or Retry; Horizon's scan line shows the same. */
    internal fun scanButtonOf(state: ScanUiState): Pair<Int, Int> {
        val support = state.scanMode == ScanMode.SUPPORT
        val start = if (support) R.string.support_action_start else R.string.action_start
        return when (state.phase) {
            ScanPhase.IDLE -> start to R.drawable.ic_play
            ScanPhase.LOADING, ScanPhase.SCANNING ->
                (if (state.stopping) R.string.action_stopping else R.string.action_stop) to R.drawable.ic_stop
            ScanPhase.DONE -> if (state.stopped) {
                start to R.drawable.ic_play
            } else {
                (if (support) R.string.support_action_rescan else R.string.action_rescan) to R.drawable.ic_refresh
            }
            ScanPhase.FAILED -> R.string.action_retry to R.drawable.ic_refresh
        }
    }

    /** The compact header's status pill: what the scan is doing, with a dot green while live or scanning. */
    private fun renderPill(state: ScanUiState) {
        val count = StockFormat::count
        val now = MarketClock.now()
        val open = MarketClock.phase(now) == MarketClock.Phase.OPEN
        val today = state.savedAt > 0 && MarketClock.now(state.savedAt).toLocalDate() == now.toLocalDate()
        val (text, dot) = when (state.phase) {
            ScanPhase.IDLE -> getString(if (state.reading) R.string.pill_reading else R.string.pill_idle) to R.color.neutral
            ScanPhase.LOADING -> getString(R.string.pill_loading) to R.color.bull
            ScanPhase.SCANNING ->
                getString(R.string.pill_scanning, state.percent, count(state.done), count(state.total)) to R.color.bull
            ScanPhase.DONE -> if (state.lost) {
                getString(R.string.pill_lost, lostWhere(state)) to R.color.warn
            } else if (state.stopped) {
                getString(R.string.pill_stopped, state.percent, count(state.done), count(state.total)) to R.color.warn
            } else {
                val stocks = count(if (state.total > 0) state.total else state.results.size + state.unscanned.size)
                when {
                    state.scanMode == ScanMode.SUPPORT -> getString(R.string.pill_support_done, stocks)
                    open && state.live && today -> getString(R.string.pill_live_done, stocks)
                    else -> getString(R.string.pill_done, stocks)
                } to R.color.bull
            }
            ScanPhase.FAILED -> getString(R.string.pill_failed) to R.color.bear
        }
        ui.statusPillText.text = text
        ui.statusDot.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, dot))
        ui.statusPill.contentDescription = getString(R.string.pill_description, text)
    }

    /**
     * The compact list (the Space Glass background, Menu → Background): a slim pinned header with the scan's status pill in place of the
     * brand header, scan board and stats, the table's column names, and the list's tools in a floating bar at the
     * bottom. The scan board and the Breakout/Support chips move into a panel the pill opens ([openScanPanel]).
     */
    private fun setUpCompact() {
        val dp = resources.displayMetrics.density
        // The slim header becomes the app bar's first child: the bar keeps its children clear of the status bar only
        // while the first one shows, and the brand header it takes the place of is hidden. It stays put while the
        // list scrolls (no scroll flags; made in code they would default to scroll), so the pill and menu stay at hand.
        val headerHeight = ui.compactHeader.layoutParams.height
        ui.resultsSection.removeView(ui.compactHeader)
        ui.appBar.addView(ui.compactHeader, 0, AppBarLayout.LayoutParams(MATCH_PARENT, headerHeight).apply { scrollFlags = 0 })
        ui.brandHeader.isVisible = false
        ui.resultsHeading.isVisible = false
        ui.resultsSection.updatePadding(top = 0, bottom = 0)
        ui.compactHeader.isVisible = true
        // The table's column names, over the table alone.
        ui.compactColumns.isVisible = listStyle == ItemStyle.ROW
        // The version's major and minor, as the redesign's "Share Scan v1.2"; the About sheet has the full one.
        updates.installedName.takeIf { it.isNotEmpty() }?.let {
            ui.compactVersion.text = getString(R.string.header_version, it.split('.').take(2).joinToString("."))
        }
        ui.statusPill.setOnClickListener { openScanPanel() }
        ui.compactSearch.setOnClickListener { openSearch() }
        ui.compactMenu.setOnClickListener { openMenu() }
        ui.compactPaper.setOnClickListener { openPaper(fromMenu = false) }

        // The tools into the floating bar in their own order (Filters, Watchlist, the sort, the sector), then
        // sharing; the list keeps room under its last line.
        ui.resultsSection.removeView(ui.listToolsScroll)
        // Inset by the bar, not by its own padding: the chips would draw unfaded in the padding past the fading edges.
        ui.listToolsScroll.updatePadding(left = 0, right = 0)
        // The chips can run past the bar's end; its edges fade to show there is more to scroll to.
        ui.listToolsScroll.isHorizontalFadingEdgeEnabled = true
        ui.listToolsScroll.setFadingEdgeLength((20 * dp).roundToInt())
        ui.bottomBarTools.addView(ui.listToolsScroll, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        compactShare = (layoutInflater.inflate(R.layout.chip_share, ui.listTools, false) as Chip).also {
            it.setOnClickListener { shareShown() }
            ui.listTools.addView(it)
        }
        ui.bottomBar.isVisible = true
        ui.results.updatePadding(bottom = resources.getDimensionPixelSize(R.dimen.compact_list_bottom))

        buildScanPanel()
    }

    /**
     * The scan panel's content ([openScanPanel]): the Breakout/Support tiles and the scan board, moved out of the app bar.
     * Space Glass's status pill opens it, and so does Horizon's scan line.
     */
    private fun buildScanPanel() {
        val dp = resources.displayMetrics.density
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(bottom = (24 * dp).roundToInt())
        }
        for (view in listOf(ui.modeRow, ui.hero)) {
            (view.parent as ViewGroup).removeView(view)
            panel.addView(
                view,
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    if (view === ui.hero) {
                        marginStart = (16 * dp).roundToInt()
                        marginEnd = (16 * dp).roundToInt()
                    } else {
                        bottomMargin = (6 * dp).roundToInt()
                    }
                },
            )
        }
        panelContent = panel
    }

    /** The scan's controls in a sheet: Breakout or Support, the scan board with its SCAN / Stop and Clear buttons. */
    internal fun openScanPanel() {
        val content = panelContent ?: return
        scanPanel?.dismiss()
        (content.parent as? ViewGroup)?.removeView(content)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(BottomSheetDragHandleView(this@MainActivity))
            addView(content)
        }
        scanPanel = BottomSheetDialog(this).apply {
            fillWidth()
            setContentView(root)
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            behavior.skipCollapsed = true
            // The board goes back to waiting for the next time the pill is tapped.
            setOnDismissListener { root.removeView(content) }
            show()
        }
    }

    /**
     * The compact list's chips as the redesign draws them: outlined capsules, without the glass chips' shine or
     * ticks. In the floating bar, Filters, Watchlist, the sector, the sort and sharing are ringed in the accent; so is
     * the Support scan's reach. The scan panel's five ways in are grey until picked, the picked scan lit.
     */
    private fun styleBarChips() {
        listOfNotNull(ui.filterChip, ui.watchlistChip, ui.productChip, ui.sectorChip, ui.sortChip, ui.supportReachChip, compactShare)
            .forEach { it.wearFlat(accented = true) }
        modeTiles().forEach { it.wearFlatToggle() }
    }

    private fun modeTiles() = listOf(ui.modeBreakout, ui.modeSupport, ui.modeOrderBlock, ui.modeMarket, ui.modeSambhavna)

    /**
     * The scan panel's board in the redesign's flat style: a plain card with a hairline rim instead of the glass and
     * no art behind it, a slim ring in the accent, and capsule buttons: SCAN ringed and lit in the accent, Clear scan
     * in grey.
     */
    private fun styleScanPanel() {
        fun px(value: Int) = (value * resources.displayMetrics.density).roundToInt()
        val accent = flatAccent()
        val muted = flatMuted()

        ui.hero.background = flatCard()
        ui.heroArt.isVisible = false
        ui.heroContent.setPadding(px(16), px(16), px(16), px(16))
        ui.statusTitle.textSize = 19f
        ui.statusBody.textSize = 13f
        ui.statusBody.setTextColor(muted)
        // White in the layout, for the dark looks; Horizon's day card is white, so they take the ink and the muted ink.
        val ink = scanInk()
        for (text in listOf(ui.statusTitle, ui.ringPercent, ui.statScannedValue, ui.statTopValue, ui.statSpikesValue)) text.setTextColor(ink)
        if (settings.background.plain) {
            for (text in listOf(ui.statScannedLabel, ui.statTopLabel, ui.statSpikesLabel)) text.setTextColor(muted)
        }
        (ui.progressRing.parent as View).updateLayoutParams<ViewGroup.MarginLayoutParams> {
            width = px(60)
            height = px(60)
        }
        ui.progressRing.indicatorSize = px(60)
        ui.progressRing.trackThickness = px(5)
        ui.progressRing.setIndicatorColor(accent)
        ui.progressRing.trackColor = scanInk().withAlpha(0.1f)
        ui.ringIcon.updateLayoutParams<ViewGroup.LayoutParams> {
            width = px(24)
            height = px(24)
        }
        ImageViewCompat.setImageTintList(ui.ringIcon, ColorStateList.valueOf(accent))
        ui.ringPercent.textSize = 15f

        ui.startButton.wearFlatAction()
        ui.startButton.updateLayoutParams<ViewGroup.LayoutParams> { height = px(50) }
        // Round, and as tall as SCAN beside it.
        ui.clearScanButton.updateLayoutParams<ViewGroup.LayoutParams> {
            width = px(50)
            height = px(50)
        }
        ui.clearScanButton.cornerRadius = px(25)
        ui.clearScanButton.strokeColor = ColorStateList.valueOf(muted.withAlpha(0.45f))
        ui.clearScanButton.setTextColor(muted)
        ui.clearScanButton.iconTint = ColorStateList.valueOf(muted)
    }

    /** [icon] replaces the percentage in the middle of the progress ring when it is not null. */
    private fun showStatus(title: String, body: String, @DrawableRes icon: Int?, ring: Int) {
        ui.statusTitle.text = title
        ui.statusBody.text = body
        ui.ringIcon.isVisible = icon != null
        if (icon != null) ui.ringIcon.setImageResource(icon)
        ui.ringPercent.isVisible = icon == null
        ui.ringPercent.text = getString(R.string.percent, ring)
        if (ring != shownRing) {
            ui.progressRing.setProgressCompat(ring, shownRing >= 0)
            shownRing = ring
        }
    }

    private fun renderStats(state: ScanUiState) {
        // Before the first scan the three counts would only say "—"; the board shows them once there is something to count.
        ui.statsRow.isVisible = state.total > 0 || state.results.isNotEmpty()
        val empty = getString(R.string.stat_empty)
        ui.statScannedValue.text = if (state.total > 0) StockFormat.count(state.done) else empty
        if (state.scanMode == ScanMode.SUPPORT) {
            // How many stand on a six-month floor, and how many of them sit within 5% of it.
            val floors = state.supportStocks
            val near = floors.count { it.stock.support!!.distancePct(it.stock.price) <= NEAR_SUPPORT_PCT }
            ui.statTopLabel.setText(R.string.support_stat_long)
            ui.statSpikesLabel.setText(R.string.support_stat_near)
            ui.statTopValue.text = if (state.results.isEmpty()) empty else floors.size.toString()
            ui.statSpikesValue.text = if (state.results.isEmpty()) empty else near.toString()
        } else {
            ui.statTopLabel.setText(R.string.stat_top_score)
            ui.statSpikesLabel.setText(R.string.stat_spikes)
            ui.statTopValue.text = state.visible.firstOrNull()?.let { StockFormat.score(it.stock.score) } ?: empty
            ui.statSpikesValue.text = if (state.visible.isEmpty()) empty else state.volumeSpikes.toString()
        }
    }

    private fun renderResults(state: ScanUiState) {
        val shown = state.sortedResults
        val hasResults = shown.isNotEmpty()
        ui.resultCount.isVisible = hasResults
        ui.resultCount.text = StockFormat.count(shown.size)
        renderFilterChip(state.activeFilters)
        renderListTools(state, hasResults)
        // Invisible rather than gone: the hint also pushes the search and share buttons to the end of the row.
        ui.resultsHint.isInvisible = !hasResults
        ui.sortChip.isEnabled = hasResults
        renderSort(state)

        ui.results.isVisible = hasResults
        ui.emptyScroll.isVisible = !hasResults
        renderEmpty(state)

        // A star toggle only rebinds its card; anything that changes which stocks show, or their order, jumps to the top.
        // A fresh 360CR file redraws the cards' scores, and reorders a list sorted by them.
        val freshCr360 = state.cr360 !== shownCr360
        val freshMoney = state.bigMoney !== adapter.bigMoney
        if (freshCr360 || freshMoney || state.news !== adapter.news || state.products !== adapter.products ||
            state.sambhavna !== adapter.sambhavna
        ) {
            shownCr360 = state.cr360
            adapter.cr360 = state.cr360
            adapter.bigMoney = state.bigMoney
            adapter.sambhavna = state.sambhavna
            adapter.products = state.products
            adapter.news = state.news
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        val reorder = state.results !== shownResults || state.activeFilters != shownFilters || state.sort != shownSort ||
            state.ascending != shownAscending || state.watchlistOnly != shownWatchlistOnly ||
            state.scanMode != shownScanMode || state.supportReach != shownSupportReach || state.query != shownQuery ||
            state.product != shownProduct || (freshCr360 && (state.sort == SortMode.CR360 || state.product != null)) ||
            (freshMoney && state.activeFilters.bigMoney != ScanFilters.BigMoney.ALL)
        // Live prices only redraw the cards whose price moved: no jump to the top, no animation, the same order.
        fun live() = LiveQuotes.overlay(shown, state.quotes, System.currentTimeMillis())
        if (reorder || state.watchlist != shownWatchlist) {
            shownQuotes = state.quotes
            val freshResults = state.results !== shownResults
            // Live mode's fresh prices arrive while the user may be reading: the list keeps its place for them.
            val quiet = freshResults && shownResults != null && state.autoResults &&
                state.activeFilters == shownFilters && state.sort == shownSort && state.ascending == shownAscending &&
                state.watchlistOnly == shownWatchlistOnly && state.scanMode == shownScanMode &&
                state.supportReach == shownSupportReach && state.query == shownQuery && state.product == shownProduct
            shownResults = state.results
            shownFilters = state.activeFilters
            shownSort = state.sort
            shownAscending = state.ascending
            shownWatchlistOnly = state.watchlistOnly
            shownScanMode = state.scanMode
            shownSupportReach = state.supportReach
            shownQuery = state.query
            shownProduct = state.product
            shownWatchlist = state.watchlist
            val next = live()
            fun shown() {
                if (reorder && !quiet) ui.results.scrollToPosition(0)
                if (freshResults && hasResults && !quiet) ui.results.scheduleLayoutAnimation()
            }
            if (ListUpdate.swapWhole(adapter.currentList.map { it.stock.symbol }, next.map { it.stock.symbol })) {
                // Re-ranked long list: swapped whole, not diffed into thousands of moves ([ListUpdate]). The quiet
                // list keeps the place it was read at.
                val manager = ui.results.layoutManager as? LinearLayoutManager
                val first = if (quiet) manager?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION else RecyclerView.NO_POSITION
                val offset = manager?.findViewByPosition(first)?.let { it.top - ui.results.paddingTop } ?: 0
                adapter.submitList(null)
                adapter.submitList(next) {
                    shown()
                    if (first != RecyclerView.NO_POSITION) manager?.scrollToPositionWithOffset(first, offset)
                }
            } else {
                adapter.submitList(next) { shown() }
            }
        } else if (state.quotes !== shownQuotes) {
            shownQuotes = state.quotes
            adapter.submitList(live())
        }
    }

    private fun renderEmpty(state: ScanUiState) {
        if (state.phase == ScanPhase.DONE && state.results.isNotEmpty()) {
            if (!renderListEmpty(state)) {
                ui.emptyTitle.setText(R.string.empty_filtered_title)
                ui.emptyBody.text = getString(R.string.empty_filtered_body, StockFormat.count(state.results.size))
                ui.emptyIcon.setImageResource(R.drawable.ic_tune)
            }
        } else {
            val (title, body, icon) = when {
                state.isRunning -> Triple(
                    R.string.empty_scanning_title,
                    if (settings.keepScreenOn) R.string.empty_scanning_body else R.string.empty_scanning_body_screen_off,
                    R.drawable.ic_radar,
                )
                state.reading -> Triple(R.string.status_reading_title, R.string.empty_reading_body, R.drawable.ic_radar)
                state.phase == ScanPhase.IDLE ->
                    Triple(R.string.empty_title, if (compact) R.string.empty_body_compact else R.string.empty_body, R.drawable.ic_trending_up)
                state.stopped -> Triple(R.string.empty_stopped_title, R.string.empty_stopped_body, R.drawable.ic_stop)
                else -> Triple(R.string.empty_failed_title, R.string.empty_failed_body, R.drawable.ic_error)
            }
            ui.emptyTitle.setText(title)
            ui.emptyBody.setText(body)
            ui.emptyIcon.setImageResource(icon)
        }

        val spin = (state.isRunning || state.reading) && ui.emptyScroll.isVisible
        if (spin && radarSpin == null) {
            radarSpin = ObjectAnimator.ofFloat(ui.emptyIcon, View.ROTATION, 0f, 360f).apply {
                duration = 2_400
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                start()
            }
        } else if (!spin && radarSpin != null) {
            radarSpin?.cancel()
            radarSpin = null
            ui.emptyIcon.rotation = 0f
        }
    }

    /** The chip lights up with the accent (activated) and shows a count while any limit is set. */
    private fun renderFilterChip(filters: ScanFilters) {
        val active = filters.activeCount
        ui.filterChip.text = if (active > 0) getString(R.string.filters_active, active) else getString(R.string.filters)
        ui.filterChip.isActivated = active > 0
    }

    /** The sort chip names the sort in use with its direction: "RVOL ↓" highest first, "RVOL ↑" lowest first. */
    private fun renderSort(state: ScanUiState) {
        val text = sortText(state.sort, state.ascending)
        // Every progress tick renders; leave the chip alone unless its text changes, so it does not lay out again.
        if (ui.sortChip.text.toString() != text) ui.sortChip.text = text
        ui.sortChip.contentDescription = getString(R.string.sort_pick_described, sortName(state))
    }

    internal fun sortText(mode: SortMode, ascending: Boolean): String =
        getString(if (ascending) R.string.sort_up else R.string.sort_down, getString(sortLabel(mode)))

    /** "RVOL: कम से ज़्यादा". */
    internal fun sortName(state: ScanUiState): String = getString(
        R.string.sort_named,
        getString(sortLabel(state.sort)),
        getString(if (state.ascending) R.string.sort_low_first else R.string.sort_high_first),
    )

    /**
     * The sorts in a drop-down under [anchor], the one in use ticked with its direction. Another one picks it, highest
     * first; the one in use turns its order round. Support sorts by distance from the floor only in the Support scan.
     */
    internal fun pickSortFrom(anchor: View) {
        val state = scan.uiState.value
        val modes = SortMode.entries.filter { it != SortMode.SUPPORT || state.scanMode == ScanMode.SUPPORT }
        val popup = PopupMenu(this, anchor)
        modes.forEachIndexed { index, mode ->
            val title = if (mode == state.sort) sortText(mode, state.ascending) else getString(sortLabel(mode))
            popup.menu.add(SORT_GROUP, index, index, title).isChecked = mode == state.sort
        }
        popup.menu.setGroupCheckable(SORT_GROUP, true, true)
        popup.setOnMenuItemClickListener { item ->
            val mode = modes[item.itemId]
            val turning = scan.uiState.value.sort == mode
            scan.pickSort(mode)
            if (turning) Toast.makeText(this, sortName(scan.uiState.value), Toast.LENGTH_SHORT).show()
            true
        }
        popup.show()
    }

    /**
     * Horizon's sector row and Support reach at the top of Filters, as its home has no chips for them; null in the other
     * looks, which keep their chips.
     */
    private fun filterTop(state: ScanUiState): FilterSheet.FilterTop? {
        if (!settings.background.plain) return null
        val sectors = state.activeFilters.sectors
        val support = state.scanMode == ScanMode.SUPPORT
        return FilterSheet.FilterTop(
            sector = if (sectors.isEmpty()) getString(R.string.sector_chip) else sectors.sorted().joinToString(", "),
            onSector = { openSectors(fromMenu = false) },
            reaches = if (support) SUPPORT_REACHES.map(::reachLabel) else emptyList(),
            reach = SUPPORT_REACHES.indexOf(state.supportReach).coerceAtLeast(0),
            onReach = { scan.setSupportReach(SUPPORT_REACHES[it]) },
        )
    }

    /** The Support scan's distances above the floor in a drop-down under [anchor], the one in use ticked. */
    private fun pickReachFrom(anchor: View) {
        val now = scan.uiState.value.supportReach
        val popup = PopupMenu(this, anchor)
        SUPPORT_REACHES.forEachIndexed { index, reach ->
            popup.menu.add(SORT_GROUP, index, index, reachLabel(reach)).isChecked = reach == now
        }
        popup.menu.setGroupCheckable(SORT_GROUP, true, true)
        popup.setOnMenuItemClickListener { item ->
            scan.setSupportReach(SUPPORT_REACHES[item.itemId])
            true
        }
        popup.show()
    }

    /** Lights the tile of the scan in use; the other three tiles open their own screens and are never lit. */
    private fun showScanMode(support: Boolean) {
        ui.modeBreakout.isChecked = !support
        ui.modeSupport.isChecked = support
    }

    internal fun reachLabel(reach: Double?): String =
        reach?.let { getString(R.string.support_reach_within, it.toInt()) } ?: getString(R.string.support_reach_any)

    private fun sortLabel(mode: SortMode): Int = when (mode) {
        SortMode.SCORE -> R.string.sort_score
        SortMode.TODAY -> R.string.sort_today
        SortMode.RVOL -> R.string.sort_rvol
        SortMode.CHANGE -> R.string.sort_change
        SortMode.PRICE -> R.string.sort_price
        SortMode.SUPPORT -> R.string.sort_support
        SortMode.CR360 -> R.string.sort_cr360
    }

    private fun applyWindowInsets() {
        val listBottom = ui.results.paddingBottom
        val emptyBottom = ui.emptyState.paddingBottom
        val bars = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        // The app bar handles the status bar itself (fitsSystemWindows + statusBarForeground in the layout),
        // so content scrolled under the status bar stays hidden.
        val barBottom = (ui.bottomBar.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        ViewCompat.setOnApplyWindowInsetsListener(ui.listContainer) { _, insets ->
            val inset = insets.getInsets(bars)
            // The compact list's floating bar stays clear of the navigation bar.
            ui.bottomBar.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = barBottom + inset.bottom }
            // While the search keyboard is up, the last cards can still scroll above it; Horizon's bar takes its own room.
            val bottom = maxOf(inset.bottom, navBottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
            // The rail already keeps clear of the start side's system bar.
            val left = if (navStart > 0) 0 else inset.left
            ui.results.updatePadding(left = left + listSide, right = inset.right + listSide, bottom = listBottom + bottom)
            ui.emptyState.updatePadding(bottom = emptyBottom + bottom)
            insets
        }
    }

    /**
     * Horizon's bar: स्कैन is this screen; बाज़ार and Order Block open theirs, संभावना and Menu their sheets. The app bar and
     * the list move clear of the rail on a phone on its side, and the list's end clears the bottom bar.
     */
    private fun setUpHorizonNav() {
        val bar = HorizonNav.attach(this, ui.navHost, R.id.nav_scan) { item ->
            when (item) {
                R.id.nav_market -> startActivity(Intent(this, MarketActivity::class.java))
                R.id.nav_order_block -> startActivity(Intent(this, OrderBlockActivity::class.java))
                R.id.nav_sambhavna -> openSambhavna()
                R.id.nav_menu -> openMenu()
            }
        }
        bar.onRoom { bottom, start ->
            navBottom = bottom
            navStart = start
            for (view in listOf(ui.appBar, ui.listContainer)) {
                view.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = start }
            }
            ViewCompat.requestApplyInsets(ui.listContainer)
        }
    }

    /** Watchlist chip, symbol search and share button in the pinned results header. */
    private fun setUpListTools() {
        // A star toggle rebinds its card in place instead of cross-fading it.
        (ui.results.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        // Added last, the search's callback runs first: Back closes the search, then drops the product, then leaves the
        // watchlist.
        onBackPressedDispatcher.addCallback(this, leaveWatchlistOnBack)
        onBackPressedDispatcher.addCallback(this, clearProductOnBack)
        onBackPressedDispatcher.addCallback(this, closeSearchOnBack)
        // The chip opens the Watchlist page; while the list shows only the watchlist (from that page), it goes back to all.
        ui.watchlistChip.setOnClickListener {
            if (scan.uiState.value.watchlistOnly) scan.setWatchlistOnly(false) else openWatchlist()
            ui.watchlistChip.isChecked = scan.uiState.value.watchlistOnly
        }
        ui.watchlistChip.setOnCloseIconClickListener { scan.setWatchlistOnly(false) }
        ui.watchlistChip.closeIconContentDescription = getString(R.string.list_watchlist_leave)
        // The product picked on a detail sheet; the chip, or its ✕, shows every company again.
        ui.productChip.setOnClickListener { scan.setProduct(null) }
        ui.productChip.setOnCloseIconClickListener { scan.setProduct(null) }
        ui.productChip.closeIconContentDescription = getString(R.string.product_filter_leave)
        // A checkable tile flips itself on a tap, so the tap puts both tiles right again at once.
        ui.modeBreakout.setOnClickListener { scan.setScanMode(ScanMode.BREAKOUT); showScanMode(support = false) }
        ui.modeSupport.setOnClickListener { scan.setScanMode(ScanMode.SUPPORT); showScanMode(support = true) }
        ui.modeOrderBlock.setOnClickListener { startActivity(Intent(this, OrderBlockActivity::class.java)) }
        ui.modeMarket.setOnClickListener { startActivity(Intent(this, MarketActivity::class.java)) }
        ui.modeSambhavna.setOnClickListener { openSambhavna() }
        // The Support scan's reach: any distance above the floor, or within a few percent of it, picked from one list.
        ui.supportReachChip.setOnClickListener { pickReachFrom(ui.supportReachChip) }
        ui.supportReachChip.setOnCloseIconClickListener { pickReachFrom(ui.supportReachChip) }
        ui.searchButton.setOnClickListener { openSearch() }
        ui.searchClose.setOnClickListener { closeSearch() }
        ui.searchField.doAfterTextChanged { scan.setQuery(it?.toString().orEmpty()) }
        ui.searchField.setOnEditorActionListener { _, actionId, _ ->
            val search = actionId == EditorInfo.IME_ACTION_SEARCH
            if (search) keyboard().hide(WindowInsetsCompat.Type.ime())
            search
        }
        ui.shareButton.setOnClickListener { shareShown() }
    }

    private fun renderListTools(state: ScanUiState, hasResults: Boolean) {
        val stars = state.watchlist.size
        val watchlistLabel =
            if (stars > 0) getString(R.string.list_watchlist_count, stars) else getString(R.string.list_watchlist)
        if (ui.watchlistChip.text.toString() != watchlistLabel) ui.watchlistChip.text = watchlistLabel
        if (ui.watchlistChip.isChecked != state.watchlistOnly) ui.watchlistChip.isChecked = state.watchlistOnly
        // The ✕ on the chip shows the way back to the full list.
        ui.watchlistChip.isCloseIconVisible = state.watchlistOnly
        leaveWatchlistOnBack.isEnabled = state.watchlistOnly
        val product = state.product
        ui.productChip.isVisible = product != null
        clearProductOnBack.isEnabled = product != null
        if (product != null && product != shownProductChip) {
            // The product's picture leads the chip, its tint left off so the picture keeps its colours.
            shownProductChip = product
            ui.productChip.text = ProductLabels.name(this, product)
            ui.productChip.chipIcon = ProductLabels.image(product)?.let { ContextCompat.getDrawable(this, it) }
            ui.productChip.chipIconTint = null
            ui.productChip.isChipIconVisible = ui.productChip.chipIcon != null
        }

        // The Support scan has its own list and filters, a reach to pick and no watchlist view.
        val support = state.scanMode == ScanMode.SUPPORT
        showScanMode(support)
        ui.watchlistChip.isVisible = !support
        ui.supportReachChip.isVisible = support
        ui.supportReachChip.text = reachLabel(state.supportReach)

        val scanned = state.results.isNotEmpty()
        ui.searchButton.isVisible = scanned
        ui.shareButton.isVisible = scanned
        ui.shareButton.isEnabled = hasResults
        ui.shareButton.alpha = if (hasResults) 1f else 0.38f
        compactShare?.let {
            it.isVisible = scanned
            it.isEnabled = hasResults
        }
        ui.compactSearch.isEnabled = scanned
        ui.compactSearch.alpha = if (scanned) 1f else 0.38f

        ui.searchBar.isVisible = state.searchOpen
        closeSearchOnBack.isEnabled = state.searchOpen
        if (ui.searchField.text.toString() != state.typed) {
            ui.searchField.setText(state.typed)
            ui.searchField.setSelection(state.typed.length)
        }
    }

    /** Empty states for the watchlist and the search; false when the filters alone emptied the list. */
    private fun renderListEmpty(state: ScanUiState): Boolean {
        val product = state.product
        val (title, body, icon) = when {
            product != null && state.query.isBlank() -> Triple(
                getString(R.string.product_empty_title),
                getString(R.string.product_empty_body, ProductLabels.chip(this, product)),
                R.drawable.ic_tune,
            )
            state.listed.isNotEmpty() -> Triple(
                getString(R.string.list_empty_search_title),
                getString(R.string.list_empty_search_body, state.query.trim()),
                R.drawable.ic_search,
            )
            state.scanMode == ScanMode.SUPPORT -> Triple(
                getString(R.string.support_list_empty_title),
                getString(R.string.support_list_empty_body),
                R.drawable.ic_support,
            )
            !state.watchlistOnly -> return false
            state.watchlist.isEmpty() -> Triple(
                getString(R.string.list_empty_watchlist_title),
                getString(if (compact) R.string.list_empty_watchlist_body_compact else R.string.list_empty_watchlist_body),
                R.drawable.ic_star_outline,
            )
            // Stars with no chart yet, such as ones synced from another phone before any scan here.
            else -> Triple(
                getString(R.string.list_empty_watchlist_waiting_title),
                getString(R.string.list_empty_watchlist_waiting_body),
                R.drawable.ic_star,
            )
        }
        ui.emptyTitle.text = title
        ui.emptyBody.text = body
        ui.emptyIcon.setImageResource(icon)
        return true
    }

    private fun openSearch() {
        scan.openSearch()
        // Slide the header, hero and stats away so the search bar sits at the top, clear of the keyboard.
        ui.appBar.setExpanded(false, true)
        ui.searchBar.isVisible = true
        ui.searchField.requestFocus()
        keyboard().show(WindowInsetsCompat.Type.ime())
    }

    private fun closeSearch() {
        keyboard().hide(WindowInsetsCompat.Type.ime())
        // Hiding the bar also drops the field's focus, so it cannot pull the keyboard back.
        ui.searchBar.isVisible = false
        scan.closeSearch()
        // Bring back the header that opening search slid away, with its menu and SCAN button.
        ui.appBar.setExpanded(true, true)
    }

    private fun keyboard() = WindowCompat.getInsetsController(window, ui.searchField)

    /** Asks first, then clears the kept scan and its ranks, so the screen is back to before any scan. */
    private fun askToClear() {
        clearDialog?.dismiss()
        clearDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.clear_scan_title)
            .setMessage(R.string.clear_scan_body)
            .setNegativeButton(R.string.settings_confirm_no, null)
            .setPositiveButton(R.string.action_clear_scan) { _, _ ->
                // A live scan may have started while the question was open.
                if (scan.clearScans()) {
                    if (scan.uiState.value.searchOpen) closeSearch()
                    Toast.makeText(this, R.string.clear_scan_done, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.clear_scan_running, Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    /** Shares the top of the list exactly as shown, so filters, watchlist, search and sort all apply. */
    private fun shareShown() {
        val state = scan.uiState.value
        val stocks = state.sortedResults.map { it.stock }.filter { it.charted }.take(ShareText.COUNT)
        if (stocks.isEmpty()) return
        val active = state.activeFilters.activeCount
        val filters =
            if (active > 0) getString(R.string.list_share_filters, active) else getString(R.string.list_share_no_filters)
        val header = ShareText.header(getString(R.string.app_name), LocalDate.now(), filters)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, header)
            .putExtra(Intent.EXTRA_TEXT, ShareText.build(header, getString(R.string.list_share_line), stocks))
        try {
            startActivity(Intent.createChooser(send, getString(R.string.list_share_open)))
        } catch (error: ActivityNotFoundException) {
            Toast.makeText(this, R.string.list_share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * A newer release is required: its screen covers the app (and any sheet or login over it goes) until the new version
     * is installed, which restarts the app.
     */
    private fun renderUpdate(offer: UpdateOffer?) {
        ui.updateGate.isVisible = offer != null
        leaveOnBack.isEnabled = offer != null
        if (offer == null) {
            requireLogin()
            return
        }
        closeSheets()
        val ready = offer.step == UpdateStep.READY
        ui.updateTitle.setText(if (ready) R.string.update_title_ready else R.string.update_title)
        ui.updateVersions.text = getString(R.string.update_versions, offer.release.versionName, offer.installedName)
        ui.updateBody.text = when (offer.step) {
            UpdateStep.AVAILABLE -> getString(R.string.update_available_body)
            UpdateStep.DOWNLOADING -> getString(R.string.update_downloading_body, offer.percent)
            UpdateStep.READY -> getString(
                if (packageManager.canRequestPackageInstalls()) R.string.update_ready_body
                else R.string.update_ready_permission_body,
            )
            UpdateStep.FAILED -> getString(R.string.update_failed_body)
        }
        val downloading = offer.step == UpdateStep.DOWNLOADING
        ui.updateProgress.isVisible = downloading
        if (downloading) ui.updateProgress.setProgressCompat(offer.percent, true)
        ui.updateActions.isVisible = !downloading
        ui.updateAction.setText(
            when (offer.step) {
                UpdateStep.READY -> R.string.update_action_install
                UpdateStep.FAILED -> R.string.update_action_retry
                else -> R.string.update_action_download
            },
        )
    }

    /**
     * Hands a downloaded release to the system installer. Without the "install unknown apps" permission the
     * installer itself offers the setting and carries on with the install when the user comes back.
     */
    private fun install(apk: File) {
        // Its "ready to install" notification has done its job.
        Notifier.cancelUpdateReady(this)
        val uri = FileProvider.getUriForFile(this, "$packageName.${UpdateViewModel.UPDATE_FOLDER}", apk)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, AppUpdate.APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(view)
        } catch (error: ActivityNotFoundException) {
            Toast.makeText(this, R.string.update_install_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Opens the stock's detail sheet, on its जानकारी tab or ([onNews]) its खबरें tab; its button leads on to the chart
     * site picked in Settings.
     */
    private fun openChart(stock: ScanResult, onNews: Boolean = false, onOrderFlow: Boolean = false) {
        if (!stock.charted) {
            openUncharted(stock)
            return
        }
        detailSheet?.dismiss()
        val state = scan.uiState.value
        val alert = ScanEngine.watchStates(this)[stock.symbol]
        detailSheet = StockDetailSheet(
            this,
            stock,
            settings.chartSite,
            starred = stock.symbol in state.watchlist,
            alerts = settings.watchAlerts,
            alert = alert,
            cr360 = state.cr360.of(stock.symbol),
            bigMoney = state.bigMoney,
            sambhavna = state.sambhavna,
            products = state.products.of(stock.symbol, state.cr360),
            photos = state.photos.of(stock.symbol),
            setups = state.setups,
            openOnNews = onNews,
            openOnOrderFlow = onOrderFlow,
            orderFlowDataset = orderFlowDataset,
            onImportOrderFlow = {
                pendingOrderFlowStock = stock
                orderFlowPicker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel"))
            },
            onProduct = ::pickProduct,
            onStar = { scan.toggleStar(stock.symbol) },
        ).show()
    }

    /**
     * The Watchlist & P&L page: the starred stocks with their return since added, levels and alerts. Its list button
     * shows them in the home list instead, on the Breakout scan (the Support scan has no watchlist view).
     */
    private fun openWatchlist() {
        watchlistSheet?.dismiss()
        watchlistSheet = WatchlistSheet(this, scan, settings, compact, { openChart(it) }) {
            if (scan.uiState.value.scanMode == ScanMode.SUPPORT) scan.setScanMode(ScanMode.BREAKOUT)
            scan.setWatchlistOnly(true)
        }.show()
    }

    /** Industries by strength; picking one filters the list to it, the reset row clears the industry filter. */
    private fun openSectors(fromMenu: Boolean) {
        val state = scan.uiState.value
        val open = {
            SectorSheet(
                this,
                state.results,
                state.activeFilters.sectors,
                ::pickSector,
                if (fromMenu) ::openMenu else null,
                flat = flat,
            ).show()
        }
        if (fromMenu) {
            showMenuSheet(open)
        } else {
            sectorSheet?.dismiss()
            sectorSheet = open()
        }
    }

    /**
     * The list shows every company making [product] (a chip on a stock's detail sheet), past the Top limit, inside the
     * filters; it leaves the Watchlist page and the search, which would narrow it further.
     */
    private fun pickProduct(product: String) {
        watchlistSheet?.dismiss()
        if (scan.uiState.value.searchOpen) closeSearch()
        scan.setWatchlistOnly(false)
        scan.setProduct(product)
        ui.results.scrollToPosition(0)
        Toast.makeText(this, getString(R.string.product_applied, ProductLabels.chip(this, product)), Toast.LENGTH_SHORT).show()
    }

    private fun pickSector(sector: String?) {
        val state = scan.uiState.value
        val sectors = sector?.let(::setOf).orEmpty()
        if (state.scanMode == ScanMode.SUPPORT) {
            scan.setSupportFilters(state.supportFilters.copy(sectors = sectors))
        } else {
            scan.setFilters(state.filters.copy(sectors = sectors))
        }
        if (sector != null) Toast.makeText(this, getString(R.string.sector_applied, sector), Toast.LENGTH_SHORT).show()
    }

    private fun openMenu() {
        showMenuSheet {
            MenuSheet(this, updates.installedName, settings, ::onMenuPick).show()
        }
    }

    private fun onMenuPick(entry: MenuSheet.Entry) {
        when (entry) {
            MenuSheet.Entry.GUIDE -> showMenuSheet { GuideSheet(this, ::openMenu).show() }
            MenuSheet.Entry.ACCOUNT -> openAccount()
            MenuSheet.Entry.USAGE -> showMenuSheet { UsageSheet(this, ::openMenu).show() }
            MenuSheet.Entry.NOTIFICATIONS -> showMenuSheet { NotificationSheet(this, ::openInboxEntry, ::openMenu).show() }
            MenuSheet.Entry.SCAN -> showMenuSheet {
                ScanSheet(this, settings, SectorRepository.book(this), scanActions, ::openMenu).show()
            }
            MenuSheet.Entry.INTRADAY -> showMenuSheet {
                IntradaySheet(this, scan.uiState.value.results, { openChart(it) }, ::openMenu).show()
            }
            MenuSheet.Entry.ORDER_FLOW -> openOrderFlow(fromMenu = true)
            MenuSheet.Entry.ANGEL_ONE -> showMenuSheet { AngelOneSheet(this, ::openMenu).show() }
            MenuSheet.Entry.PAPER -> openPaper(fromMenu = true)
            MenuSheet.Entry.BIG_MONEY -> openBigMoney(fromMenu = true)
            MenuSheet.Entry.TRADE_LOG -> showMenuSheet {
                TradeLogSheet(this, { scan.uiState.value.priceOf(it) }, { openFromNotification(it, false) }, ::openMenu).show()
            }
            MenuSheet.Entry.TRACK_RECORD -> showMenuSheet { TrackRecordSheet(this, ScanEngine.journal(this), ::openMenu).show() }
            MenuSheet.Entry.SECTORS -> openSectors(fromMenu = true)
            MenuSheet.Entry.SETTINGS -> showMenuSheet {
                SettingsSheet(this, settings, scan.uiState.value.watchlist.size, settingsActions, ::openMenu).show()
            }
            MenuSheet.Entry.LOOK -> openLook()
            MenuSheet.Entry.ABOUT -> openAbout()
        }
    }

    /** Menu → 🎨 रूप-रंग; each of its sheets comes back to it. */
    private fun openLook() {
        showMenuSheet { LookSheet(this, settings, ::onLookPick, ::openMenu).show() }
    }

    private fun onLookPick(look: LookSheet.Look) {
        when (look) {
            LookSheet.Look.TEXT -> showMenuSheet { TextSheet(this, settings, ::applyFont, ::openLook).show() }
            LookSheet.Look.THEME -> showMenuSheet { ThemeSheet(this, settings.theme, ::applyTheme, ::openLook).show() }
            LookSheet.Look.DAY_NIGHT -> showMenuSheet { DayNightSheet(this, settings.dayNight, ::applyDayNight, ::openLook).show() }
            LookSheet.Look.BACKGROUND -> showMenuSheet {
                BackgroundSheet(this, settings.theme, settings.background, ::applyBackground, ::openLook).show()
            }
            LookSheet.Look.LAYOUT -> showMenuSheet {
                LayoutSheet(this, settings.theme, settings.background, settings.listLayout, ::applyLayout, ::openLook).show()
            }
        }
    }

    /** App के बारे में → Update देखें: looks for a newer release now; a debug build says it gets none. */
    private fun checkForUpdate() {
        if (updates.canCheck) Toast.makeText(this, R.string.update_checking, Toast.LENGTH_SHORT).show()
        updates.checkNow()
    }

    /**
     * Before the app can be used, the account has to be signed in ([AppGate]): the account sheet comes up and cannot be
     * closed, and Back leaves the app. It goes once the account signs in. A required update comes first, and a build
     * without a Firebase config (debug, CI) has no login to ask for.
     */
    private fun requireLogin() {
        val gate = AppGate.of(
            updateWaiting = updates.offer.value != null,
            loginConfigured = AccountManager.isConfigured,
            signedIn = AccountManager.profile(this) != null,
        )
        if (gate != AppGate.Gate.LOGIN) {
            if (gate == AppGate.Gate.NONE) {
                loginGate?.dismiss()
                loginGate = null
            }
            return
        }
        if (loginGate?.isShowing == true || copyWarning?.isShowing == true || isFinishing) return
        menuSheet?.dismiss()
        menuSheet = null
        // The privacy policy opens over the login, which stays under it.
        loginGate = AccountSheet(this, { GuideSheet(this, {}, GuideSheet.PRIVACY).show() }, {}, required = true).show()
    }

    private fun openAccount() {
        showMenuSheet {
            AccountSheet(this, { showMenuSheet { GuideSheet(this, ::openAccount, GuideSheet.PRIVACY).show() } }, ::openMenu).show()
        }
    }

    private fun openAbout() {
        showMenuSheet {
            AboutSheet(
                this, updates.installedName, updates.installedCode, ::checkForUpdate, ::shareApp, ::openReleases,
                { page -> showMenuSheet { GuideSheet(this, ::openAbout, page).show() } },
                ::openMenu,
            ).show()
        }
    }

    /** What a tap on an entry of Menu → सूचनाएँ opens: as its notification would have, or a crash's report again. */
    private fun openInboxEntry(entry: NotificationLog.Entry) {
        when (entry.opens) {
            NotificationLog.Opens.STOCK -> entry.symbol?.let { openFromNotification(it, news = false) }
            NotificationLog.Opens.NEWS -> entry.symbol?.let { openFromNotification(it, news = true) }
            NotificationLog.Opens.PAPER -> openPaper(fromMenu = false)
            NotificationLog.Opens.BIG_MONEY -> openBigMoney(fromMenu = false)
            NotificationLog.Opens.SAMBHAVNA -> openSambhavna()
            NotificationLog.Opens.CRASH -> showCrashReport(entry.text)
            NotificationLog.Opens.NOTHING -> Unit
        }
    }

    /** Paper Trading, from the header's button, a notification, or the menu (whose ← comes back to it). */
    private fun openPaper(fromMenu: Boolean) {
        showMenuSheet {
            PaperSheet(
                this,
                { scan.uiState.value.let { state -> (state.results + state.watchExtras).distinctBy { it.symbol } } },
                { openFromNotification(it, false) },
                if (fromMenu) ::openMenu else null,
            ).show()
        }
    }

    /** बड़े पैसे की चाल, from the menu (whose ← comes back to it) or the evening digest's notification. */
    private fun openBigMoney(fromMenu: Boolean) {
        showMenuSheet {
            BigMoneySheet(this, scan.uiState.value.bigMoney, ::openBigMoneyShare, if (fromMenu) ::openMenu else null).show()
        }
    }

    /** 🎯 संभावना, from the main screen's chip or the evening's notice; a tap on a name opens its share. */
    private fun openSambhavna() {
        showMenuSheet { SambhavnaSheet(this, scan.uiState.value.sambhavna, ::openBigMoneyShare, scan::setSambhavna).show() }
    }

    /**
     * Menu → Footprint और Order Flow: the starred shares and the scan's top 20 (best score first), each opening its page
     * on the Order Flow tab, live from Angel One in market hours; and the CSV views.
     */
    private fun openOrderFlow(fromMenu: Boolean) {
        val state = scan.uiState.value
        val live = FootprintPicks.of(
            state.results.sortedByDescending { it.score } + state.watchExtras,
            state.watchlist,
            { it.symbol },
            { it.market == Market.NSE && it.charted },
        )
        showMenuSheet {
            OrderFlowSheet(
                this,
                orderFlowDataset,
                { orderFlowPicker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel")) },
                if (fromMenu) ::openMenu else null,
                live,
                onPick = { openChart(it, onOrderFlow = true) },
                onAngel = { showMenuSheet { AngelOneSheet(this, ::openMenu).show() } },
            ).show()
        }
    }

    private fun showMenuSheet(open: () -> BottomSheetDialog) {
        menuSheet?.dismiss()
        menuSheet = open()
    }

    private val settingsActions = object : SettingsSheet.Actions {
        override fun keepScreenOnChanged(on: Boolean) {
            ui.root.keepScreenOn = scan.uiState.value.isRunning && on
            renderEmpty(scan.uiState.value)
        }

        override fun skyAnimationChanged(on: Boolean) {
            ui.galaxySky.animate = on
            ui.spaceSky.animate = on
        }

        override fun productIconsChanged(on: Boolean) {
            adapter.productIcons = on
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }

        /** Like [applyTheme]: the scan and its results live on in the view model. */
        override fun glassStyleChanged(style: GlassStyle) {
            settings.glassStyle = style
            recreate()
        }

        /** Like [glassStyleChanged]: the screen is rebuilt with the glass on, or flat and solid. */
        override fun glassEnabledChanged(on: Boolean) {
            settings.glassEnabled = on
            recreate()
        }

        override fun clearWatchlist() = scan.clearWatchlist()

        override fun resetFilters() = scan.setFilters(ScanFilters())

        override fun clearRankHistory() = scan.clearRankHistory()
    }

    private val scanActions = object : ScanSheet.Actions {
        override fun liveChanged(notifying: Boolean) {
            LiveSchedule.sync(this@MainActivity)
            if (notifying) askToNotify(again = true)
            renderHero(scan.uiState.value)
        }

        override fun openNotificationSettings() {
            val open = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            try {
                startActivity(open)
            } catch (error: ActivityNotFoundException) {
                Toast.makeText(this@MainActivity, R.string.about_open_failed, Toast.LENGTH_SHORT).show()
            }
        }

        /** Android's own "let it run in the background?" dialog; App info (battery, autostart) once allowed or without it. */
        override fun openBackgroundSettings(allowed: Boolean) {
            val app = "package:$packageName".toUri()
            val tries = listOfNotNull(
                if (allowed) null else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app),
            )
            for (open in tries) {
                try {
                    startActivity(open)
                    return
                } catch (error: ActivityNotFoundException) {
                    // Some phones leave the dialog out; App info comes next.
                }
            }
            Toast.makeText(this@MainActivity, R.string.about_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /** Saves the theme and rebuilds the screen in it; the scan and its results live on in the view model. */
    /** The theme's colours, on whichever background (and layout) is picked. */
    private fun applyTheme(theme: ThemeChoice) {
        settings.theme = theme
        recreate()
    }

    /** The background and the layout that comes with it; the theme's colours stay. Horizon brings its day or night. */
    private fun applyBackground(background: BackgroundChoice) {
        settings.background = background
        applyLook(settings)
    }

    /** Horizon's दिन या रात: the night mode follows it at once. */
    private fun applyDayNight(dayNight: DayNight) {
        settings.dayNight = dayNight
        applyLook(settings)
    }

    /** The app's font, through the theme: the screen is re-created in it. */
    private fun applyFont(font: AppFont) {
        settings.font = font
        recreate()
    }

    /** The list's layout; the background, its screen and the theme's colours stay. */
    private fun applyLayout(layout: ListLayout) {
        settings.listLayout = layout
        recreate()
    }

    private fun showUpdateCheck(result: UpdateCheck) {
        val message = when (result) {
            UpdateCheck.Found -> getString(R.string.update_found)
            is UpdateCheck.UpToDate -> getString(R.string.update_latest, result.version)
            UpdateCheck.Failed -> getString(R.string.update_check_failed)
            UpdateCheck.Disabled -> getString(R.string.update_check_debug)
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun shareApp() {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.share_app_subject))
            .putExtra(Intent.EXTRA_TEXT, getString(R.string.share_app_text, AppUpdate.DOWNLOAD_LINK))
        try {
            startActivity(Intent.createChooser(send, getString(R.string.share_app_open)))
        } catch (error: ActivityNotFoundException) {
            Toast.makeText(this, R.string.list_share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        /** The one group of a drop-down's choices, so that only one of them is ticked. */
        const val SORT_GROUP = 1

        /** The copy warning was closed in this run of the app ([warnOfCopy]). */
        var copyWarningClosed = false

        /** The crash report's lines shown in its window; all of it is sent or copied. */
        const val CRASH_PREVIEW_LINES = 8

        /** How often, in seconds, the hero's market line is brought up to date when no scan runs. */
        const val MARKET_REFRESH_S = 30

        /** How often the list's live prices are asked for ([pollQuotes]). */
        const val LIVE_LIST_MS = 30_000L

        /** How soon the first live prices are asked for once the kept scan is read after opening. */
        const val LIVE_FIRST_MS = 2_000L

        /** Cards asked for before the list is laid out. */
        const val FIRST_CARDS = 8
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        /** In the app's language ([dateLocale]) where it is used. */
        val DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM HH:mm")

        /** The bento grid's columns. */
        const val BENTO_COLUMNS = 2

        /** The Support scan's reach choices, percent above the floor; null is any distance. */
        val SUPPORT_REACHES = listOf(null, 5.0, 10.0, 20.0)

        /** The Support scan's stat counts floors this close, percent above. */
        const val NEAR_SUPPORT_PCT = 5.0

        /**
         * How long after the kept scan is read a notification's stock may take to reach the list, before the user hears
         * it is not there.
         */
        const val PENDING_GRACE_MS = 2_000L

        /** How long a notification's stock, found on its own, waits for the R/S and learned-setup files. */
        const val BOOKS_WAIT_MS = 3_000L
    }

    /**
     * A copy signed with another key ([CopyCheck]): said each time the app starts, with the way to the real one. The
     * screen can be re-created under the warning (the first start settles the language), which takes the dialog with
     * it, so it comes back until it is closed.
     */
    private fun warnOfCopy() {
        if (copyWarningClosed) return
        copyWarning = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.copy_warning_title)
            .setMessage(R.string.copy_warning_message)
            .setPositiveButton(R.string.copy_warning_get) { _, _ ->
                copyWarningClosed = true
                openReleases()
            }
            .setNegativeButton(R.string.copy_warning_close) { _, _ -> copyWarningClosed = true }
            .setOnCancelListener { copyWarningClosed = true }
            // The login waits for it: a copy's warning says not to log in there.
            .setOnDismissListener { if (copyWarningClosed) requireLogin() }
            .show()
    }

    private fun openReleases() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, AppUpdate.RELEASES_PAGE.toUri()))
        } catch (error: ActivityNotFoundException) {
            Toast.makeText(this, R.string.about_open_failed, Toast.LENGTH_SHORT).show()
        }
    }
}
