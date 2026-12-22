package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 🎨 रूप-रंग with Horizon: its card and its दिन या रात sheet are worded in every language, every background draws its
 * own picture, and the glass and sky settings step aside while Horizon is picked. Read from the sources.
 */
class HorizonLookSheetTest {
    private val main = listOf("src/main", "app/src/main").map(::File).first { it.exists() }
    private val menuSheets = main.resolve("java/com/rohit/share_scan/MenuSheets.kt").readText()

    private fun strings(folder: String): Map<String, String> {
        val dir = main.resolve("res/$folder")
        val out = HashMap<String, String>()
        dir.listFiles { f -> f.name.startsWith("strings") && f.name.endsWith(".xml") }!!.forEach { file ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                out[node.attributes.getNamedItem("name").nodeValue] = node.textContent
            }
        }
        return out
    }

    @Test
    fun horizonStringsInEveryLanguage() {
        val names = listOf(
            "background_horizon", "background_horizon_body", "daynight_title", "daynight_phone", "daynight_day",
            "daynight_night", "daynight_body",
        )
        listOf("values", "values-hi", "values-en").forEach { folder ->
            val found = strings(folder)
            names.forEach { name ->
                assertTrue("$folder has no $name", !found[name].isNullOrBlank())
            }
            assertEquals("$folder: the look keeps its name", "Horizon", found["background_horizon"])
        }
    }

    @Test
    fun everyBackgroundHasAPreview() {
        val preview = menuSheets.substringAfter("fun of(choice: BackgroundChoice)").substringBefore("\n    }")
        assertTrue("BackgroundPreview.of draws Horizon", preview.contains("BackgroundChoice.HORIZON ->"))
        val looks = main.resolve("java/com/rohit/share_scan/MenuSheets.kt").readText()
        val title = looks.substringAfter("val BackgroundChoice.title").substringBefore("\n\n")
        val body = looks.substringAfter("val BackgroundChoice.body").substringBefore("\n\n")
        assertTrue("its title", title.contains("BackgroundChoice.HORIZON ->"))
        assertTrue("its line", body.contains("BackgroundChoice.HORIZON ->"))
    }

    @Test
    fun glassAndSkyRowsHideWithHorizon() {
        assertTrue(menuSheets.contains("settingGlassRow.isVisible = !settings.background.plain"))
        assertTrue(menuSheets.contains("settingSkyRow.isVisible = !settings.background.plain"))
    }

    @Test
    fun dayNightSheetOffersThreeChoices() {
        val sheet = menuSheets.substringAfter("class DayNightSheet(").substringBefore("\n}\n")
        listOf("R.string.daynight_phone", "R.string.daynight_day", "R.string.daynight_night").forEach {
            assertTrue("DayNightSheet offers $it", sheet.contains(it))
        }
        assertTrue("LookSheet shows दिन या रात on Horizon", menuSheets.contains("Look.DAY_NIGHT"))
    }
}
