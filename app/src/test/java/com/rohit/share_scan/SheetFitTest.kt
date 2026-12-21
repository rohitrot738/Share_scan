package com.rohit.share_scan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetFitTest {
    @Test
    fun aLandscapePhoneSheetScrollsAsOne() {
        // Pixel 6 on its side: 411 dp tall, the sheet 90% of it.
        assertTrue(SheetFit.scrollsWhole(370f))
        // The tallest phones on their side.
        assertTrue(SheetFit.scrollsWhole(0.9f * 480f))
    }

    @Test
    fun anUprightPhoneSheetKeepsItsFixedHeaderAndButtons() {
        assertFalse(SheetFit.scrollsWhole(0.9f * 914f))
        // A small phone held upright: 640 dp tall.
        assertFalse(SheetFit.scrollsWhole(0.9f * 640f))
    }
}
