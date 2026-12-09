package com.rohit.share_scan

import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The six-digit login code Angel One asks for, made from the TOTP key the user copied from Angel One's "Enable TOTP"
 * page (RFC 6238: Base32 key, HMAC-SHA1, 30-second steps), the same code an authenticator app would show.
 */
internal object AngelTotp {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private const val STEP_SECONDS = 30L
    private const val DIGITS = 1_000_000

    /** [secret]'s bytes; spaces, dashes, case and "=" padding are ignored. Null when it is not Base32. */
    fun decodeBase32(secret: String): ByteArray? {
        val clean = secret.uppercase().filterNot { it.isWhitespace() || it == '-' || it == '=' }
        if (clean.isEmpty()) return null
        val out = ArrayList<Byte>(clean.length * 5 / 8)
        var buffer = 0L
        var bits = 0
        for (char in clean) {
            val value = ALPHABET.indexOf(char)
            if (value < 0) return null
            buffer = (buffer shl 5) or value.toLong()
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out.add(((buffer shr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    /** The code for [secret] at [epochSeconds], zero-padded to six digits; null when [secret] is not Base32. */
    fun code(secret: String, epochSeconds: Long): String? {
        val key = decodeBase32(secret) ?: return null
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }
        val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(epochSeconds / STEP_SECONDS).array())
        val offset = hash.last().toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        return (binary % DIGITS).toString().padStart(6, '0')
    }
}
