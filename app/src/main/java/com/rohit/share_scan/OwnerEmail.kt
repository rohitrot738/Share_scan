package com.rohit.share_scan

import java.security.MessageDigest
import java.util.Locale

/**
 * The app maker's email, kept only as a SHA-256 so the public repository never shows it. Owner-only screens (Menu →
 * Angel One live data) ask [matches] with the signed-in account's verified emails.
 */
internal object OwnerEmail {
    const val OWNER_HASH = "0ca6dd797b3382c08d4a0134f33be8955ba36b7e9420e42c83ea241a1922010e"

    fun hash(email: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(email.trim().lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun matches(emails: List<String?>, ownerHash: String = OWNER_HASH): Boolean =
        emails.any { !it.isNullOrBlank() && hash(it) == ownerHash }
}
