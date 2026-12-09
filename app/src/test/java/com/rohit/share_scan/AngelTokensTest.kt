package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [AngelTokenBook]: the NSE and BSE symbol → Angel One token lists the live feed subscribes by. */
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

    private val withBse = """{"updated":"2026-12-13","tokens":{"SBIN":"3045"},"bse":{"RELIANCE":"500325","SHREEJI":"543210"}}"""

    @Test
    fun `an nse share uses nse's cash market`() {
        assertEquals(AngelInstrument(AngelPacket.NSE_CM, "3045"), AngelTokenBook.parse(withBse)!!.instrument(bse = false, symbol = "sbin"))
    }

    @Test
    fun `a bse share is found by its scrip code`() {
        val book = AngelTokenBook.parse(withBse)!!
        assertEquals(AngelInstrument(AngelPacket.BSE_CM, "543210"), book.instrument(bse = true, symbol = "OTHERNAME", code = "543210"))
    }

    @Test
    fun `a bse share falls back to its symbol`() {
        val book = AngelTokenBook.parse(withBse)!!
        assertEquals(AngelInstrument(AngelPacket.BSE_CM, "500325"), book.instrument(bse = true, symbol = "reliance", code = "999999"))
        assertNull(book.instrument(bse = true, symbol = "NOPE", code = "111111"))
        assertNull(book.instrument(bse = true, symbol = "SBIN"))
    }

    @Test
    fun `a book without bse tokens still parses`() {
        val book = AngelTokenBook.parse(text)!!
        assertNull(book.instrument(bse = true, symbol = "SBIN", code = "500112"))
        assertEquals(AngelInstrument(AngelPacket.NSE_CM, "3045"), book.instrument(bse = false, symbol = "SBIN"))
    }
}
