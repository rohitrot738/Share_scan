package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.pow

/**
 * Horizon's colours: its night ones in values/, every day one in values-notnight/ (only Horizon by day reads that
 * folder, since the Milky Way and Space Glass force night). Text reads at 4.5:1 on every surface and gains, losses and
 * warnings stand out at 3:1, by day and by night; the accent is Share Scan's own violet. Read from the resource files.
 */
class HorizonPaletteTest {
    private val res = listOf("src/main/res", "app/src/main/res").map(::File).first { it.exists() }

    private fun elements(folder: String, tag: String): List<Element> =
        (res.resolve(folder).listFiles { f -> f.extension == "xml" } ?: emptyArray()).sorted().flatMap { file ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName(tag)
            (0 until nodes.length).map { nodes.item(it) as Element }
        }

    private fun colours(folder: String): Map<String, String> =
        elements(folder, "color").associate { it.getAttribute("name") to it.textContent.trim() }

    private val night = colours("values")
    private val day = night + colours("values-notnight")

    /** A colour by name in [palette], following @color/ links, as 0xRRGGBB. */
    private fun rgb(palette: Map<String, String>, name: String): Int {
        var value = palette[name] ?: error("no colour $name")
        while (value.startsWith("@color/")) value = palette[value.removePrefix("@color/")] ?: error("no colour $value")
        val hex = value.removePrefix("#")
        assertTrue("$name is opaque ($value)", hex.length == 6 || hex.startsWith("FF", ignoreCase = true))
        return hex.takeLast(6).toInt(16)
    }

    private fun luminance(rgb: Int): Double {
        fun channel(c: Int): Double = (c / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * channel(rgb shr 16 and 0xFF) + 0.7152 * channel(rgb shr 8 and 0xFF) + 0.0722 * channel(rgb and 0xFF)
    }

    private fun contrast(a: Int, b: Int): Double {
        val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    private fun assertContrast(palette: Map<String, String>, label: String, fronts: List<String>, backs: List<String>, least: Double) {
        for (front in fronts) for (back in backs) {
            val ratio = contrast(rgb(palette, front), rgb(palette, back))
            assertTrue("$label: $front on $back is %.2f:1, needs $least".format(ratio), ratio >= least)
        }
    }

    private val texts = listOf("horizon_text", "horizon_text_soft")
    private val surfaces = listOf("horizon_bg", "horizon_surface", "horizon_surface_low", "horizon_surface_high")

    @Test
    fun dayTextMeetsContrastOnEverySurface() = assertContrast(day, "day", texts, surfaces, 4.5)

    @Test
    fun nightTextMeetsContrastOnEverySurface() = assertContrast(night, "night", texts, surfaces, 4.5)

    @Test
    fun bullBearAndWarnStandOutByDayAndNight() {
        val marks = listOf("bull", "bear", "warn", "horizon_accent")
        assertContrast(day, "day", marks, listOf("horizon_bg", "horizon_surface"), 3.0)
        assertContrast(night, "night", marks, listOf("horizon_bg", "horizon_surface"), 3.0)
        // The terminal screens (बाज़ार, Order Block) by day.
        assertContrast(day, "terminal day", listOf("terminal_text", "terminal_muted"), listOf("terminal_bg", "terminal_card"), 4.5)
        assertContrast(day, "terminal day", listOf("terminal_bull", "terminal_bear", "terminal_teal", "terminal_amber"), listOf("terminal_bg", "terminal_card"), 3.0)
    }

    @Test
    fun theAccentIsShareScansVioletNotAnotherAppsColour() {
        assertEquals(0x5B3FD0, rgb(day, "horizon_accent"))
        assertEquals(0xA78BFA, rgb(night, "horizon_accent"))
    }

    @Test
    fun dayFolderOnlyOverridesColoursThatExist() {
        val dayOnly = colours("values-notnight").keys
        assertTrue("values-notnight has Horizon's day colours", "horizon_text" in dayOnly && "bull" in dayOnly)
        for (name in dayOnly) assertTrue("$name by day has a night colour in values/", name in night)
    }

    @Test
    fun horizonThemeIsDayNightAndTheOthersStayDark() {
        val styles = elements("values", "style").associateBy { it.getAttribute("name") }
        assertEquals("Theme.Material3.DayNight.NoActionBar", styles["Base.Theme.ShareScan.Horizon"]?.getAttribute("parent"))
        assertEquals("Theme.Material3.Dark.NoActionBar", styles["Base.Theme.ShareScan"]?.getAttribute("parent"))
        val horizon = styles["Theme.ShareScan.Horizon"]
        assertEquals("Base.Theme.ShareScan.Horizon", horizon?.getAttribute("parent"))
    }
}
