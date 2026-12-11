package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReleaseKeyTest {
    /** The certificate of ShareScan.apk v1.2.101 and v1.2.167, taken from their APK signing blocks. */
    private val release = File("src/test/resources/release-cert.der").readBytes()

    @Test
    fun theReleaseCertificateIsTheOneTheAppKnows() {
        assertEquals(ReleaseKey.CERT_SHA256, ReleaseKey.sha256(release))
        assertTrue(ReleaseKey.isOfficial(listOf(release)))
    }

    @Test
    fun aCopySignedWithAnotherKeyIsNot() {
        val other = release.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertFalse(ReleaseKey.isOfficial(listOf(other)))
        assertFalse(ReleaseKey.isOfficial(emptyList()))
    }

    @Test
    fun aLaterKeyThatProvesItCameFromTheReleaseKeyStillCounts() {
        // Android lists a rotated key's history oldest first; only the holder of the release key can add to it.
        val later = release.copyOf().also { it[0] = (it[0] + 1).toByte() }
        assertTrue(ReleaseKey.isOfficial(listOf(release, later)))
    }
}
