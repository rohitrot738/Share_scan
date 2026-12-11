package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The privacy policy and the terms (assets/legal, Menu → App के बारे में) open whole without internet. */
class LegalAssetTest {
    private val dir = listOf("src/main/assets/legal", "app/src/main/assets/legal").map(::File).first { it.exists() }
    private val main = dir.parentFile!!.parentFile!!
    private val privacy = File(dir, "privacy.html").readText()
    private val terms = File(dir, "terms.html").readText()

    @Test
    fun eachPageLinksToTheOther() {
        assertTrue(privacy.contains("""href="terms.html""""))
        assertTrue(terms.contains("""href="privacy.html""""))
    }

    @Test
    fun theyLoadNothingFromTheInternetAndTheirFontsAreTheApps() {
        for (page in listOf(privacy, terms)) {
            assertTrue(page.startsWith("<!doctype html>"))
            // Only plain links may point out (they open in the browser); nothing a page loads may.
            assertEquals(emptyList<String>(), Regex("""(?:src|url\()\s*"?(https?://[^")]+)""").findAll(page).map { it.groupValues[1] }.toList())
            assertTrue(!page.contains("<link") && !page.contains("<script"))
            val fonts = Regex("""file:///android_res/font/([a-z_]+\.ttf)""").findAll(page).map { it.groupValues[1] }.toSet()
            assertTrue(fonts.isNotEmpty())
            assertEquals(emptySet<String>(), fonts.filterNot { main.resolve("res/font/$it").isFile }.toSet())
        }
    }

    /**
     * Every site the app's code reaches (by its domain, e.g. nseindia.com for nsearchives.nseindia.com) is named in the
     * privacy policy, so the app cannot start talking to a new site without the policy saying so.
     */
    @Test
    fun thePrivacyPolicyNamesEverySiteTheAppReaches() {
        val code = main.resolve("java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val domains = Regex("""(?:https|wss)://([a-z0-9.-]+)""").findAll(code)
            .map { it.groupValues[1].split('.').takeLast(2).joinToString(".") }
            .toSortedSet()
        assertTrue(domains.size >= 10)
        assertEquals(emptyList<String>(), domains.filterNot { privacy.contains(it) })
        assertTrue(privacy.contains("Firebase"))
    }
}
