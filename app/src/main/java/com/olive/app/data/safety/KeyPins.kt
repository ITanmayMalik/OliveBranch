// Remembers the public account key of everyone a plan was encrypted for, and notices when the server hands out a
// different one (issue #32). Kept only on this phone. The website follows the same rules in KeyPins.ts.
package com.olive.app.data.safety

import android.content.Context
import com.google.firebase.FirebaseApp
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.json.JSONObject

/** A new key waiting for the person to accept it. */
internal typealias KeyChange = SealReader

/**
 * The readers plan text may be encrypted for. A reader in [changed] is in [readers] with the remembered key, and
 * [changed] holds the key the server gave.
 */
internal data class PinnedReaders(val readers: List<SealReader>, val changed: Map<String, SealReader>) {
    /**
     * Whether a section is wrapped for exactly these readers. A wrapper for a changed key that was accepted on
     * another device is left alone, so devices do not undo each other.
     */
    fun covers(sealedFor: List<String>): Boolean = sealedFor.size == readers.size && readers.all { reader ->
        listOfNotNull(reader, changed[reader.uid]).any { "${it.uid}:${it.keyId}:${it.epoch}" in sealedFor }
    }

    /** Explicit edits may use remembered keys. Background conversion still waits for acceptance. */
    fun canSealEdits(complete: Boolean): Boolean {
        check(complete || changed.isEmpty()) { "Missing encryption key. Nothing was saved." }
        return complete
    }
}

private fun SealReader.toJson() = JSONObject().put("keyId", keyId).put("epoch", epoch).put("publicKey", publicKey)

private fun JSONObject.toReader(uid: String): SealReader {
    val epoch = get("epoch")
    require(epoch is Int || epoch is Long)
    return SealReader(uid, get("keyId") as String, getLong("epoch"), get("publicKey") as String).also {
        require(it.keyId.isNotBlank() && it.epoch > 0 && it.publicKey.isNotBlank())
    }
}

private fun UnlockedAccountKeyset.matches(reader: SealReader): Boolean {
    if (accountId != reader.uid || keyId != reader.keyId || epoch != reader.epoch) return false
    val rsa = publicKey as? RSAPublicKey ?: return false
    return rsa.modulus == (privateKey as? RSAPrivateKey)?.modulus &&
        Base64.getEncoder().encodeToString(publicKey.encoded) == reader.publicKey
}

/** @param read Stored pins of one account. @param write Saves them. */
internal class KeyPins(private val read: (String) -> String?, private val write: (String, String) -> Unit) {
    private fun load(viewer: String): JSONObject {
        val raw = read(viewer) ?: return JSONObject()
        // Android's JSONObject accepts truncated or trailing data. Require a complete JSON object.
        val pins = JSONObject(Json.parseToJsonElement(raw).jsonObject.toString())
        pins.keys().forEach { uid ->
            val pin = pins.getJSONObject(uid)
            pin.toReader(uid)
            if (pin.has(PENDING)) pin.getJSONObject(PENDING).toReader(uid)
        }
        return pins
    }

    suspend fun forPlan(
        viewer: String,
        readers: List<SealReader>,
        unlocked: UnlockedAccountKeyset?,
        keys: suspend () -> UnlockedAccountKeyset?,
    ): PinnedReaders {
        val own = unlocked ?: if (needsOwnCheck(viewer, readers)) keys() else null
        val pinned = apply(viewer, readers, own)
        val self = pinned.readers.find { it.uid == viewer }
        if (self != null) check(own?.matches(self) != false) { "Encryption key does not match this account." }
        return pinned
    }

    private fun needsOwnCheck(viewer: String, readers: List<SealReader>): Boolean = synchronized(lock) {
        val server = readers.find { it.uid == viewer } ?: return@synchronized false
        val known = load(viewer).optJSONObject(viewer)?.toReader(viewer)
        known != null && known != server
    }

    private fun save(viewer: String, pins: JSONObject) {
        write(viewer, pins.toString())
        changes.update { it + 1 }
    }

    /**
     * Compares keys from the server with the remembered ones, remembering each the first time.
     *
     * @param own This account's unlocked keys. A new key of one's own that they already hold needs no question.
     */
    fun apply(viewer: String, readers: List<SealReader>, own: UnlockedAccountKeyset? = null): PinnedReaders =
        synchronized(lock) {
            val pins = load(viewer)
            val before = pins.toString()
            val changed = mutableMapOf<String, SealReader>()
            val usable = readers.map { server ->
                val pin = pins.optJSONObject(server.uid)
                val known = pin?.toReader(server.uid)
                val ownReset = server.uid == viewer && known != server && own?.matches(server) == true
                if (known == null || known == server || ownReset) {
                    if (known != server || pin.has(PENDING)) pins.put(server.uid, server.toJson())
                    server
                } else {
                    val pending = pin.optJSONObject(PENDING)
                    if (pending?.toReader(server.uid) != server) pin.put(PENDING, server.toJson())
                    changed[server.uid] = server
                    known
                }
            }
            if (pins.toString() != before) save(viewer, pins)
            PinnedReaders(usable, changed)
        }

    /**
     * For the copy sent with SOS: records the administrators' keys and any change. The copy still goes to the keys
     * the server gave, because an administrator must be able to open it. Never throws.
     */
    fun note(viewer: String, recipients: List<SealReader>) {
        runCatching { apply(viewer, recipients) }
    }

    /** The keys waiting for the person to accept them. */
    fun pending(viewer: String): List<KeyChange> = synchronized(lock) {
        val pins = runCatching { load(viewer) }.getOrNull() ?: return@synchronized emptyList()
        pins.keys().asSequence().mapNotNull { uid ->
            pins.getJSONObject(uid).optJSONObject(PENDING)?.toReader(uid)
        }.sortedBy { it.uid }.toList()
    }

    /** Accept only the exact key and metadata shown, and keep the warning on storage failure. */
    fun accept(viewer: String, change: KeyChange): Boolean = synchronized(lock) {
        runCatching {
            val pins = load(viewer)
            val pending = pins.optJSONObject(change.uid)?.optJSONObject(PENDING)
            if (pending?.toReader(change.uid) != change) return@runCatching false
            save(viewer, pins.put(change.uid, pending))
            true
        }.getOrDefault(false)
    }

    companion object {
        fun purge(context: Context, viewer: String) = synchronized(lock) {
            context.getSharedPreferences("key_pins", Context.MODE_PRIVATE).edit().remove(viewer).apply()
            changes.update { it + 1 }
        }

        private const val PENDING = "pending"
        private val lock = Any()
        private val changes = MutableStateFlow(0)

        /** Counts changes to any pin, so screens and upkeep look again. */
        val revision: StateFlow<Int> = changes
    }
}

/** Keep pins across sign-out. A storage failure must never look like a first visit. */
internal fun appKeyPins(context: Context? = null): KeyPins {
    val preferences by lazy {
        (context ?: FirebaseApp.getInstance().applicationContext)
            .getSharedPreferences("key_pins", Context.MODE_PRIVATE)
    }
    return KeyPins({ preferences.getString(it, null) }) { viewer, value ->
        preferences.edit().putString(viewer, value).apply()
    }
}
