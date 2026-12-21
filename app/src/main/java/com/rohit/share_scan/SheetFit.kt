package com.rohit.share_scan

/**
 * When a share's detail sheet ([StockDetailSheet]) scrolls as a whole: its header, score and tabs stay put above the
 * tab's page and its note and app buttons below, together about 390 dp. A sheet shorter than [SHORT_DP] (a phone on
 * its side, as बाज़ार always is) would leave the page between them no room, so there everything scrolls as one.
 */
object SheetFit {
    const val SHORT_DP = 520f

    fun scrollsWhole(sheetHeightDp: Float): Boolean = sheetHeightDp < SHORT_DP
}
