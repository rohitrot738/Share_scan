package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Menu in four parts, read from [MenuSheet]'s own code: each part's heading and the entries under it, in the
 * order the sheet adds them. The look's four sheets sit behind one entry ([LookSheet]), and update and sharing live in
 * App के बारे में, so the Menu stays short.
 */
class MenuLayoutTest {
    private val main = listOf("src/main", "app/src/main").map(::File).first { it.exists() }
    private val code = main.resolve("java/com/rohit/share_scan/MenuSheets.kt").readText()

    private fun classBody(name: String): String {
        val start = code.indexOf("class $name(")
        assertTrue("no class $name", start >= 0)
        val next = Regex("""\nclass \w+\(""").find(code, start + 1)?.range?.first ?: code.length
        return code.substring(start, next)
    }

    /** Each heading with the entries added under it. */
    private fun parts(body: String): List<Pair<String, List<String>>> {
        val parts = ArrayList<Pair<String, MutableList<String>>>()
        Regex("""group\(R\.string\.(\w+)\)|add\(\s*Entry\.(\w+)""").findAll(body).forEach { m ->
            val group = m.groupValues[1]
            if (group.isNotEmpty()) parts += group to ArrayList() else parts.last().second += m.groupValues[2]
        }
        return parts
    }

    @Test
    fun theMenuHasFourPartsAndFifteenEntries() {
        val parts = parts(classBody("MenuSheet"))
        assertEquals(
            listOf(
                "menu_group_start" to listOf("GUIDE", "ACCOUNT", "USAGE", "NOTIFICATIONS"),
                "menu_group_trading" to listOf("SCAN", "INTRADAY", "PAPER", "TRADE_LOG", "TRACK_RECORD"),
                "menu_group_market" to listOf("SECTORS", "BIG_MONEY", "ORDER_FLOW", "ANGEL_ONE"),
                "menu_group_app" to listOf("SETTINGS", "LOOK", "ABOUT"),
            ),
            parts,
        )
        // USAGE is the maker's alone; everyone else sees fifteen.
        assertEquals(15, parts.sumOf { it.second.size } - 1)
    }

    @Test
    fun everyEntryIsShownAndNoneIsLeftOver() {
        val declared = Regex("""enum class Entry \{([^}]*)\}""").find(code)!!.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val shown = parts(classBody("MenuSheet")).flatMap { it.second }
        assertEquals(declared.sorted(), shown.sorted())
    }

    /** On Horizon, दिन या रात (DAY_NIGHT) takes थीम's place: Horizon has its own colours. */
    @Test
    fun theLookEntryOpensLanguageThemeBackgroundAndLayout() {
        val look = classBody("LookSheet")
        assertEquals(
            listOf("TEXT", "DAY_NIGHT", "THEME", "BACKGROUND", "LAYOUT"),
            Regex("""add\(\s*Look\.(\w+)""").findAll(look).map { it.groupValues[1] }.toList(),
        )
    }

    /** 🎨 रूप-रंग shows its four choices as picture cards, as the sheets they open do, not as a short list. */
    @Test
    fun theLookShowsEachChoiceAsAPictureCard() {
        assertTrue(classBody("LookSheet").contains("ItemThemeBinding.inflate"))
    }

    /** The Menu and every sheet it leads to come up at the one full height: no page opens half way. */
    @Test
    fun everySheetOpensAtTheSameFullHeight() {
        assertTrue("showSheet is not full height by default", code.contains("fullHeight: Boolean = true"))
        val sources = main.resolve("java/com/rohit/share_scan").listFiles { f -> f.name.endsWith(".kt") }!!
        assertEquals(emptyList<String>(), sources.filter { it.readText().contains("fullHeight = false") }.map { it.name })
    }

    /** Update देखें and App शेयर करें sit at the top of App के बारे में, above क्या नया है, not below the whole changelog. */
    @Test
    fun aboutPutsUpdateAndShareAboveWhatsNew() {
        val about = main.resolve("res/layout/sheet_about.xml").readText()
        val whatsNew = about.indexOf("@+id/aboutUpdatesCard")
        assertTrue("Update देखें is below क्या नया है", about.indexOf("@+id/aboutUpdate\"") in 0 until whatsNew)
        assertTrue("App शेयर करें is below क्या नया है", about.indexOf("@+id/aboutShare\"") in 0 until whatsNew)
    }

    /** A part's heading reads as written (बाज़ार का data, not बाज़ार का DATA), and no entry wears an emoji beside its icon. */
    @Test
    fun headingsKeepTheirCaseAndTitlesCarryNoEmoji() {
        assertTrue(main.resolve("res/layout/item_menu_group.xml").readText().contains("""android:textAllCaps="false""""))
        val titles = Regex("""add\(\s*Entry\.\w+,\s*R\.drawable\.\w+,\s*R\.string\.(\w+)""").findAll(classBody("MenuSheet"))
            .map { it.groupValues[1] }.toList() + "look_title"
        listOf("values", "values-hi", "values-en").forEach { folder ->
            val strings = main.resolve("res/$folder").listFiles { f -> f.name.endsWith(".xml") }!!.joinToString("\n") { it.readText() }
            titles.forEach { name ->
                val value = Regex("""<string name="$name"[^>]*>([^<]*)</string>""").find(strings)?.groupValues?.get(1) ?: return@forEach
                assertTrue("$folder/$name: $value", value.codePoints().noneMatch { it in 0x1F300..0x1FAFF || it in 0x2600..0x27BF })
            }
        }
    }

    @Test
    fun everyPartHeadingIsInEachLanguage() {
        val headings = parts(classBody("MenuSheet")).map { it.first } + "menu_look" + "menu_look_body"
        listOf("values", "values-hi", "values-en").forEach { folder ->
            val strings = main.resolve("res/$folder").listFiles { f -> f.name.endsWith(".xml") }!!.joinToString("\n") { it.readText() }
            val missing = headings.filterNot { strings.contains("""<string name="$it"""") }
            assertEquals(folder, emptyList<String>(), missing)
        }
    }
}
