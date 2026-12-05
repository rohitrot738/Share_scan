package com.rohit.share_scan

import org.json.JSONObject
import java.util.Locale

/**
 * The बाज़ार screen's sector names for the F&O shares, short and in capitals as a trader says them ("BANK",
 * "PSU BANK", "PHARMA", "CAP GOODS"): a share in one of NSE's sectoral indices takes that index's name, from the
 * shipped [ASSET] (built by build_fno_sectors.py); any other share a short name of its NSE industry ([SHORT]). Free of
 * Android types so it can be unit tested.
 */
object FnoSectors {
    /** The shipped file: `{"v":1,"updated":"yyyy-mm-dd","sectors":{"SBIN":"PSU BANK",…}}`. */
    const val ASSET = "fno-sectors.json"

    const val OTHER = "OTHER"

    /** NSE's industries ([SectorBook]) by their short names. */
    val SHORT: Map<String, String> = mapOf(
        "Automobile and Auto Components" to "AUTO",
        "Capital Goods" to "CAP GOODS",
        "Chemicals" to "CHEMICALS",
        "Construction" to "INFRA",
        "Construction Materials" to "CEMENT",
        "Consumer Durables" to "CONSUMER",
        "Consumer Services" to "RETAIL",
        "Diversified" to "DIVERSIFIED",
        "Fast Moving Consumer Goods" to "FMCG",
        "Financial Services" to "FINANCE",
        "Forest Materials" to "PAPER",
        "Healthcare" to "HEALTHCARE",
        "Information Technology" to "IT",
        "Media Entertainment & Publication" to "MEDIA",
        "Metals & Mining" to "METAL",
        "Oil Gas & Consumable Fuels" to "OIL & GAS",
        "Power" to "POWER",
        "Realty" to "REALTY",
        "Services" to "SERVICES",
        "Telecommunication" to "TELECOM",
        "Textiles" to "TEXTILES",
        "Utilities" to "UTILITIES",
    )

    /** The shipped file's names by symbol; empty when it cannot be read. */
    fun parse(json: String): Map<String, String> {
        val sectors = runCatching { JSONObject(json).optJSONObject("sectors") }.getOrNull() ?: return emptyMap()
        return sectors.keys().asSequence().mapNotNull { symbol ->
            sectors.optString(symbol).trim().ifEmpty { null }?.let { symbol to it }
        }.toMap()
    }

    /** [symbol]'s sector name: its index's ([fine]) first, else its [industry]'s short name, else [OTHER]. */
    fun label(symbol: String, industry: String, fine: Map<String, String>): String {
        fine[symbol]?.let { return it }
        val name = industry.trim()
        if (name.isEmpty() || name == SectorBook.OTHER) return OTHER
        return SHORT[name] ?: name.uppercase(Locale.ENGLISH)
    }
}
