// Recognises the right trigger word at once. The slow salted check stays the authority whenever this cannot answer.
package com.olive.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * Keeps one tag for the current trigger verifier, made with a key that never leaves the phone's Keystore. The tag
 * cannot be tested on another device, and it stops matching as soon as the trigger changes, because the stored
 * verifier is part of what is signed. It only opens the PIN screen; the PIN is still required.
 */
internal object TriggerShortcut {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "olive_cover_search"
    private const val PREFERENCES = "olive_cover_search"
    private const val TAG = "tag"
    @Volatile private var app: Context? = null

    fun attach(context: Context) {
        app = context.applicationContext
    }

    /**
     * Whether the word is the known trigger. False also means "not known here", so callers run the slow check next.
     *
     * @param normalized Entered text after trigger normalization.
     * @param verifier Stored slow verifier for the current enrollment.
     */
    fun matches(normalized: String, verifier: String): Boolean = runCatching {
        val saved = preferences()?.getString(TAG, null) ?: return false
        val key = key(create = false) ?: return false
        MessageDigest.isEqual(Base64.getDecoder().decode(saved), sign(key, normalized, verifier))
    }.getOrDefault(false)

    /** Remembers a word that the slow check accepted or that was just chosen. A phone that cannot do this stays slow. */
    fun remember(normalized: String, verifier: String) {
        runCatching {
            val key = key(create = true) ?: return
            val tag = Base64.getEncoder().encodeToString(sign(key, normalized, verifier))
            preferences()?.edit()?.putString(TAG, tag)?.apply()
        }
    }

    private fun preferences() = app?.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    private fun sign(key: SecretKey, normalized: String, verifier: String): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(key)
            doFinal("$verifier\n$normalized".toByteArray(Charsets.UTF_8))
        }

    @Synchronized
    private fun key(create: Boolean): SecretKey? {
        if (app == null) return null
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, KEYSTORE).run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN).build())
            generateKey()
        }
    }
}
