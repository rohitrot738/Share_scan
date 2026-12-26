package com.rohit.share_scan

/**
 * Tells a dead internet line (or a server that is down) from a request that failed on its own, for all the threads of
 * one scan. After [strikes] failures in a row with no answer between them the line is taken as down, and the scan
 * waits and asks the same shares again instead of running through the rest of the list getting nothing. Down for
 * [giveUpMs] since the first of those failures it is [lost], and the scan ends there with what it has.
 */
internal class LineWatch(
    private val strikes: Int = 8,
    private val giveUpMs: Long = 60_000L,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var misses = 0
    private var downSince = 0L
    private var gaveUp = false

    /** The server answered, whatever it said. */
    @Synchronized
    fun answered() {
        misses = 0
    }

    /** A request got no answer; true when that makes the line down, false when it may be this request's own trouble. */
    @Synchronized
    fun missed(): Boolean {
        if (misses == 0) downSince = now()
        misses++
        return misses >= strikes
    }

    /** Given up on. It stays so: a scan that began to skip shares must not go on as if it had asked them all. */
    val lost: Boolean
        @Synchronized get() {
            if (misses >= strikes && now() - downSince >= giveUpMs) gaveUp = true
            return gaveUp
        }
}
