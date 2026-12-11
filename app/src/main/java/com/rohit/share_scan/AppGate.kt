package com.rohit.share_scan

/**
 * What stands between the user and the app (MainActivity): first a newer release, which has to be installed, then a
 * login. A build without a Firebase config (debug, CI) has no login to ask for, and a release check that could not run
 * (offline, GitHub down) finds nothing, so it blocks nothing.
 */
object AppGate {
    enum class Gate { NONE, UPDATE, LOGIN }

    /** How long an open app waits before it looks for a newer release again on coming back to the screen. */
    const val RECHECK_MS = 30 * 60 * 1000L

    fun of(updateWaiting: Boolean, loginConfigured: Boolean, signedIn: Boolean): Gate = when {
        updateWaiting -> Gate.UPDATE
        loginConfigured && !signedIn -> Gate.LOGIN
        else -> Gate.NONE
    }

    /** Whether the release check is due: never run yet, or [RECHECK_MS] since the last one began. */
    fun checkDue(lastCheckAt: Long?, now: Long): Boolean = lastCheckAt == null || now - lastCheckAt >= RECHECK_MS
}
