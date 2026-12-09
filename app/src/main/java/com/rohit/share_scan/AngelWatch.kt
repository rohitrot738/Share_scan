package com.rohit.share_scan

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/**
 * Angel One's live feed for the one share a sheet shows (the detail sheet, the Order Block chart sheet): a single
 * connection ([AngelFeed]) while the app is on the screen and the market open. It closes at 15:30, when the phone is
 * locked (and opens again when it is unlocked in market hours), and when the returned job is cancelled, which the
 * sheet does on closing. Market data only.
 */
internal object AngelWatch {
    /** What the sheet hears, on the main thread. */
    interface Listener {
        /** Angel One's list has no such share, so nothing is fetched. */
        fun onNoToken()

        /** The market is shut: no feed runs until the screen starts again in market hours. */
        fun onClosed()

        fun onState(state: AngelFeed.State)

        fun onTick(tick: AngelTick)
    }

    /** Starts watching [stock]; null, with nothing started, when no Angel One keys are saved on this phone. */
    fun start(activity: AppCompatActivity, stock: ScanResult, listener: Listener): Job? {
        if (!AngelVault.isSaved(activity)) return null
        val app = activity.applicationContext
        return activity.lifecycleScope.launch {
            val instrument = withContext(Dispatchers.IO) {
                runCatching { AngelTokens.book(app).instrument(stock.market == Market.BSE, stock.symbol, stock.bseCode) }.getOrNull()
            }
            launch(Dispatchers.IO) { runCatching { AngelTokens.refreshIfStale(app) } }
            if (instrument == null) {
                listener.onNoToken()
                return@launch
            }
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val now = MarketClock.now()
                if (!MarketClock.isOpen(now)) {
                    listener.onClosed()
                    return@repeatOnLifecycle
                }
                val untilClose = Duration.between(now, now.with(MarketClock.CLOSE)).toMillis()
                withTimeoutOrNull(untilClose) {
                    AngelFeed.run(app, instrument, listener::onState, listener::onTick)
                }
                if (!MarketClock.isOpen(MarketClock.now())) listener.onClosed()
            }
        }
    }
}

/** What to tell the user when Angel One's feed stopped with [state]. */
internal fun angelFailure(context: android.content.Context, state: AngelFeed.State.Failed): String = when (state.code) {
    "AUTH" -> context.getString(R.string.angel_failed_auth)
    "ELSEWHERE" -> context.getString(R.string.angel_failed_elsewhere)
    "NO_KEYS" -> context.getString(R.string.angel_failed_keys)
    else -> context.getString(R.string.angel_failed, state.message.ifBlank { state.code })
}

/**
 * Shows [AngelWatch]'s news on a sheet's [BidAskView] for [symbol]: a line while there is no book (closed, connecting,
 * not in the list, a failure in [warn]), then the book from each snapshot. A reconnect keeps the last book, its mark
 * dimmed. [also] hears the same news, for anything else the sheet draws from the feed.
 */
internal class BidAskShown(
    private val view: BidAskView,
    private val symbol: String,
    @androidx.annotation.ColorInt private val muted: Int,
    @androidx.annotation.ColorInt private val warn: Int,
    private val also: AngelWatch.Listener? = null,
) : AngelWatch.Listener {
    private val context = view.context
    private var last: MarketDepth? = null
    private var live = false

    /** Before the feed's first news: market closed, or connecting. */
    fun begin() {
        if (MarketClock.isOpen(MarketClock.now())) {
            view.showMessage(context.getString(R.string.angel_connecting), muted)
        } else {
            view.showMessage(context.getString(R.string.bidask_closed), muted)
        }
    }

    /** No Angel One keys on this phone. */
    fun noKeys() = view.showMessage(context.getString(R.string.bidask_hint), muted)

    override fun onNoToken() {
        view.showMessage(context.getString(R.string.bidask_no_token, symbol), muted)
        also?.onNoToken()
    }

    override fun onClosed() {
        live = false
        last = null
        view.showMessage(context.getString(R.string.bidask_closed), muted)
        also?.onClosed()
    }

    override fun onState(state: AngelFeed.State) {
        when (state) {
            AngelFeed.State.Connecting -> {
                live = false
                val book = last
                if (book != null) view.showBook(book, live = false) else view.showMessage(context.getString(R.string.angel_connecting), muted)
            }
            AngelFeed.State.Live -> {
                live = true
                view.showBook(last, live = true)
            }
            is AngelFeed.State.Failed -> {
                live = false
                view.showMessage(angelFailure(context, state), warn)
            }
        }
        also?.onState(state)
    }

    override fun onTick(tick: AngelTick) {
        tick.depth?.let {
            last = it
            view.showBook(it, live)
        }
        also?.onTick(tick)
    }
}
