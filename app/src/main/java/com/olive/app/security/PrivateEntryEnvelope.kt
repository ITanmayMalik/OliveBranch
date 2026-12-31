// Encrypted private notes and incident reports (issue #32). Same format as web PrivateEntryStore.ts.
package com.olive.app.security

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal object PrivateEntryEnvelope {
    private const val FORMAT = "olivebranch.privateEntry"
    private const val VERSION = 1
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private fun aad(accountId: String, entryId: String) =
        "$FORMAT|$VERSION|$accountId|$entryId".toByteArray(Charsets.UTF_8)

    /** Encrypts the whole entry with a new content key wrapped for the account keyset. */
    fun seal(plain: ByteArray, accountId: String, entryId: String, keyset: UnlockedAccountKeyset): ByteArray {
        require(keyset.accountId == accountId) { "Account keyset belongs to another account" }
        val key = EncryptionUtils.generateSymmetricKey()
        val iv = ByteArray(IV_BYTES).also(SecureRandom()::nextBytes)
        val sealed = Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            updateAAD(aad(accountId, entryId))
            doFinal(plain)
        }
        val wrapped = AccountKeysetWrappedKey(
            keyset.keyId, keyset.epoch, "RSA-OAEP-256",
            KeyManager.wrapForAccountKeyset(key, keyset.publicKey),
        )
        return JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("accountId", accountId).put("entryId", entryId)
            .put("key", wrapped.toJson())
            .put("payload", Base64.getEncoder().encodeToString(iv + sealed))
            .toString().toByteArray(Charsets.UTF_8)
    }

    /** Throws for another account or entry, an unknown version, a wrong key or damaged bytes. */
    fun open(bytes: ByteArray, accountId: String, entryId: String, keyset: UnlockedAccountKeyset): ByteArray {
        val envelope = JSONObject(String(bytes, Charsets.UTF_8))
        require(
            envelope.getString("format") == FORMAT && envelope.getInt("version") == VERSION &&
                envelope.getString("accountId") == accountId && envelope.getString("entryId") == entryId,
        ) { "Unsupported encrypted entry" }
        val key = AccountKeysetWrappedKey.fromJson(envelope.getJSONObject("key")).unwrap(keyset)
        val payload = Base64.getDecoder().decode(envelope.getString("payload"))
        require(payload.size > IV_BYTES + TAG_BITS / 8) { "Encrypted entry is damaged" }
        return Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES))
            updateAAD(aad(accountId, entryId))
            doFinal(payload, IV_BYTES, payload.size - IV_BYTES)
        }
    }
}
