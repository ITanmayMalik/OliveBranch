// Encrypted safety plan sections (issue #32). This build only reads them. Same format as web SafetyPlanSeal.ts.
package com.olive.app.security

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal object SafetyPlanSeal {
    private const val PREFIX = "{\"oliveSealed\":1,"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun isSealed(value: String) = value.startsWith(PREFIX)

    /** The section text, or null when this account has no key for it or the value is damaged. */
    fun open(value: String, ownerUid: String, section: String, keyset: UnlockedAccountKeyset): String? = runCatching {
        require(isSealed(value)) { "Not an encrypted section" }
        val envelope = JSONObject(value)
        // Each reader has a copy of the content key, named by account.
        val wrapped = envelope.getJSONObject("keys").getJSONObject(keyset.accountId)
        val key = AccountKeysetWrappedKey.fromJson(wrapped).unwrap(keyset)
        val payload = Base64.getDecoder().decode(envelope.getString("payload"))
        require(payload.size > IV_BYTES + TAG_BITS / 8) { "Encrypted section is damaged" }
        val plain = Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES))
            updateAAD("olivebranch.planSection|1|$ownerUid|$section".toByteArray(Charsets.UTF_8))
            doFinal(payload, IV_BYTES, payload.size - IV_BYTES)
        }
        String(plain, Charsets.UTF_8)
    }.getOrNull()
}
