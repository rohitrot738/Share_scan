package com.rohit.share_scan

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Angel One's live feed for one NSE or BSE share (SmartAPI WebSocket 2.0, SNAP_QUOTE mode), for as long as [run] is not
 * cancelled. It logs in with the saved keys ([AngelVault.session]), sends "ping" every 10 seconds, and reconnects
 * after a drop (2, 4, 8, 16, then every 30 seconds). Only one feed runs in the app: a newer [run] closes the older
 * one's connection and the older one stops. Market data only; nothing here can place an order.
 */
internal object AngelFeed {
    private const val URL = "wss://smartapisocket.angelone.in/smart-stream"
    private const val PING_MS = 10_000L
    /** Nothing heard for this long (not even "pong") counts as a dropped connection. */
    private const val SILENT_MS = 30_000L
    private const val FIRST_RETRY_MS = 2_000L
    private const val LAST_RETRY_MS = 30_000L

    sealed interface State {
        data object Connecting : State
        data object Live : State

        /**
         * The feed stopped: [code] is "ELSEWHERE" (another share's feed took over), "AUTH" (Angel One refused the
         * feed after a fresh login), "NO_KEYS", Angel One's own error code, with its [message] when it gave one.
         */
        data class Failed(val code: String, val message: String = "") : State
    }

    private sealed interface Event {
        data object Open : Event
        data class Tick(val tick: AngelTick) : Event
        data class Error(val code: String, val message: String) : Event
        data class Closed(val refused: Boolean) : Event
    }

    private enum class End { DROPPED, REFUSED, ERROR }

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .build()
    }

    private val generation = AtomicInteger()
    @Volatile private var current: WebSocket? = null

    /**
     * Streams [instrument]'s snapshots to [onTick] and the connection's state to [onState] until cancelled; both are
     * called in the caller's context (the main thread from a lifecycle scope). Returns after [State.Failed].
     */
    suspend fun run(context: Context, instrument: AngelInstrument, onState: (State) -> Unit, onTick: (AngelTick) -> Unit) {
        val app = context.applicationContext
        val mine = generation.incrementAndGet()
        current?.cancel()
        var retry = FIRST_RETRY_MS
        var refusedOnce = false
        while (true) {
            if (generation.get() != mine) {
                onState(State.Failed("ELSEWHERE"))
                return
            }
            onState(State.Connecting)
            val login = withContext(Dispatchers.IO) { runCatching { AngelVault.session(app, fresh = refusedOnce) } }
            when (val result = login.getOrNull()) {
                null -> Unit // Angel One could not be reached: try again below.
                is AngelLoginResult.Refused -> {
                    onState(State.Failed(result.code, result.message))
                    return
                }
                is AngelLoginResult.Ok -> {
                    var heard = false
                    val end = connect(result.session, instrument, mine, onState) { tick ->
                        heard = true
                        onTick(tick)
                    }
                    when (end.first) {
                        End.ERROR -> {
                            onState(State.Failed(end.second.first, end.second.second))
                            return
                        }
                        End.REFUSED -> {
                            if (refusedOnce) {
                                onState(State.Failed("AUTH"))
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
            if (generation.get() != mine) continue
            delay(retry)
            retry = (retry * 2).coerceAtMost(LAST_RETRY_MS)
        }
    }

    /** One connection, until it drops or is refused; the pair carries Angel One's error code and message. */
    private suspend fun connect(
        session: AngelSession,
        instrument: AngelInstrument,
        mine: Int,
        onState: (State) -> Unit,
        onTick: (AngelTick) -> Unit,
    ): Pair<End, Pair<String, String>> = coroutineScope {
        val events = Channel<Event>(Channel.UNLIMITED)
        val heardAt = AtomicLong(System.currentTimeMillis())
        val request = Request.Builder()
            .url(URL)
            .header("Authorization", "Bearer ${session.jwt}")
            .header("x-api-key", session.apiKey)
            .header("x-client-code", session.clientCode)
            .header("x-feed-token", session.feedToken)
            .build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(AngelPacket.subscribe(instrument.token, instrument.exchange, "sharescan"))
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
                if (code.isNotBlank()) events.trySend(Event.Error(code, json.optString("errorMessage")))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                events.trySend(Event.Closed(refused = false))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                events.trySend(Event.Closed(refused = response?.code == 401 || response?.code == 403))
            }
        })
        if (generation.get() == mine) current = socket else socket.cancel()
        val pinger = launch {
            while (isActive) {
                delay(PING_MS)
                if (System.currentTimeMillis() - heardAt.get() > SILENT_MS) events.trySend(Event.Closed(refused = false))
                socket.send("ping")
            }
        }
        try {
            for (event in events) {
                when (event) {
                    Event.Open -> onState(State.Live)
                    is Event.Tick -> if (event.tick.token == instrument.token && event.tick.exchange == instrument.exchange) onTick(event.tick)
                    is Event.Error -> return@coroutineScope End.ERROR to (event.code to event.message)
                    is Event.Closed -> return@coroutineScope (if (event.refused) End.REFUSED else End.DROPPED) to ("" to "")
                }
            }
            End.DROPPED to ("" to "")
        } finally {
            pinger.cancel()
            socket.close(1000, null)
            if (current === socket) current = null
        }
    }
}
