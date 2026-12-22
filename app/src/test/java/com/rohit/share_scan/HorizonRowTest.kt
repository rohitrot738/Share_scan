package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Horizon's thin row (item_stock_clean.xml): the symbol over its exchange and setup, the price over the day's change,
 * a hairline under it and no card; the list's Auto layout picks it on Horizon, and an unknown change reads as a dash.
 */
class HorizonRowTest {
    private val res = listOf("src/main/res", "app/src/main/res").map(::File).first { it.exists() }
    private val android = "http://schemas.android.com/apk/res/android"

    private fun elements(): List<Element> {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(res.resolve("layout/item_stock_clean.xml"))
        val nodes = doc.getElementsByTagName("*")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun theRowSaysFourThings() {
        val all = elements()
        val texts = all.filter { it.tagName == "TextView" }
        assertEquals(
            listOf("cleanSymbol", "cleanMeta", "cleanPrice", "cleanChange"),
            texts.map { it.getAttributeNS(android, "id").removePrefix("@+id/") },
        )
        val sizes = texts.associate { it.getAttributeNS(android, "id").removePrefix("@+id/") to it.getAttributeNS(android, "textSize") }
        assertEquals(mapOf("cleanSymbol" to "16sp", "cleanMeta" to "12sp", "cleanPrice" to "16sp", "cleanChange" to "12sp"), sizes)
        assertTrue("no card", all.none { it.tagName.endsWith("MaterialCardView") })
        val divider = all.first { it.getAttributeNS(android, "id") == "@+id/cleanDivider" }
        assertEquals("a hairline", "1dp", divider.getAttributeNS(android, "layout_height"))
    }

    @Test
    fun autoLayoutOnHorizonIsTheThinRow() {
        assertEquals(ItemStyle.CLEAN, ListLayout.AUTO.style(BackgroundChoice.HORIZON))
        assertEquals(ItemStyle.CARD, ListLayout.AUTO.style(BackgroundChoice.GALAXY))
        assertEquals(ItemStyle.ROW, ListLayout.AUTO.style(BackgroundChoice.SPACE_GLASS))
        assertEquals("added last, so the others keep their places", ItemStyle.CLEAN, ItemStyle.entries.last())
        assertEquals("the other layouts stay pickable on Horizon", ItemStyle.BENTO, ListLayout.BENTO.style(BackgroundChoice.HORIZON))
    }

    @Test
    fun cleanChangeShowsADashWhenUnknown() {
        assertEquals("—", cleanChangeText(null))
        assertEquals("+2.40%", cleanChangeText(2.4))
        assertEquals("\u22121.20%", cleanChangeText(-1.2))
        assertEquals("0.00%", cleanChangeText(0.0))
        assertEquals("a change that rounds to nothing is not signed", "0.00%", cleanChangeText(-0.001))
    }
}
