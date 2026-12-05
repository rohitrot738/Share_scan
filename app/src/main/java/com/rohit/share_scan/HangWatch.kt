package com.rohit.share_scan

import android.content.Context
import android.os.Debug
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Notes where the screen's thread is when it stops answering. Android closes an app whose screen does not answer a
 * tap for about ten seconds ("isn't responding"); on some phones its own record of that ([ExitHistory]) comes without
 * the thread's stack, so the place stays unknown. A thread of the app's own asks the screen's thread to answer every
 * few seconds; when it has not answered within [STUCK_MS], the thread's stack and the memory in use are written to
 * [CrashLog.HANG_FILE] (a few looks during one hang), for the next start to add to the report of the hang.
 */
object HangWatch {
    /** How long the screen's thread may go without answering before its place is noted. */
    private const val STUCK_MS = 4_000L

    /** Looks taken during one hang, a few seconds apart, to tell a thread stuck in one place from a busy one. */
    private const val LOOKS = 3

    private val started = AtomicBoolean(false)

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val dir = context.applicationContext.filesDir
        val main = Handler(Looper.getMainLooper())
        thread(name = "HangWatch", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            // Never lets an error of its own end the app: the watch just stops.
            runCatching {
                while (true) {
                    val answered = AtomicBoolean(false)
                    main.post { answered.set(true) }
                    Thread.sleep(STUCK_MS)
                    if (answered.get()) continue
                    runCatching { note(dir, answered) }
                    // Then waits for it to answer before watching again.
                    while (!answered.get()) Thread.sleep(STUCK_MS / 4)
                }
            }
        }
    }

    /** A few looks at the stuck thread while it stays stuck, written as one note. */
    private fun note(dir: File, answered: AtomicBoolean) {
        val since = System.currentTimeMillis() - STUCK_MS
        val looks = mutableListOf<String>()
        repeat(LOOKS) { index ->
            if (index > 0) {
                Thread.sleep(STUCK_MS / 2)
                if (answered.get()) return
            }
            val runtime = Runtime.getRuntime()
            val used = (runtime.totalMemory() - runtime.freeMemory()) / MB
            val max = runtime.maxMemory() / MB
            val native = Debug.getNativeHeapAllocatedSize() / MB
            val stuck = (System.currentTimeMillis() - since) / 1000
            val screen = Looper.getMainLooper().thread
            val frames = screen.stackTrace.map { it.toString() }
            // Waiting for its next message is not stuck: the app was frozen in the background and has just woken.
            if (index == 0 && frames.firstOrNull().orEmpty().contains(IDLE)) return
            // The first look in full; the later ones only their top, to tell one place from many.
            val depth = if (index == 0) CrashLog.HANG_FRAMES else CrashLog.HANG_FRAMES_LATER
            looks += CrashLog.hangLook(stuck, screen.state.name, used, max, native, frames, depth)
            CrashLog.saveHang(dir, since, looks)
        }
    }

    private const val MB = 1024L * 1024L

    /** Where the screen's thread waits when it has nothing to do. */
    private const val IDLE = "MessageQueue.nativePollOnce"
}
