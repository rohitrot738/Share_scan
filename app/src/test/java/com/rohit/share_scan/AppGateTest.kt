package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppGateTest {
    @Test
    fun aNewerReleaseComesBeforeEverythingElse() {
        assertEquals(AppGate.Gate.UPDATE, AppGate.of(updateWaiting = true, loginConfigured = true, signedIn = false))
        assertEquals(AppGate.Gate.UPDATE, AppGate.of(updateWaiting = true, loginConfigured = true, signedIn = true))
        assertEquals(AppGate.Gate.UPDATE, AppGate.of(updateWaiting = true, loginConfigured = false, signedIn = false))
    }

    @Test
    fun signedOutWithLoginSetUpMeansLoginFirst() {
        assertEquals(AppGate.Gate.LOGIN, AppGate.of(updateWaiting = false, loginConfigured = true, signedIn = false))
    }

    @Test
    fun signedInAndUpToDateOpensTheApp() {
        assertEquals(AppGate.Gate.NONE, AppGate.of(updateWaiting = false, loginConfigured = true, signedIn = true))
    }

    @Test
    fun aBuildWithoutLoginNeverAsksForIt() {
        // Debug and CI builds have no Firebase config, so there is no login to ask for.
        assertEquals(AppGate.Gate.NONE, AppGate.of(updateWaiting = false, loginConfigured = false, signedIn = false))
    }

    @Test
    fun theReleaseCheckRunsAgainHalfAnHourLater() {
        val first = 1_000_000L
        assertTrue(AppGate.checkDue(lastCheckAt = null, now = first))
        assertFalse(AppGate.checkDue(lastCheckAt = first, now = first + 29 * 60_000L))
        assertTrue(AppGate.checkDue(lastCheckAt = first, now = first + 30 * 60_000L))
    }
}
