package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Horizon is the third look (🎨 रूप-रंग → Background): plain surfaces, white by day and dark by night. Only Horizon
 * follows the day/night choice; the Milky Way and Space Glass stay dark whatever is picked, and Horizon never wears
 * the glass, even when the glass setting is left on.
 */
class HorizonLookTest {
    @Test
    fun horizonIsTheThirdLook() {
        assertEquals(listOf("galaxy", "space_glass", "horizon"), BackgroundChoice.entries.map { it.key })
        assertEquals(BackgroundChoice.HORIZON, BackgroundChoice.fromKey("horizon"))
        assertEquals(BackgroundChoice.GALAXY, BackgroundChoice.fromKey("nonsense"))
        assertEquals(BackgroundChoice.SPACE_GLASS, BackgroundChoice.fromKey(null, compactList = true))
    }

    @Test
    fun onlySpaceGlassIsCompactAndOnlyHorizonIsPlain() {
        assertEquals(listOf(BackgroundChoice.SPACE_GLASS), BackgroundChoice.entries.filter { it.compact })
        assertEquals(listOf(BackgroundChoice.HORIZON), BackgroundChoice.entries.filter { it.plain })
    }

    @Test
    fun nightModeOfGalaxyAndSpaceGlassIsAlwaysNight() {
        for (background in listOf(BackgroundChoice.GALAXY, BackgroundChoice.SPACE_GLASS)) {
            for (choice in DayNight.entries) assertEquals("$background $choice", NightMode.NIGHT, nightMode(background, choice))
        }
    }

    @Test
    fun nightModeOfHorizonFollowsTheChoice() {
        assertEquals(NightMode.FOLLOW, nightMode(BackgroundChoice.HORIZON, DayNight.PHONE))
        assertEquals(NightMode.DAY, nightMode(BackgroundChoice.HORIZON, DayNight.DAY))
        assertEquals(NightMode.NIGHT, nightMode(BackgroundChoice.HORIZON, DayNight.NIGHT))
        assertEquals(DayNight.PHONE, DayNight.fromKey(null))
        assertEquals(DayNight.DAY, DayNight.fromKey("day"))
    }

    @Test
    fun horizonNeverWearsGlass() {
        assertFalse(BackgroundChoice.HORIZON.wearsGlass(true))
        assertTrue(BackgroundChoice.GALAXY.wearsGlass(true))
        assertTrue(BackgroundChoice.SPACE_GLASS.wearsGlass(true))
        assertFalse(BackgroundChoice.GALAXY.wearsGlass(false))
    }
}
