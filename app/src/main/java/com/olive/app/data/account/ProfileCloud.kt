// Reads and writes accounts/{uid}/profile.json, whose private fields are always encrypted (issue #32).
package com.olive.app.data.account

import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import com.olive.app.security.UnlockedAccountKeyset
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

private const val MAX_STORED_PROFILE_BYTES = 64 * 1024

internal data class StoredProfile(val profile: UserProfile, val generation: String?)

internal class ProfileCloud(
    private val reference: StorageReference,
    private val uid: String,
    private val keys: suspend (String) -> UnlockedAccountKeyset?,
) {
    /** The profile as the account holds it now, or null when there is none. */
    suspend fun read(): StoredProfile? = try {
        // The version is read first: a change in between then makes the upload fail instead of being lost.
        val metadata = reference.metadata.await()
        val bytes = reference.getBytes(MAX_STORED_PROFILE_BYTES.toLong()).await()
        try {
            StoredProfile(
                UserProfile.fromJson(JSONObject(String(bytes, Charsets.UTF_8))).copy(triggerHash = ""),
                metadata.generation,
            )
        } finally {
            bytes.fill(0)
        }
    } catch (error: StorageException) {
        if (error.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND) null else throw error
    }

    private suspend fun upload(profile: UserProfile, mark: String, generation: String?) {
        // Pretty JSON stays structured for the app while remaining easy to inspect in Firebase Storage.
        val bytes = profile.toJson().toString(2).toByteArray(Charsets.UTF_8)
        check(bytes.size <= MAX_STORED_PROFILE_BYTES) { "Profile is too large" }
        val metadata = StorageMetadata.Builder().setContentType("application/json")
        metadata.setCustomMetadata("sealed", mark)
        // The storage rules refuse the upload when the account holds a newer version.
        generation?.let { metadata.setCustomMetadata("baseGeneration", it) }
        try {
            reference.putBytes(bytes, metadata.build()).await()
        } finally {
            bytes.fill(0)
        }
    }

    suspend fun save(next: UserProfile) {
        val current = read()
        val (stored, mark) = prepareProfile(next, current?.profile, uid, keys(uid))
        upload(stored, mark, current?.generation)
    }

    /** The form a settings history record is uploaded in. */
    suspend fun historyUpload(json: String): String {
        // A record without private values needs no keys. One with them is never uploaded readable.
        if (!hasPrivateValues(json)) return json
        val keyset = keys(uid) ?: throw PrivateEntryLockedException()
        return sealHistory(json, uid, keyset) ?: json
    }

    /** Opens downloaded history records. */
    suspend fun historyDownloads(records: List<Pair<StorageReference, String>>): List<String> {
        if (records.none { hasSealedHistory(it.second) }) return records.map { it.second }
        val keyset = keys(uid)
        return records.map { openHistory(it.second, uid, keyset) }
    }
}
