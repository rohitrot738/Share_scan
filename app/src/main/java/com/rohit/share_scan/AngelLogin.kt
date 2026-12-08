package com.rohit.share_scan

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * The user's own SmartAPI keys: the app's [apiKey], the account's [clientCode] and [pin], and the [totpKey] the
 * six-digit codes are made from ([AngelTotp]). Kept only on the phone, encrypted ([AngelVault]); never printed.
 */
internal data class AngelCredentials(val apiKey: String, val clientCode: String, val pin: String, val totpKey: String) {
    fun toJson(): String = JSONObject()
        .put("apiKey", apiKey)
        .put("clientCode", clientCode)
        .put("pin", pin)
        .put("totpKey", totpKey)
        .toString()

    /** The same keys without spaces around them; the client code in capitals, as Angel One writes it. */
    fun trimmed(): AngelCredentials = AngelCredentials(apiKey.trim(), clientCode.trim().uppercase(), pin.trim(), totpKey.trim())

    override fun toString(): String = "AngelCredentials(•••)"

    companion object {
        /** The keys in [text], or null when it is missing, broken or lacks one of them. */
        fun fromJson(text: String?): AngelCredentials? {
            val json = runCatching { JSONObject(text ?: return null) }.getOrNull() ?: return null
            val values = listOf("apiKey", "clientCode", "pin", "totpKey").map { json.optString(it) }
            if (values.any { it.isBlank() }) return null
            return AngelCredentials(values[0], values[1], values[2], values[3])
        }
    }
}

/** A day's login: the [jwt] and [feedToken] the live feed asks for, made on the IST [day]. Never printed. */
internal data class AngelSession(val jwt: String, val feedToken: String, val apiKey: String, val clientCode: String, val day: LocalDate) {
    override fun toString(): String = "AngelSession($day)"
}

internal sealed interface AngelLoginResult {
    data class Ok(val session: AngelSession) : AngelLoginResult

    /** Angel One said no: its own [message] and [code] (e.g. AB1050). */
    data class Refused(val message: String, val code: String) : AngelLoginResult
}

/**
 * SmartAPI's login, the only REST call the app makes to Angel One. The headers mirror Angel One's official SDK,
 * which always sends these addresses; Android gives apps no MAC address, only 02:00:00:00:00:00.
 */
internal object AngelLogin {
    const val URL = "https://apiconnect.angelone.in/rest/auth/angelbroking/user/v1/loginByPassword"

    fun headers(apiKey: String): Map<String, String> = mapOf(
        "Content-Type" to "application/json",
        "Accept" to "application/json",
        "X-UserType" to "USER",
        "X-SourceID" to "WEB",
        "X-ClientLocalIP" to "127.0.0.1",
        "X-ClientPublicIP" to "106.193.147.98",
        "X-MACAddress" to "02:00:00:00:00:00",
        "X-PrivateKey" to apiKey,
    )

    fun body(credentials: AngelCredentials, totp: String): String = JSONObject()
        .put("clientcode", credentials.clientCode)
        .put("password", credentials.pin)
        .put("totp", totp)
        .toString()

    /** Angel One's reply [text] as a session for [day], or its refusal. */
    fun parse(text: String, credentials: AngelCredentials, day: LocalDate): AngelLoginResult {
        val json = runCatching { JSONObject(text) }.getOrNull()
            ?: return AngelLoginResult.Refused(text.take(80).ifBlank { "No reply" }, "REPLY")
        val data = json.optJSONObject("data")
        val jwt = data?.optString("jwtToken").orEmpty()
        val feed = data?.optString("feedToken").orEmpty()
        if (json.optBoolean("status") && jwt.isNotBlank() && feed.isNotBlank()) {
            return AngelLoginResult.Ok(AngelSession(jwt.removePrefix("Bearer ").trim(), feed, credentials.apiKey, credentials.clientCode, day))
        }
        return AngelLoginResult.Refused(
            json.optString("message").ifBlank { "Login failed" },
            json.optString("errorcode").ifBlank { "LOGIN" },
        )
    }

    /** Logs in once with a code made now; blocking. Throws [IOException] when Angel One cannot be reached. */
    fun login(credentials: AngelCredentials, nowMillis: Long = System.currentTimeMillis()): AngelLoginResult {
        val totp = AngelTotp.code(credentials.totpKey, nowMillis / 1000)
            ?: return AngelLoginResult.Refused("TOTP key", "TOTP")
        val connection = (URL(URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            doOutput = true
            headers(credentials.apiKey).forEach { (name, value) -> setRequestProperty(name, value) }
        }
        try {
            connection.outputStream.use { it.write(body(credentials, totp).toByteArray()) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val day = MarketClock.now(nowMillis).toLocalDate()
            return when (val result = parse(text, credentials, day)) {
                is AngelLoginResult.Refused -> if (text.isBlank()) AngelLoginResult.Refused("HTTP $status", "HTTP") else result
                is AngelLoginResult.Ok -> result
            }
        } finally {
            connection.disconnect()
        }
    }
}
