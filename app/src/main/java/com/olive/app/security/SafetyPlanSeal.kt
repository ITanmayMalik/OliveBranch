// Encrypted safety plan text (issue #32), used for plan sections and for the copy sent with SOS.
// Same format as web SafetyPlanSeal.ts.
package com.olive.app.security

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** One account that may open sealed text, with its public account key. */
internal data class SealReader(val uid: String, val keyId: String, val epoch: Long, val publicKey: String)

internal object SafetyPlanSeal {
    private const val PREFIX = "{\"oliveSealed\":1,"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun isSealed(value: String) = value.startsWith(PREFIX)

    private fun aad(ownerUid: String, section: String) =
        "olivebranch.planSection|1|$ownerUid|$section".toByteArray(Charsets.UTF_8)

    /**
     * Encrypts text under a new key, with one copy of that key for each reader. A reader whose key is unusable is
     * left out. Fails when nobody is left who could open the text.
     */
    fun seal(text: String, ownerUid: String, section: String, readers: List<SealReader>): String {
        val key = EncryptionUtils.generateSymmetricKey()
        val keys = JSONObject()
        readers.forEach { reader ->
            runCatching {
                AccountKeysetWrappedKey(
                    reader.keyId, reader.epoch, "RSA-OAEP-256",
                    KeyManager.wrapForAccountKeyset(key, KeyManager.decodePublicKey(reader.publicKey)),
                ).toJson()
            }.getOrNull()?.let { keys.put(reader.uid, it) }
        }
        check(keys.length() > 0) { "Nobody can open this text" }
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val encrypted = Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            updateAAD(aad(ownerUid, section))
            doFinal(text.toByteArray(Charsets.UTF_8))
        }
        val payload = Base64.getEncoder().encodeToString(iv + encrypted)
        // The server recognizes this exact start, so it is written by hand.
        return "$PREFIX\"payload\":${JSONObject.quote(payload)},\"keys\":$keys}"
    }

    /** The section text, or null when this account has no key for it or the value is damaged. */
    fun open(value: String, ownerUid: String, section: String, keyset: UnlockedAccountKeyset): String? = runCatching {
        require(isSealed(value)) { "Not an encrypted section" }
        val envelope = JSONObject(value)
        // Each reader has a copy of the content key, named by account.
        val wrapped = envelope.getJSONObject("keys").getJSONObject(keyset.accountId)
        val key = AccountKeysetWrappedKey.fromJson(wrapped).unwrap(keyset)
        val payload = Base64.getDecoder().decode(envelope.getString("payload"))
        // Empty text is exactly the IV and the tag.
        require(payload.size >= IV_BYTES + TAG_BITS / 8) { "Encrypted section is damaged" }
        val plain = Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES))
            updateAAD(aad(ownerUid, section))
            doFinal(payload, IV_BYTES, payload.size - IV_BYTES)
        }
        String(plain, Charsets.UTF_8)
    }.getOrNull()
}
