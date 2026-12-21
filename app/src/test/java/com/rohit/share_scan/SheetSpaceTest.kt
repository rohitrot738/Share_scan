package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every sheet gives its page the room: the sheet's name sits in the top bar between ← and ✕ instead of a big line of
 * its own under it, and the line that explains the sheet scrolls away with the page instead of staying put above it.
 * A share's full sheet keeps only one row of buttons at its foot, the note moving to the end of the page, and the
 * sheets drawn over बाज़ार (a phone on its side) take the screen's whole width. 🎯 संभावना picks its target from one
 * drop-down instead of rows of chips over the names.
 */
class SheetSpaceTest {
    private val main = listOf("src/main", "app/src/main").map(::File).first { it.exists() }
    private val layouts = main.resolve("res/layout")
    private val java = main.resolve("java/com/rohit/share_scan")
    private val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }

    private fun parse(name: String) = factory.newDocumentBuilder().parse(layouts.resolve("$name.xml"))
    private fun Element.id(): String = getAttributeNS(ANDROID, "id").substringAfter("/")
    private fun elements(name: String): List<Element> {
        val nodes = parse(name).getElementsByTagName("*")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }
    private fun ancestors(e: Element): List<Element> =
        generateSequence(e.parentNode as? Element) { it.parentNode as? Element }.toList()
    private fun scrolls(e: Element) = ancestors(e).any { it.tagName.endsWith("ScrollView") || it.tagName.endsWith("RecyclerView") }
    /** An item_ layout is a row of a list, so whatever it holds scrolls with the list. */
    private fun isListRow(file: File) = file.name.startsWith("item_")

    @Test
    fun theTopBarCarriesTheSheetsName() {
        val bar = elements("sheet_top_bar")
        val title = bar.firstOrNull { it.id() == "sheetTitle" }
        assertNotNull("no sheetTitle in the top bar", title)
        assertEquals("1", title!!.getAttributeNS(ANDROID, "maxLines"))
        assertEquals("end", title.getAttributeNS(ANDROID, "ellipsize"))
        assertNotNull("a place for a sheet's own buttons", bar.firstOrNull { it.id() == "sheetActions" })
    }

    @Test
    fun noSheetHasABigNameLineOfItsOwn() {
        val left = layouts.listFiles()!!.filter { it.name.endsWith(".xml") && it.readText().contains("@style/SheetTitle") }
        assertEquals("the name belongs in the top bar", emptyList<String>(), left.map { it.name })
    }

    @Test
    fun theExplainingLineScrollsAwayWithThePage() {
        val pinned = layouts.listFiles()!!.filter { it.name.endsWith(".xml") && !isListRow(it) }.flatMap { file ->
            elements(file.nameWithoutExtension)
                .filter { it.getAttribute("style") == "@style/SheetSubtitle" && !scrolls(it) }
                .map { "${file.name}: ${it.id().ifEmpty { it.getAttributeNS(ANDROID, "text") }}" }
        }
        assertEquals(emptyList<String>(), pinned)
    }

    @Test
    fun aSharesSheetKeepsOneRowOfButtonsAtItsFoot() {
        val detail = elements("sheet_stock_detail")
        val buttons = listOf("detailOpenGroww", "detailOpenAngelOne", "detailOpenZerodha", "detailOpenChart")
            .map { id -> detail.first { it.id() == id } }
        assertEquals("one row", 1, buttons.map { it.parentNode }.distinct().size)
        assertTrue(buttons.none(::scrolls))
        val note = detail.first { it.getAttributeNS(ANDROID, "text") == "@string/detail_disclaimer" }
        assertTrue("the note is at the page's end", scrolls(note))
    }

    @Test
    fun sheetsTakeTheWholeWidthOnAPhoneOnItsSide() {
        // The one place every sheet's frame is set up, and the sheets that set up their own.
        for (file in listOf("MenuSheets.kt", "StockDetailSheet.kt", "OrderBlockChartSheet.kt", "FilterSheet.kt")) {
            assertTrue("$file: the whole width", java.resolve(file).readText().contains("fillWidth()"))
        }
    }

    @Test
    fun sambhavnasTargetsAreOneDropDown() {
        val code = java.resolve("SambhavnaSheet.kt").readText()
        assertFalse("no rows of eight chips over the names", code.contains("ChipGroup("))
        assertTrue("the targets open in a drop-down", code.contains("PopupMenu("))
    }

    @Test
    fun theChartSettingNoLongerCallsItsButtonBig() {
        for (dir in listOf("values", "values-hi", "values-en")) {
            val text = main.resolve("res/$dir/strings_menu.xml").readText()
            val line = Regex("<string name=\"settings_chart_body\">([^<]*)</string>").find(text)!!.groupValues[1]
            assertFalse("$dir: $line", line.contains("बड़ा") || line.contains("big", ignoreCase = true))
        }
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
