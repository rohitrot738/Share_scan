package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Horizon's home: the Nifty line from the scan's own Nifty series, and home_horizon.xml held to the look's few sizes
 * and gaps, its pieces in place and its tools drawn as icons, with no emoji.
 */
class HorizonHomeTest {
    private val res = listOf("src/main/res", "app/src/main/res").map(::File).first { it.exists() }
    private val android = "http://schemas.android.com/apk/res/android"
    private val app = "http://schemas.android.com/apk/res-auto"

    private fun elements(): List<Element> {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(res.resolve("layout/home_horizon.xml"))
        val nodes = doc.getElementsByTagName("*")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun byId(id: String): Element? = elements().firstOrNull { it.getAttributeNS(android, "id") == "@+id/$id" }

    @Test
    fun niftyMoveNeedsTwoCloses() {
        assertNull(niftyMove(emptyList()))
        assertNull(niftyMove(listOf(24000.0)))
        assertNull("a zero close has no percent", niftyMove(listOf(0.0, 24000.0)))
        val move = niftyMove(listOf(24036.0, 24180.0))
        assertNotNull(move)
        assertEquals(24180.0, move!!.close, 0.0)
        assertEquals(0.599, move.percent, 0.001)
        assertEquals("only the last two count", -0.5, niftyMove(listOf(1.0, 200.0, 199.0))!!.percent, 1e-9)
    }

    @Test
    fun homeHorizonUsesFourSizesAndThreeGaps() {
        val sizes = setOf("24sp", "16sp", "14sp", "12sp")
        val gaps = setOf("0dp", "1dp", "8dp", "16dp", "24dp")
        elements().forEach { element ->
            val size = element.getAttributeNS(android, "textSize")
            if (size.isNotEmpty()) assertTrue("${element.tagName} textSize $size", size in sizes)
            listOf(
                "layout_margin", "layout_marginTop", "layout_marginBottom", "layout_marginStart", "layout_marginEnd",
                "layout_marginHorizontal", "layout_marginVertical", "padding", "paddingTop", "paddingBottom",
                "paddingStart", "paddingEnd", "paddingHorizontal", "paddingVertical",
            ).forEach { name ->
                val value = element.getAttributeNS(android, name)
                if (value.isNotEmpty()) assertTrue("${element.getAttributeNS(android, "id")} $name $value", value in gaps)
            }
        }
    }

    @Test
    fun homeHorizonHoldsItsPieces() {
        listOf(
            "niftyLine", "horizonModes", "horizonBreakout", "horizonSupport", "scanLine", "scanSummary", "horizonScan",
            "horizonClear", "horizonProgress", "toolsLine", "sortButton", "filtersButton", "starToggle", "activeFilters",
        ).forEach { assertNotNull("home_horizon has $it", byId(it)) }
        val modes = byId("horizonModes")!!
        val chips = (0 until modes.childNodes.length).map { modes.childNodes.item(it) }.filterIsInstance<Element>()
        assertEquals(2, chips.size)
        chips.forEach { assertTrue(it.tagName.endsWith("Chip")) }
    }

    @Test
    fun theScanSitsBesideBreakoutAndSupportAsIcons() {
        // One line less above the list: the counts, the scan and 🗑 share the line of Breakout and Support.
        fun parentOf(id: String) = (byId(id)!!.parentNode as Element).getAttributeNS(android, "id")
        assertEquals("the scan line is in the modes' line", parentOf("horizonModes"), parentOf("scanLine"))
        assertEquals("@+id/modeLine", parentOf("scanLine"))
        listOf("horizonScan", "horizonClear").forEach { id ->
            val button = byId(id)!!
            assertTrue("$id is an icon button", button.getAttribute("style").contains("IconButton"))
            assertEquals("$id carries no words", "", button.getAttributeNS(android, "text"))
            assertTrue("$id has a drawn icon", button.getAttributeNS(app, "icon").startsWith("@drawable/ic_"))
        }
        val summary = byId("scanSummary")!!
        assertEquals("the counts take the small size", "12sp", summary.getAttributeNS(android, "textSize"))
        // A 360 dp phone squeezed "2,629 चुने" to "2,629 / चुने…" and lost the time: there the counts shrink to fit.
        assertEquals("uniform", summary.getAttributeNS(android, "autoSizeTextType"))
        assertEquals("10sp", summary.getAttributeNS(android, "autoSizeMinTextSize"))
        assertEquals("12sp", summary.getAttributeNS(android, "autoSizeMaxTextSize"))
        assertEquals("a fixed height to size within", "48dp", summary.getAttributeNS(android, "layout_height"))
    }

    @Test
    fun homeHorizonDrawsIcons() {
        listOf("sortButton", "filtersButton", "starToggle").forEach { id ->
            val element = byId(id)!!
            val icon = element.getAttributeNS(app, "icon").ifEmpty { element.getAttributeNS(android, "src") }
            assertTrue("$id has a drawn icon", icon.startsWith("@drawable/ic_"))
        }
        elements().forEach { element ->
            val text = element.getAttributeNS(android, "text")
            text.codePoints().forEach { cp ->
                assertTrue("\"$text\" carries U+${cp.toString(16)}", cp < 0x2190 || cp in 0x0900..0x097F)
            }
        }
    }
}
