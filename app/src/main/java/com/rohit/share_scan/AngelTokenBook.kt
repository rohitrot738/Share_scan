package com.rohit.share_scan

import org.json.JSONObject
import java.util.Locale

/**
 * Angel One's token for each NSE cash symbol (SBIN → 3045), which its live feed subscribes by; built weekly from
 * Angel One's scrip master by build_angel_tokens.py. Free of Android types so it can be unit tested.
 */
internal class AngelTokenBook(val updated: String, private val tokens: Map<String, String>) {
    val size: Int get() = tokens.size

    /** [symbol]'s token, whatever its case; null when Angel One lists no NSE cash share by that name. */
    fun token(symbol: String): String? = tokens[symbol.uppercase(Locale.US)]

    companion object {
        val EMPTY = AngelTokenBook("", emptyMap())

        /** The book in [text], or null when it is not one (an error page, no tokens). */
        fun parse(text: String?): AngelTokenBook? {
            val json = runCatching { JSONObject(text ?: return null) }.getOrNull() ?: return null
            val list = json.optJSONObject("tokens") ?: return null
            val tokens = list.keys().asSequence().associate { it.uppercase(Locale.US) to list.optString(it) }.filterValues { it.isNotBlank() }
            if (tokens.isEmpty()) return null
            return AngelTokenBook(json.optString("updated"), tokens)
        }
    }
}
