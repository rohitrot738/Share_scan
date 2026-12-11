package com.rohit.share_scan

import java.security.MessageDigest

/**
 * Tells Share Scan as released on GitHub from a copy someone took apart, changed and signed again with their own key.
 * Android keeps the signing certificates of every install ([CopyCheck] reads them); only the holder of the release key
 * can produce an APK whose certificates include this one, so a match means the app is the one the releases ship.
 */
object ReleaseKey {
    /** SHA-256 of the certificate every release since v1.2.101 is signed with (`apksigner verify --print-certs`). */
    const val CERT_SHA256 = "1dd1bcac97fa4aa2a04a0a338f790216bb9f3b9f9c03b682cddb4593604fcf9f"

    /**
     * True when the release certificate is among [certificates]: the signers Android reports, or the history of a key
     * rotated from it, which lists it first.
     */
    fun isOfficial(certificates: List<ByteArray>): Boolean = certificates.any { sha256(it) == CERT_SHA256 }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
