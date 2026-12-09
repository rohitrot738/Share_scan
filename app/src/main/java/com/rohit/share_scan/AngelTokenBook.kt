package com.rohit.share_scan

import org.json.JSONObject
import java.util.Locale

/** What Angel One's live feed subscribes a share by: its market ([AngelPacket.NSE_CM] or [AngelPacket.BSE_CM]) and token. */
internal data class AngelInstrument(val exchange: Int, val token: String)

/**
 * Angel One's token for each NSE cash symbol (SBIN → 3045) and each BSE cash symbol (RELIANCE → 500325), which its live
 * feed subscribes by; built weekly from Angel One's scrip master by build_angel_tokens.py. Free of Android types so it
 * can be unit tested.
 */
internal class AngelTokenBook(val updated: String, private val tokens: Map<String, String>, private val bse: Map<String, String> = emptyMap()) {
    val size: Int get() = tokens.size

    private val bseTokens: Set<String> by lazy { bse.values.toSet() }

    /** [symbol]'s token, whatever its case; null when Angel One lists no NSE cash share by that name. */
    fun token(symbol: String): String? = tokens[symbol.uppercase(Locale.US)]

    /**
     * The share to subscribe: an NSE share by [symbol]; a BSE share ([bse]) by its scrip [code] when Angel One lists
     * that code as a token, else by [symbol]. Null when the list has neither.
     */
    fun instrument(bse: Boolean, symbol: String, code: String = ""): AngelInstrument? {
        if (!bse) return token(symbol)?.let { AngelInstrument(AngelPacket.NSE_CM, it) }
        val token = code.trim().takeIf { it.isNotEmpty() && it in bseTokens } ?: this.bse[symbol.uppercase(Locale.US)]
        return token?.let { AngelInstrument(AngelPacket.BSE_CM, it) }
    }

    companion object {
        val EMPTY = AngelTokenBook("", emptyMap())

        /** The book in [text], or null when it is not one (an error page, no NSE tokens); the BSE list may be missing. */
        fun parse(text: String?): AngelTokenBook? {
            val json = runCatching { JSONObject(text ?: return null) }.getOrNull() ?: return null
            val tokens = map(json.optJSONObject("tokens") ?: return null)
            if (tokens.isEmpty()) return null
            return AngelTokenBook(json.optString("updated"), tokens, json.optJSONObject("bse")?.let(::map).orEmpty())
        }

        private fun map(list: JSONObject): Map<String, String> =
            list.keys().asSequence().associate { it.uppercase(Locale.US) to list.optString(it).trim() }.filterValues { it.isNotBlank() }
    }
}
