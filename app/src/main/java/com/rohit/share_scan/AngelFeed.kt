package com.rohit.share_scan

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The app's one connection to Angel One's live feed (SmartAPI WebSocket 2.0), shared by every screen: each asks for
 * the shares it shows with [watch] and closes the handle when it leaves the screen. The connection runs while any
 * watch is open and the market is open (a watch opened while it is shut waits for the open), closes at 15:30 and 10
 * seconds after the last watch closes, and subscribes each share in the highest mode asked ([AngelSubscriptions]). It logs in with the
 * saved keys ([AngelVault.session]), sends "ping" every 10 seconds, reconnects after a drop (2, 4, 8, 16, then every
 * 30 seconds) and subscribes everything again. Call [watch] and close handles on the main thread; listeners hear
 * there too. Market data only; nothing here can place an order.
 */
internal object AngelFeed {
    private const val URL = "wss://smartapisocket.angelone.in/smart-stream"
    private const val PING_MS = 10_000L
    /** Nothing heard for this long (not even "pong") counts as a dropped connection. */
    private const val SILENT_MS = 30_000L
    private const val FIRST_RETRY_MS = 2_000L
    private const val LAST_RETRY_MS = 30_000L
    /** How long the connection waits for a new watch after the last one closes (a sheet closing, another opening). */
    private const val LINGER_MS = 10_000L
    /** How often a connection waiting for the market to open looks at the clock. */
    private const val CLOSED_CHECK_MS = 60_000L
    /** Tokens per subscribe message. */
    private const val PER_MESSAGE = 100
    private const val CORRELATION = "sharescan"

    sealed interface State {
        data object Connecting : State
        data object Live : State

        /**
         * The feed stopped: [code] is "AUTH" (Angel One refused the feed after a fresh login), "NO_KEYS", or Angel One's
         * own login error code, with its [message] when it gave one. A new watch tries again.
         */
        data class Failed(val code: String, val message: String = "") : State
    }

    /** What a watch hears, on the main thread; a new watch hears the state at once and its shares' latest ticks. */
    interface Listener {
        fun onState(state: State) {}

        /** The market is shut: no connection runs until it opens. */
        fun onClosed() {}

        /** A snapshot of one of this watch's shares. */
        fun onTick(tick: AngelTick) {}
    }

    /** An open [watch]; [close] it when its screen leaves (closing twice does nothing). */
    class Handle internal constructor(private val entry: Any) {
        fun close() = release(entry)
    }

    private class Entry(val watch: AngelSubscriptions.Watch, val listener: Listener?)

    private sealed interface Event {
        data object Open : Event
        data class Tick(val tick: AngelTick) : Event
        data class Closed(val refused: Boolean) : Event
    }

    private enum class End { DROPPED, REFUSED }

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Main thread only, except [ticks] and [live], which other threads may read.
    private val entries = LinkedHashSet<Entry>()
    private val ticks = ConcurrentHashMap<AngelInstrument, AngelTick>()
    private var subscribed: Map<AngelInstrument, Int> = emptyMap()
    /** The connection once Angel One has opened it; what [sync] sends on. */
    private var socket: WebSocket? = null
    private var state: State? = null
    private var closed = false
    @Volatile private var live = false
    private var runner: Job? = null
    private var linger: Job? = null

    /**
     * Opens a watch of [instruments] in [mode] ([AngelPacket.QUOTE] for prices, [AngelPacket.SNAP_QUOTE] for the
     * book too), starting the connection when none runs. Call only when Angel One keys are saved.
     */
    fun watch(context: Context, instruments: Set<AngelInstrument>, mode: Int, listener: Listener? = null): Handle {
        val app = context.applicationContext
        val entry = Entry(AngelSubscriptions.Watch(instruments, mode), listener)
        entries += entry
        linger?.cancel()
        linger = null
        sync()
        if (runner?.isActive == true) {
            if (listener != null) {
                if (closed) listener.onClosed() else state?.let(listener::onState)
                instruments.forEach { instrument -> ticks[instrument]?.let(listener::onTick) }
            }
        } else {
            runner = scope.launch { run(app) }
        }
        return Handle(entry)
    }

    /** [instrument]'s latest snapshot from the connection open now; null when none came or none is open. Any thread. */
    fun latest(instrument: AngelInstrument): AngelTick? = ticks[instrument]

    /** Angel One's connection is open and subscribed. Any thread. */
    val isLive: Boolean get() = live

    private fun release(handle: Any) {
        val entry = handle as? Entry ?: return
        if (!entries.remove(entry)) return
        sync()
        if (entries.isEmpty()) {
            linger?.cancel()
            linger = scope.launch {
                delay(LINGER_MS)
                if (entries.isEmpty()) {
                    runner?.cancel()
                    runner = null
                    state = null
                    closed = false
                }
            }
        }
    }

    /** Sends the subscription changes the open watches call for, when a connection is open. */
    private fun sync() {
        val open = socket ?: return
        val wanted = AngelSubscriptions.merge(entries.map { it.watch })
        val change = AngelSubscriptions.diff(subscribed, wanted)
        change.unsubscribe.forEach { (mode, shares) ->
            shares.chunked(PER_MESSAGE).forEach { open.send(AngelPacket.unsubscribe(it, mode, CORRELATION)) }
            shares.filter { it !in wanted }.forEach { ticks.remove(it) }
        }
        change.subscribe.forEach { (mode, shares) ->
            shares.chunked(PER_MESSAGE).forEach { open.send(AngelPacket.subscribe(it, mode, CORRELATION)) }
        }
        subscribed = wanted
    }

    /** Tells every watch [news], unless it is what they last heard. */
    private fun publish(news: State) {
        if (state == news && !closed) return
        state = news
        closed = false
        live = news == State.Live
        entries.toList().forEach { it.listener?.onState(news) }
    }

    private fun publishClosed() {
        state = null
        closed = true
        live = false
        entries.toList().forEach { it.listener?.onClosed() }
    }

    private fun deliver(tick: AngelTick) {
        val instrument = AngelInstrument(tick.exchange, tick.token)
        if (instrument !in subscribed) return
        ticks[instrument] = tick
        entries.toList().forEach { entry ->
            if (entry.listener != null && instrument in entry.watch.instruments) entry.listener.onTick(tick)
        }
    }

    /** Connects and reconnects (and waits out the market's shut hours) until cancelled or the login is refused. */
    private suspend fun run(app: Context) {
        var retry = FIRST_RETRY_MS
        var refusedOnce = false
        while (true) {
            val now = MarketClock.now()
            val phase = MarketClock.phase(now)
            if (phase != MarketClock.Phase.OPEN) {
                // Shut: nothing runs, the clock is looked at now and then (a screen left open overnight); at the open
                // it connects. The watches' closing ends this.
                if (!closed) publishClosed()
                val untilOpen = if (phase == MarketClock.Phase.BEFORE_OPEN) {
                    Duration.between(now, now.with(MarketClock.OPEN)).toMillis() + 1_000L
                } else {
                    CLOSED_CHECK_MS
                }
                delay(untilOpen.coerceAtMost(CLOSED_CHECK_MS))
                continue
            }
            publish(State.Connecting)
            val login = withContext(Dispatchers.IO) { runCatching { AngelVault.session(app, fresh = refusedOnce) } }
            when (val result = login.getOrNull()) {
                null -> Unit // Angel One could not be reached: try again below.
                is AngelLoginResult.Refused -> {
                    publish(State.Failed(result.code, result.message))
                    return
                }
                is AngelLoginResult.Ok -> {
                    var heard = false
                    val untilClose = Duration.between(MarketClock.now(), now.with(MarketClock.CLOSE)).toMillis()
                    // At 15:30 the loop finds the market shut.
                    val end = withTimeoutOrNull(untilClose.coerceAtLeast(0L)) { connect(result.session) { heard = true } } ?: continue
                    when (end) {
                        End.REFUSED -> {
                            if (refusedOnce) {
                                publish(State.Failed("AUTH"))
                                return
                            }
                            refusedOnce = true
                            continue
                        }
                        End.DROPPED -> {
                            refusedOnce = false
                            if (heard) retry = FIRST_RETRY_MS
                        }
                    }
                }
            }
            publish(State.Connecting)
            delay(retry)
            retry = (retry * 2).coerceAtMost(LAST_RETRY_MS)
        }
    }

    /**
     * One connection, until it drops or is refused. An error message from Angel One answers one request (a share it
     * would not subscribe), so it is passed over and the others go on.
     */
    private suspend fun connect(session: AngelSession, onHeard: () -> Unit): End = coroutineScope {
        val events = Channel<Event>(Channel.UNLIMITED)
        val heardAt = AtomicLong(System.currentTimeMillis())
        val request = Request.Builder()
            .url(URL)
            .header("Authorization", "Bearer ${session.jwt}")
            .header("x-api-key", session.apiKey)
            .header("x-client-code", session.clientCode)
            .header("x-feed-token", session.feedToken)
            .build()
        val opened = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                events.trySend(Event.Open)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                heardAt.set(System.currentTimeMillis())
                AngelPacket.parse(bytes.toByteArray())?.let { events.trySend(Event.Tick(it)) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                heardAt.set(System.currentTimeMillis())
                if (text == "pong") return
                val json = runCatching { JSONObject(text) }.getOrNull() ?: return
                val code = json.optString("errorCode")
                if (code.isNotBlank()) android.util.Log.w("AngelFeed", "Angel One: $code ${json.optString("errorMessage")}")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                events.trySend(Event.Closed(refused = false))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                events.trySend(Event.Closed(refused = response?.code == 401 || response?.code == 403))
            }
        })
        val pinger = launch {
            while (isActive) {
                delay(PING_MS)
                if (System.currentTimeMillis() - heardAt.get() > SILENT_MS) events.trySend(Event.Closed(refused = false))
                opened.send("ping")
            }
        }
        try {
            for (event in events) {
                when (event) {
                    Event.Open -> {
                        socket = opened
                        subscribed = emptyMap()
                        sync()
                        publish(State.Live)
                    }
                    is Event.Tick -> {
                        onHeard()
                        deliver(event.tick)
                    }
                    is Event.Closed -> return@coroutineScope if (event.refused) End.REFUSED else End.DROPPED
                }
            }
            End.DROPPED
        } finally {
            pinger.cancel()
            opened.close(1000, null)
            if (socket === opened) socket = null
            subscribed = emptyMap()
            ticks.clear()
            live = false
        }
    }
}
