// Stores private notes and incident reports as ciphertext (issue #32).
package com.olive.app.data.account

import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import com.olive.app.security.AccountKeysetLocalStore
import com.olive.app.security.AccountRecoveryKeyDeviceProtector
import com.olive.app.security.AccountRecoveryKeyDeviceRecord
import com.olive.app.security.PrivateEntryEnvelope
import com.olive.app.security.UnlockedAccountKeyset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The entry has an encrypted copy, so it cannot be changed until the account keys are unlocked. */
class PrivateEntryLockedException : Exception("Unlock encrypted notes with your account password first.")

/**
 * The account keys, only when password recovery is enrolled and this phone can open them without
 * asking. Encrypting to a key that only this phone holds would lose notes at sign-out.
 */
internal fun privateEntryKeys(
    local: AccountKeysetLocalStore,
    remote: AccountKeysetRepository,
): suspend (String) -> UnlockedAccountKeyset? = { uid ->
    try {
        withContext(Dispatchers.IO) {
            val record = local.read(uid)?.deviceRecord
            if (record == null || record.version != AccountRecoveryKeyDeviceRecord.VERSION_APP_MANAGED ||
                !remote.isPasswordRecoveryEnrolled(uid)
            ) null
            else remote.fetch(uid)?.unlock(uid, AccountRecoveryKeyDeviceProtector().unlock(record))
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}

internal class PrivateEntryCloudStore(
    private val storage: FirebaseStorage,
    private val keys: suspend (String) -> UnlockedAccountKeyset?,
) {
    private fun folder(uid: String, name: String) = storage.reference.child("accounts/$uid/$name")
    private fun legacy(uid: String) = folder(uid, "history/private_entries")
    private fun encrypted(uid: String) = folder(uid, "encrypted_entries")

    /**
     * Saves one entry. Without unlocked keys a new entry is saved in the readable form used before and
     * converted later, so a failed enrolment never stops a note from being saved.
     */
    suspend fun save(uid: String, id: String, json: String) {
        val name = "$id.json"
        val entry = PrivateEntry.fromJson(JSONObject(json))
        val plain = entry.toJson().toString(2).toByteArray(Charsets.UTF_8)
        require(plain.size <= MAX_PLAIN_BYTES) { "Entry is too large" }
        val keyset = keys(uid)
        if (keyset == null) {
            if (exists(encrypted(uid).child(name))) throw PrivateEntryLockedException()
            put(legacy(uid).child(name), plain)
            return
        }
        writeVerified(uid, id, plain, keyset)
        // A permanent deletion must also clear the text from a readable copy that still exists.
        if (entry.purgedAt != null && exists(legacy(uid).child(name))) put(legacy(uid).child(name), plain)
    }

    /**
     * Reads readable and encrypted copies, merged per entry. Readable entries are converted while the
     * keys are unlocked. The readable file is never deleted here; a receipt names the verified version.
     */
    suspend fun load(uid: String): List<HistoryRecord> {
        val old = legacy(uid).listAll().await().items.associateBy { it.name }
        val sealed = encrypted(uid).listAll().await().items.associateBy { it.name }
        val receipts = folder(uid, "entry_receipts").listAll().await().items.map { it.name }.toSet()
        val keyset = keys(uid)
        return (old.keys + sealed.keys).mapNotNull { name ->
            val id = name.removeSuffix(".json")
            // Taken before the bytes, so a later change to the readable file never gets this receipt.
            val generation = if (keyset == null) null else old[name]?.metadata?.await()?.generation
            val readable = old[name]?.let { parse(it.getBytes(MAX_PLAIN_BYTES).await()) }
            var opened: PrivateEntry? = null
            val copy = sealed[name]
            if (copy != null) {
                opened = keyset?.let { keys ->
                    runCatching {
                        parse(PrivateEntryEnvelope.open(copy.getBytes(MAX_SEALED_BYTES).await(), uid, id, keys))
                    }.getOrNull()
                }
                // Never overwrite a copy that cannot be read here.
                if (opened == null) return@mapNotNull readable?.let { record(id, it) }
            }
            val entry = newest(readable, opened) ?: return@mapNotNull null
            if (keyset != null && generation != null && readable != null && entry.id == id) {
                try {
                    if (opened == null || opened.toJson().toString() != entry.toJson().toString()) {
                        writeVerified(uid, id, entry.toJson().toString(2).toByteArray(Charsets.UTF_8), keyset)
                    }
                    val receipt = "$id.$generation.json"
                    if (receipt !in receipts) {
                        put(folder(uid, "entry_receipts").child(receipt), "{}".toByteArray())
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Conversion is tried again on the next load. The readable copy stays.
                }
            }
            record(id, entry)
        }
    }

    private fun record(id: String, entry: PrivateEntry) =
        HistoryRecord("private_entries", id, entry.toJson().toString(2))

    private fun parse(bytes: ByteArray): PrivateEntry? =
        runCatching { PrivateEntry.fromJson(JSONObject(String(bytes, Charsets.UTF_8))) }.getOrNull()

    /** A permanent deletion wins, then the later change. Edit history from both copies is kept. */
    private fun newest(a: PrivateEntry?, b: PrivateEntry?): PrivateEntry? {
        if (a == null || b == null) return a ?: b
        val latest = when {
            a.purgedAt != null -> a
            b.purgedAt != null -> b
            a.updatedAt > b.updatedAt -> a
            else -> b
        }
        if (latest.purgedAt != null) return latest
        return latest.copy(edits = (a.edits + b.edits).associateBy { it.id }.values.sortedBy { it.timestamp })
    }

    /** Uploads ciphertext, downloads it again and decrypts it. */
    private suspend fun writeVerified(uid: String, id: String, plain: ByteArray, keyset: UnlockedAccountKeyset) {
        val reference = encrypted(uid).child("$id.json")
        put(reference, PrivateEntryEnvelope.seal(plain, uid, id, keyset))
        val stored = reference.getBytes(MAX_SEALED_BYTES).await()
        check(PrivateEntryEnvelope.open(stored, uid, id, keyset).contentEquals(plain)) {
            "The encrypted copy could not be verified"
        }
    }

    private suspend fun exists(reference: StorageReference): Boolean = try {
        reference.metadata.await()
        true
    } catch (error: StorageException) {
        if (error.errorCode != StorageException.ERROR_OBJECT_NOT_FOUND) throw error
        false
    }

    private suspend fun put(reference: StorageReference, bytes: ByteArray) {
        reference.putBytes(bytes, StorageMetadata.Builder().setContentType("application/json").build()).await()
    }

    private companion object {
        const val MAX_PLAIN_BYTES = 5L * 1024L * 1024L
        const val MAX_SEALED_BYTES = 8L * 1024L * 1024L
    }
}
