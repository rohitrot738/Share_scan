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
 * Horizon's share page: a star in the header and a bar showing where the price sits between the 10-day low and the
 * 20-day high, both hidden in the other looks, and the page rearranged only on Horizon.
 */
class HorizonDetailTest {
    private val main = listOf("src/main", "app/src/main").map(::File).first { it.exists() }
    private val android = "http://schemas.android.com/apk/res/android"

    @Test
    fun rangeFractionClampsAndRejectsFlatRanges() {
        assertEquals(0.715f, rangeFraction(398.0, 418.0, 412.3)!!, 0.001f)
        assertEquals(1f, rangeFraction(398.0, 418.0, 430.0))
        assertEquals(0f, rangeFraction(398.0, 418.0, 390.0))
        assertNull("a flat range has no place on a bar", rangeFraction(400.0, 400.0, 400.0))
        assertNull(rangeFraction(418.0, 398.0, 400.0))
        assertNull(rangeFraction(Double.NaN, 418.0, 400.0))
        assertNull(rangeFraction(398.0, 418.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun thePageHasAStarAndARangeBar() {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(main.resolve("res/layout/sheet_stock_detail.xml"))
        val nodes = doc.getElementsByTagName("*")
        val byId = (0 until nodes.length).map { nodes.item(it) as Element }
            .associateBy { it.getAttributeNS(android, "id").removePrefix("@+id/") }
        for (id in listOf("detailStar", "detailRange")) {
            val view = byId[id]
            assertNotNull(id, view)
            view!!
            assertEquals("$id is hidden outside Horizon", "gone", view.getAttributeNS(android, "visibility"))
        }
        for (id in listOf("detailRangeLow", "detailRangeBar", "detailRangeHigh")) assertTrue(id, id in byId)
        assertEquals("48dp", byId.getValue("detailStar").getAttributeNS(android, "layout_width"))
    }

    @Test
    fun onlyHorizonRearranges() {
        val code = main.resolve("java/com/rohit/share_scan/StockDetailSheet.kt").readText()
        val calls = Regex("""\n(.*)arrangeForHorizon\(\)""").findAll(code).map { it.groupValues[1].trim() }
            .filterNot { it.startsWith("private fun") || it.startsWith("*") || it.startsWith("//") }.toList()
        assertEquals("called once, under if (horizon)", listOf("if (horizon)"), calls)
    }
}
