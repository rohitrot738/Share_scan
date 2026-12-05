package com.rohit.share_scan

import org.json.JSONArray

/**
 * The shares with futures and options on NSE, for the Order Block screen's boards. NSE's lot-size file
 * (`fo_mktlots.csv`) lists its indices first, then a row "Derivatives on Individual Securities", then the shares; the
 * symbol is the second column. Free of Android types so it can be unit tested; [FnoRepository] fetches and keeps it.
 */
object FnoList {
    /** Index underlyings, left out even when the file has no row marking where the shares begin. */
    val INDICES = setOf("NIFTY", "BANKNIFTY", "FINNIFTY", "MIDCPNIFTY", "NIFTYNXT50", "NIFTYFPI")

    private const val SHARES_ROW = "Derivatives on Individual Securities"
    private val SYMBOL = Regex("^[A-Z0-9&-]+$")

    /** The shares in a lot-size file, in its order, each once; empty for anything that is not one. */
    fun parse(csv: String): List<String> {
        val rows = csv.lineSequence().map { line -> line.split(',').map { it.trim() } }.filter { it.size > 1 }.toList()
        val marker = rows.indexOfFirst { it[0].startsWith(SHARES_ROW, ignoreCase = true) }
        val body = if (marker >= 0) rows.drop(marker + 1) else rows.drop(1)
        return body.map { it[1] }.filter { SYMBOL.matches(it) && it !in INDICES }.distinct()
    }

    /** The list kept in the app ([FnoRepository.BUNDLED]): a JSON array of symbols; empty if it does not read. */
    fun bundled(json: String): List<String> = runCatching {
        val array = JSONArray(json)
        (0 until array.length()).map { array.getString(it) }
    }.getOrDefault(emptyList())
}
