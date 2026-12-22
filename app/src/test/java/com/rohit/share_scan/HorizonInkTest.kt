package com.rohit.share_scan

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The lines, rims and glows the app draws in code take the theme's ink (FlatStyle's `scanInk()`): white in the dark looks,
 * as before, and Horizon's text colour by day, where white would vanish on white. White stays only on a coloured fill
 * (text on a strong cell) or where Horizon never draws it (a fallback, the glass's own bead and gloss), and such a line
 * says so. Read from the sources.
 */
class HorizonInkTest {
    private val code = listOf("src/main/java", "app/src/main/java").map(::File).first { it.exists() }.resolve("com/rohit/share_scan")
    private val drawn = listOf(
        "FlatStyle.kt", "GlassRangeSlider.kt", "GlassMeter.kt", "StockAdapter.kt", "FilterSheet.kt", "MainActivity.kt",
        "MarketLinesView.kt", "MarketStripView.kt", "OrderBlockChartView.kt", "StrengthBarView.kt", "FootprintCanvasView.kt",
    )
    private val white = Regex("""Color\.WHITE|0x[0-9A-Fa-f]{2}FFFFFF\b""")

    @Test
    fun noWhiteLinesLeftInTheDrawnViews() {
        val left = drawn.flatMap { name ->
            code.resolve(name).readLines().mapIndexedNotNull { i, line ->
                "$name:${i + 1}: ${line.trim()}".takeIf { white.containsMatchIn(line) && !line.contains("// on a coloured fill") && !line.contains("// stays white:") }
            }
        }
        assertTrue("white drawn over a surface:\n" + left.joinToString("\n"), left.isEmpty())
    }

    /** The scan board's title, percentage and counts are white in the layout, made for the dark looks: on Horizon's
     *  white day card they vanished (shots run 6). The flat panel gives them the ink, and the soft lines the muted ink. */
    @Test
    fun theScanBoardsWhiteTextsTakeTheInk() {
        val panel = code.resolve("MainActivity.kt").readText().substringAfter("private fun styleScanPanel()").substringBefore("\n    }\n")
        val coloured = panel.lines().filter { it.contains("setTextColor") }.joinToString("\n")
        val missing = listOf(
            "statusTitle", "ringPercent", "statScannedValue", "statTopValue", "statSpikesValue", "statScannedLabel", "statTopLabel", "statSpikesLabel",
        ).filterNot { coloured.contains("ui.$it,") || coloured.contains("ui.$it)") }
        assertTrue("left white on the flat scan board: $missing", missing.isEmpty())
        val main = code.resolve("MainActivity.kt").readText()
        assertTrue("the board's market line stays the dark looks' pale lavender on Horizon", main.contains("R.color.bull) else if (settings.background.plain) flatMuted() else"))
    }

    @Test
    fun wearsFlatCoversHorizon() {
        assertTrue(code.resolve("FlatStyle.kt").readText().contains("background.compact || background.plain"))
    }
}
