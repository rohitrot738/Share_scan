package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [AngelTokenBook]: the NSE symbol → Angel One token list the live feed subscribes by. */
class AngelTokensTest {
    private val text = """{"updated":"2026-12-13","tokens":{"SBIN":"3045","M&M":"2031","BAJAJ-AUTO":"16669"}}"""

    @Test
    fun `parse reads updated and tokens`() {
        val book = AngelTokenBook.parse(text)!!
        assertEquals("2026-12-13", book.updated)
        assertEquals(3, book.size)
        assertEquals("16669", book.token("BAJAJ-AUTO"))
    }

    @Test
    fun `lookup ignores case`() {
        assertEquals("2031", AngelTokenBook.parse(text)!!.token("m&m"))
        assertNull(AngelTokenBook.parse(text)!!.token("TCS"))
    }

    @Test
    fun `junk is not a book`() {
        assertNull(AngelTokenBook.parse("<html>rate limited</html>"))
        assertNull(AngelTokenBook.parse(null))
        assertNull(AngelTokenBook.parse("""{"updated":"x"}"""))
    }
}
