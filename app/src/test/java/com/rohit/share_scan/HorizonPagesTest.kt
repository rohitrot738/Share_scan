package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The pages the app shows in a sheet (the guide, the privacy policy, the terms) follow the app's own colours: dark in
 * Galaxy and Space Glass, light or dark with Horizon's day or night. WebView answers prefers-color-scheme from the
 * app's theme, so a page that pins itself dark would stay dark on Horizon's white day.
 */
class HorizonPagesTest {
    private val assets = listOf("src/main/assets", "app/src/main/assets").map(::File).first { it.exists() }
    private val pages = listOf("guide/index.html", "legal/privacy.html", "legal/terms.html")

    @Test
    fun noPagePinsItselfDark() {
        val pinned = pages.filter { Regex("""<html[^>]*data-theme=""").containsMatchIn(File(assets, it).readText()) }
        assertEquals(emptyList<String>(), pinned)
    }

    @Test
    fun everyPageHasALightAndADarkPalette() {
        for (name in pages) {
            val page = File(assets, name).readText()
            val dark = Regex("""@media \(prefers-color-scheme: dark\)\s*\{[^}]*\{[^}]*--bg:\s*#0e0b21""").containsMatchIn(page)
            val light = Regex(""":root\s*\{[^}]*--bg:\s*#f5f4fa""").containsMatchIn(page)
            assertTrue("$name dark palette", dark)
            assertTrue("$name light palette", light)
        }
    }
}
