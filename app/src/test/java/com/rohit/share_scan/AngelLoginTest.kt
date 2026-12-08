package com.rohit.share_scan

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** [AngelLogin] and [AngelCredentials]: the SmartAPI login request and its reply. Made-up values only. */
class AngelLoginTest {
    private val keys = AngelCredentials("apikeyXYZ", "Q123456", "4321", "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ")
    private val day = LocalDate.of(2026, 12, 9)

    @Test
    fun `body carries client code pin and totp`() {
        val body = JSONObject(AngelLogin.body(keys, "287082"))
        assertEquals("Q123456", body.getString("clientcode"))
        assertEquals("4321", body.getString("password"))
        assertEquals("287082", body.getString("totp"))
    }

    @Test
    fun `headers mirror the official sdk`() {
        val headers = AngelLogin.headers("apikeyXYZ")
        assertEquals("application/json", headers["Content-Type"])
        assertEquals("application/json", headers["Accept"])
        assertEquals("USER", headers["X-UserType"])
        assertEquals("WEB", headers["X-SourceID"])
        assertEquals("127.0.0.1", headers["X-ClientLocalIP"])
        assertEquals("106.193.147.98", headers["X-ClientPublicIP"])
        assertEquals("02:00:00:00:00:00", headers["X-MACAddress"])
        assertEquals("apikeyXYZ", headers["X-PrivateKey"])
    }

    @Test
    fun `a good response gives the session`() {
        val reply = """{"status":true,"message":"SUCCESS","errorcode":"","data":{"jwtToken":"j","refreshToken":"r","feedToken":"f"}}"""
        val result = AngelLogin.parse(reply, keys, day) as AngelLoginResult.Ok
        assertEquals("j", result.session.jwt)
        assertEquals("f", result.session.feedToken)
        assertEquals("apikeyXYZ", result.session.apiKey)
        assertEquals("Q123456", result.session.clientCode)
        assertEquals(day, result.session.day)
    }

    @Test
    fun `a refusal gives angel one's message and code`() {
        val reply = """{"status":false,"message":"Invalid totp","errorcode":"AB1050","data":null}"""
        assertEquals(AngelLoginResult.Refused("Invalid totp", "AB1050"), AngelLogin.parse(reply, keys, day))
    }

    @Test
    fun `a response that is not json is a refusal`() {
        assertTrue(AngelLogin.parse("<html>Bad gateway</html>", keys, day) is AngelLoginResult.Refused)
        assertTrue(AngelLogin.parse("""{"status":true,"data":{}}""", keys, day) is AngelLoginResult.Refused)
    }

    @Test
    fun `credentials survive json`() {
        assertEquals(keys, AngelCredentials.fromJson(keys.toJson()))
        assertNull(AngelCredentials.fromJson(null))
        assertNull(AngelCredentials.fromJson("{}"))
        assertNull(AngelCredentials.fromJson("not json"))
    }

    @Test
    fun `credentials never print their values`() {
        val text = keys.toString() + AngelSession("jwt-secret", "feed-secret", "apikeyXYZ", "Q123456", day).toString()
        listOf("apikeyXYZ", "Q123456", "4321", "GEZDGNBV", "jwt-secret", "feed-secret").forEach { assertFalse(it, text.contains(it)) }
    }
}
