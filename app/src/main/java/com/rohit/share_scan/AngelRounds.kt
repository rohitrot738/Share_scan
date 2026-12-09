package com.rohit.share_scan

import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * बाज़ार's and the Order Block boards' watch of every F&O share on Angel One's feed ([AngelFeed], QUOTE mode) while the
 * screen is started, and the wait between their rounds: [ANGEL_MS] while Angel One gives the prices, else [YAHOO_MS]
 * as before, cut short by Angel One's first price. Without keys nothing is watched and the wait is always [YAHOO_MS].
 * Main thread.
 */
internal class AngelRounds(private val activity: AppCompatActivity, private val feed: OrderBlockFeed) {
    private var handle: AngelFeed.Handle? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Opens the watch when Angel One keys are saved and the feed has shares; does nothing when one is open. */
    suspend fun open() {
        if (handle != null || !AngelVault.isSaved(activity)) return
        val shares = feed.angelShares()
        if (shares.isEmpty() || handle != null) return
        handle = AngelFeed.watch(activity, shares, AngelPacket.QUOTE, object : AngelFeed.Listener {
            override fun onTick(tick: AngelTick) {
                wake.trySend(Unit)
            }
        })
    }

    /** Closes the watch; the screen stopped. */
    fun close() {
        handle?.close()
        handle = null
    }

    /** The wait after a round whose prices came from Angel One ([angel]) or not, for the LIVE bar's fill. */
    fun waitMs(angel: Boolean): Long = if (angel) ANGEL_MS else YAHOO_MS

    /** Waits for the next round; a wait after a round without Angel One's prices ends at its first price. */
    suspend fun pause(angel: Boolean) {
        if (angel || handle == null) {
            delay(waitMs(angel))
            return
        }
        while (wake.tryReceive().isSuccess) Unit
        if (withTimeoutOrNull(YAHOO_MS) { wake.receive() } != null) delay(SETTLE_MS)
    }

    companion object {
        /** A round every 5 seconds while Angel One gives the prices. */
        const val ANGEL_MS = 5_000L

        /** A round a minute from Yahoo, as without keys. */
        const val YAHOO_MS = 60_000L

        /** After Angel One's first price, a moment for the other shares' first prices. */
        private const val SETTLE_MS = 1_000L
    }
}
