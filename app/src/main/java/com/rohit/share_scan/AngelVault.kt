package com.rohit.share_scan

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The user's Angel One keys ([AngelCredentials]), kept only on this phone: encrypted with AES-GCM under a key that
 * never leaves the Android Keystore, the ciphertext in the `angel_one` preferences, which are left out of cloud
 * backups and device transfers (res/xml/backup_rules.xml, data_extraction_rules.xml). Ciphertext that will not
 * decrypt (the key is gone) counts as not set up and is deleted. Also keeps the day's login in memory ([session]).
 */
internal object AngelVault {
    private const val PREFS = "angel_one"
    private const val BLOB = "blob"
    private const val IV = "iv"
    /** The client ID's last two characters, shown beside "जुड़ा है"; not a secret. */
    private const val TAIL = "tail"
    private const val ALIAS = "angel_one"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val CIPHER = "AES/GCM/NoPadding"

    @Volatile private var cached: AngelSession? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether keys are saved; reads no secret. */
    fun isSaved(context: Context): Boolean = prefs(context).contains(BLOB)

    /**
     * Whether this phone offers Angel One at all: to the app maker's account ([OwnerEmail]) alone, or wherever keys
     * are already saved, so they can still be removed after signing out.
     */
    fun isOffered(context: Context): Boolean =
        isSaved(context) || OwnerEmail.matches(AccountManager.verifiedEmails(context))

    /** The saved client ID's last two characters, for "जुड़ा है · Client ••42". */
    fun clientTail(context: Context): String = prefs(context).getString(TAIL, "").orEmpty()

    /** The saved keys, or null when none are saved or they no longer decrypt (then they are deleted). */
    @Synchronized
    fun load(context: Context): AngelCredentials? {
        val prefs = prefs(context)
        val blob = prefs.getString(BLOB, null) ?: return null
        val iv = prefs.getString(IV, null) ?: return null
        val text = runCatching {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key(create = false) ?: error("no key"), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(blob, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull()
        val credentials = AngelCredentials.fromJson(text)
        if (credentials == null) clear(context)
        return credentials
    }

    /** Saves [credentials], replacing any saved before, and forgets the old login. */
    @Synchronized
    fun save(context: Context, credentials: AngelCredentials) {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        val blob = cipher.doFinal(credentials.toJson().toByteArray(Charsets.UTF_8))
        prefs(context).edit()
            .putString(BLOB, Base64.encodeToString(blob, Base64.NO_WRAP))
            .putString(IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(TAIL, credentials.clientCode.takeLast(2))
            .commit()
        cached = null
    }

    /** Deletes the keys, their Keystore key and the day's login. */
    @Synchronized
    fun clear(context: Context) {
        prefs(context).edit().clear().commit()
        runCatching { KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(ALIAS) }
        cached = null
    }

    /**
     * Today's login: the one kept in memory for this IST day, unless [fresh], else a new one with the saved keys.
     * Blocking; throws [java.io.IOException] when Angel One cannot be reached.
     */
    fun session(context: Context, fresh: Boolean = false): AngelLoginResult {
        val today = MarketClock.now().toLocalDate()
        cached?.takeIf { !fresh && it.day == today }?.let { return AngelLoginResult.Ok(it) }
        val credentials = load(context) ?: return AngelLoginResult.Refused("", "NO_KEYS")
        val result = AngelLogin.login(credentials)
        if (result is AngelLoginResult.Ok) cached = result.session
        return result
    }

    private fun key(create: Boolean): SecretKey? {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
