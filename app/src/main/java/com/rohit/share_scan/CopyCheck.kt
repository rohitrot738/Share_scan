package com.rohit.share_scan

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build

/**
 * Whether this install is Share Scan as the GitHub releases ship it: signed with the release key ([ReleaseKey]). A copy
 * someone changed and passed on carries another key; the app warns on opening (MainActivity) and in the About sheet.
 */
object CopyCheck {
    enum class Result {
        /** Signed with the release key. */
        OFFICIAL,

        /** Signed with another key: changed, or built by someone else. */
        COPY,

        /** A debug build, signed with the builder's own debug key; nothing to say. */
        DEBUG,
    }

    @Volatile
    private var cached: Result? = null

    fun result(context: Context): Result = cached ?: check(context).also { cached = it }

    private fun check(context: Context): Result {
        if (BuildConfig.DEBUG) return Result.DEBUG
        // A phone that will not say stays quiet rather than call the real app a copy.
        val certificates = runCatching { certificates(context) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return Result.OFFICIAL
        return if (ReleaseKey.isOfficial(certificates)) Result.OFFICIAL else Result.COPY
    }

    /** The certificates Android checked this APK against when it was installed. */
    @Suppress("DEPRECATION")
    private fun certificates(context: Context): List<ByteArray> {
        val packages = context.packageManager
        val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            when {
                signing == null -> null
                signing.hasMultipleSigners() -> signing.apkContentsSigners
                else -> signing.signingCertificateHistory
            }
        } else {
            packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        return signatures.orEmpty().map { it.toByteArray() }
    }
}
