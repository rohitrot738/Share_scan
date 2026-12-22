package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Horizon's bottom bar (the rail on a phone on its side): five items in a fixed order, each with a drawn icon and a
 * plain label in every language, and a place for it on home, बाज़ार and Order Block. Read from the resources.
 */
class HorizonNavTest {
    private val res = listOf("src/main/res", "app/src/main/res").map(::File).first { it.exists() }
    private val android = "http://schemas.android.com/apk/res/android"

    private fun parse(file: File) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(file)

    private fun items(): List<Element> {
        val nodes = parse(res.resolve("menu/nav_horizon.xml")).getElementsByTagName("item")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun fiveItemsInOrderWithDrawnIcons() {
        val items = items()
        assertEquals(
            listOf("nav_scan", "nav_market", "nav_order_block", "nav_sambhavna", "nav_menu"),
            items.map { it.getAttributeNS(android, "id").removePrefix("@+id/") },
        )
        assertEquals(
            listOf("ic_radar", "ic_market", "ic_order_block", "ic_target", "ic_menu"),
            items.map { it.getAttributeNS(android, "icon").removePrefix("@drawable/") },
        )
        items.forEach { item ->
            val icon = item.getAttributeNS(android, "icon").removePrefix("@drawable/")
            assertTrue("$icon is a drawn icon in the app", res.resolve("drawable/$icon.xml").exists())
        }
    }

    @Test
    fun labelsCarryNoEmoji() {
        val names = items().map { it.getAttributeNS(android, "title").removePrefix("@string/") }
        assertEquals(5, names.size)
        listOf("values", "values-hi", "values-en").forEach { folder ->
            val strings = HashMap<String, String>()
            res.resolve(folder).listFiles { f -> f.name.startsWith("strings") }!!.forEach { file ->
                val nodes = parse(file).getElementsByTagName("string")
                for (i in 0 until nodes.length) {
                    val node = nodes.item(i) as Element
                    strings[node.getAttribute("name")] = node.textContent
                }
            }
            names.forEach { name ->
                val label = strings[name]
                assertTrue("$folder has $name", !label.isNullOrBlank())
                label!!.codePoints().forEach { cp ->
                    assertTrue(
                        "$folder/$name \"$label\" carries U+${cp.toString(16)}",
                        cp < 0x2190 || cp in 0x0900..0x097F,
                    )
                }
            }
        }
    }

    @Test
    fun everyScreenHostsTheBar() {
        listOf("activity_main.xml", "activity_market.xml", "activity_order_block.xml").forEach { layout ->
            val text = res.resolve("layout/$layout").readText()
            assertTrue("$layout holds navHost", text.contains("android:id=\"@+id/navHost\""))
        }
    }
}
