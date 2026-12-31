// Remembers the public account key of everyone a plan was encrypted for, and notices when the server hands out a
// different one (issue #32). Kept only on this phone. The website follows the same rules in KeyPins.ts.
package com.olive.app.data.safety

import android.content.Context
import com.google.firebase.FirebaseApp
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** A new key waiting for the person to accept it. */
internal data class KeyChange(val uid: String, val publicKey: String)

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
}

private fun SealReader.toJson() = JSONObject().put("keyId", keyId).put("epoch", epoch).put("publicKey", publicKey)

private fun JSONObject.toReader(uid: String) =
    SealReader(uid, getString("keyId"), getLong("epoch"), getString("publicKey"))

/** @param read Stored pins of one account. @param write Saves them. */
internal class KeyPins(private val read: (String) -> String?, private val write: (String, String) -> Unit) {
    private fun load(viewer: String) = runCatching { JSONObject(read(viewer) ?: "{}") }.getOrDefault(JSONObject())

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
                val known = pin?.let { runCatching { it.toReader(server.uid) }.getOrNull() }
                val ownReset = server.uid == viewer && known != null && known.keyId != server.keyId &&
                    own?.keyId == server.keyId && own.epoch == server.epoch
                if (known == null || known.publicKey == server.publicKey || ownReset) {
                    if (known != server || pin.has(PENDING)) pins.put(server.uid, server.toJson())
                    server
                } else {
                    val pending = pin.optJSONObject(PENDING)
                    if (pending?.optString("publicKey") != server.publicKey) pin.put(PENDING, server.toJson())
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
        val pins = load(viewer)
        pins.keys().asSequence().mapNotNull { uid ->
            pins.optJSONObject(uid)?.optJSONObject(PENDING)?.let { KeyChange(uid, it.optString("publicKey")) }
        }.sortedBy { it.uid }.toList()
    }

    /** Trusts the new key the person was shown. A key that changed again since then is asked about again. */
    fun accept(viewer: String, change: KeyChange) = synchronized(lock) {
        val pins = load(viewer)
        val pending = pins.optJSONObject(change.uid)?.optJSONObject(PENDING)
        if (pending != null && pending.optString("publicKey") == change.publicKey) {
            save(viewer, pins.put(change.uid, pending))
        }
    }

    companion object {
        private const val PENDING = "pending"
        private val lock = Any()
        private val changes = MutableStateFlow(0)

        /** Counts changes to any pin, so screens and upkeep look again. */
        val revision: StateFlow<Int> = changes
    }
}

/** Used when the app's storage cannot be reached, so a change is still noticed until the process ends. */
private val memoryPins = ConcurrentHashMap<String, String>()

/** The pins of this phone. They stay after signing out, so a key swapped meanwhile is still noticed. */
internal fun appKeyPins(context: Context? = null): KeyPins {
    val preferences = runCatching {
        (context ?: FirebaseApp.getInstance().applicationContext)
            .getSharedPreferences("key_pins", Context.MODE_PRIVATE)
    }.getOrNull() ?: return KeyPins(memoryPins::get) { viewer, value -> memoryPins[viewer] = value }
    return KeyPins({ preferences.getString(it, null) }) { viewer, value ->
        preferences.edit().putString(viewer, value).apply()
    }
}
