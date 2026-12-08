package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [AngelTotp]: the six-digit codes an authenticator app shows for the same key. */
class AngelTotpTest {
    /** RFC 6238's SHA-1 test key, "12345678901234567890", in Base32. */
    private val rfc = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test
    fun `rfc 6238 vectors give their last six digits`() {
        assertEquals("287082", AngelTotp.code(rfc, 59))
        assertEquals("081804", AngelTotp.code(rfc, 1_111_111_109))
        assertEquals("050471", AngelTotp.code(rfc, 1_111_111_111))
        assertEquals("005924", AngelTotp.code(rfc, 1_234_567_890))
        assertEquals("279037", AngelTotp.code(rfc, 2_000_000_000))
    }

    @Test
    fun `spaces lower case and padding are ignored`() {
        assertEquals("287082", AngelTotp.code("gezd gnbv gy3t qojq gezd gnbv gy3t qojq==", 59))
    }

    @Test
    fun `a key that is not base32 gives no code`() {
        assertNull(AngelTotp.code("not-a-key!", 59))
        assertNull(AngelTotp.code("", 59))
    }

    @Test
    fun `base32 decodes to the secret bytes`() {
        assertEquals("12345678901234567890", String(AngelTotp.decodeBase32(rfc)!!))
    }
}
