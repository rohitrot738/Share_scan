package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The home screen gives the list its room: the five ways in (Breakout, Support, Order Block, बाज़ार, संभावना) all on
 * the screen at once as equal tiles, the scan board's three counts in one line inside it instead of three big cards
 * under it, SCAN and Clear on one row, no tagline under the name, and the sort as one drop-down instead of seven chips
 * to slide through, ahead of the sector so the row's end never cuts it off. Read from activity_main.xml and
 * MainActivity's own code.
 */
class HomeSpaceTest {
    private val main = listOf("src/main", "app/src/main").map(::File).first { it.exists() }
    private val layout = main.resolve("res/layout/activity_main.xml")
    private val code = main.resolve("java/com/rohit/share_scan/MainActivity.kt").readText()
    private val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(layout)

    private fun Element.id(): String = getAttributeNS(ANDROID, "id").substringAfter("/")
    private fun all(): List<Element> {
        val nodes = doc.getElementsByTagName("*")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }
    private fun byId(id: String): Element? = all().firstOrNull { it.id() == id }
    private fun children(e: Element): List<Element> =
        (0 until e.childNodes.length).map { e.childNodes.item(it) }.filterIsInstance<Element>()
    private fun ancestors(e: Element): List<Element> =
        generateSequence(e.parentNode as? Element) { it.parentNode as? Element }.toList()

    @Test
    fun theFiveWaysInAreAllOnTheScreenAsEqualTiles() {
        val row = byId("modeRow")
        assertNotNull("no modeRow", row)
        assertTrue("the ways in must not slide", ancestors(row!!).none { it.tagName.endsWith("HorizontalScrollView") })
        assertFalse(row.tagName.endsWith("HorizontalScrollView"))
        assertNull("the sliding chip row is gone", byId("modeScroll"))
        val tiles = children(row)
        assertEquals(listOf("modeBreakout", "modeSupport", "modeOrderBlock", "modeMarket", "modeSambhavna"), tiles.map { it.id() })
        for (tile in tiles) {
            assertEquals(tile.id(), "0dp", tile.getAttributeNS(ANDROID, "layout_width"))
            assertEquals(tile.id(), "1", tile.getAttributeNS(ANDROID, "layout_weight"))
            assertTrue("${tile.id()} has an icon", tile.getAttributeNS(APP, "icon").isNotEmpty())
        }
    }

    @Test
    fun theScanBoardHoldsItsCountsInOneLine() {
        val stats = byId("statsRow")!!
        assertTrue("the counts live inside the scan board", ancestors(stats).any { it.id() == "hero" })
        assertTrue("no big stat cards", all().none { it.id().startsWith("statCard") })
        for (id in listOf("statScannedValue", "statTopValue", "statSpikesValue", "statTopLabel", "statSpikesLabel")) {
            assertNotNull(id, byId(id))
        }
    }

    @Test
    fun scanAndClearShareOneRowAndClearIsAnIcon() {
        val start = byId("startButton")!!
        val clear = byId("clearScanButton")!!
        assertEquals("one row", start.parentNode, clear.parentNode)
        assertEquals("horizontal", (start.parentNode as Element).getAttributeNS(ANDROID, "orientation"))
        assertEquals("icon only", "", clear.getAttributeNS(ANDROID, "text"))
        assertTrue(clear.getAttributeNS(ANDROID, "contentDescription").isNotEmpty())
    }

    @Test
    fun theNameRowHasNoTaglineUnderIt() {
        val header = byId("brandHeader")!!
        val texts = header.getElementsByTagName("TextView")
        val strings = (0 until texts.length).map { (texts.item(it) as Element).getAttributeNS(ANDROID, "text") }
        assertFalse(strings.contains("@string/app_tagline"))
    }

    @Test
    fun theSortIsOneDropDown() {
        assertNull("the seven sort chips are gone", byId("sortChips"))
        val sort = byId("sortChip")
        assertNotNull(sort)
        assertTrue("it shows the drop-down arrow", sort!!.getAttributeNS(APP, "closeIconVisible") == "true")
        assertNull("the reach chips are gone", byId("supportReachChips"))
        assertNotNull(byId("supportReachChip"))
        assertTrue("the choices open in a drop-down", code.contains("PopupMenu("))
    }

    @Test
    fun theSortComesBeforeTheSectorSoTheRowNeverCutsItOff() {
        val tools = children(byId("listTools")!!).map { it.id() }
        val sort = tools.indexOf("sortChip")
        assertTrue("the sort sits before the sector: $tools", sort >= 0 && sort < tools.indexOf("sectorChip"))
        assertNull("no divider taking room before the sort", byId("listToolsDivider"))
    }

    @Test
    fun inSpaceGlassTheBinIsAsTallAsScan() {
        val panel = code.substringAfter("private fun styleScanPanel()").substringBefore("\n    }\n")
        val scan = Regex("""startButton\.updateLayoutParams<[^>]*> \{ height = px\((\d+)\) \}""").find(panel)
        val bin = Regex("""clearScanButton\.updateLayoutParams<[^>]*> \{\s*width = px\((\d+)\)\s*height = px\((\d+)\)\s*\}""").find(panel)
        assertNotNull("SCAN's height in the panel", scan)
        assertNotNull("the bin's size in the panel", bin)
        assertEquals(scan!!.groupValues[1], bin!!.groupValues[1])
        assertEquals(bin.groupValues[1], bin.groupValues[2])
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        const val APP = "http://schemas.android.com/apk/res-auto"
    }
}
