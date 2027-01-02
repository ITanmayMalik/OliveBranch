// Reads and writes accounts/{uid}/profile.json, encrypting its private fields when switched on (issue #32).
package com.olive.app.data.account

import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import com.olive.app.security.UnlockedAccountKeyset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private const val SWITCH_TIMEOUT_MS = 5_000L
private const val MAX_STORED_PROFILE_BYTES = 64 * 1024

/** Null when the server cannot be asked. Writers then keep whatever form the data already has. */
internal suspend fun encryptionSwitches(functions: FirebaseFunctions): EncryptionSwitches? = try {
    withTimeoutOrNull(SWITCH_TIMEOUT_MS) {
        val data = functions.getHttpsCallable("encryptionSwitches").call(emptyMap<String, Any>()).await().data as Map<*, *>
        EncryptionSwitches(
            encryptProfiles = data["encryptProfiles"] == true,
            encryptPlans = data["encryptPlans"] == true,
            cleanupReadable = data["cleanupReadable"] == true,
            refuseReadable = data["refuseReadable"] == true,
            now = (data["now"] as? Number)?.toLong() ?: System.currentTimeMillis(),
        )
    }
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    null
}

internal data class StoredProfile(val profile: UserProfile, val mark: String?, val generation: String?)

internal class ProfileCloud(
    private val reference: StorageReference,
    private val functions: FirebaseFunctions,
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
                metadata.getCustomMetadata("sealed"), metadata.generation,
            )
        } finally {
            bytes.fill(0)
        }
    } catch (error: StorageException) {
        if (error.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND) null else throw error
    }

    private suspend fun upload(profile: UserProfile, mark: String?, generation: String?) {
        // Pretty JSON stays structured for the app while remaining easy to inspect in Firebase Storage.
        val bytes = profile.toJson().toString(2).toByteArray(Charsets.UTF_8)
        check(bytes.size <= MAX_STORED_PROFILE_BYTES) { "Profile is too large" }
        val metadata = StorageMetadata.Builder().setContentType("application/json")
        mark?.let { metadata.setCustomMetadata("sealed", it) }
        // The storage rules refuse the upload when the account holds a newer version.
        generation?.let { metadata.setCustomMetadata("baseGeneration", it) }
        try {
            reference.putBytes(bytes, metadata.build()).await()
        } finally {
            bytes.fill(0)
        }
    }

    /**
     * Saves [next] over [current], then downloads it again and opens it. Only a copy that opened to the same details
     * is marked verified, which starts the wait before the readable fields may be removed.
     */
    suspend fun write(next: UserProfile, current: StoredProfile?, switches: EncryptionSwitches?) {
        val keyset = keys(uid)
        val (stored, mark) = prepareProfile(
            next, current?.profile, current?.mark, uid, switches, keyset,
        )
        upload(stored, mark, current?.generation)
        if (switches?.encryptProfiles != true || keyset == null || !stored.awaitsVerification()) return
        try {
            val saved = read() ?: return
            val verified = verifiedCopy(saved.profile, next, uid, keyset, switches.now) ?: return
            upload(verified, mark, saved.generation)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // The profile is saved. It is verified the next time.
        }
    }

    suspend fun save(next: UserProfile) = write(next, read(), encryptionSwitches(functions))

    /** The form a settings history record is uploaded in. */
    suspend fun historyUpload(json: String): String {
        // A record without private values needs no keys. One with them is never uploaded readable.
        if (!hasPrivateValues(json)) return json
        val keyset = keys(uid) ?: throw PrivateEntryLockedException()
        return sealHistory(json, uid, keyset) ?: json
    }

    /**
     * Opens downloaded history records. Once the profile's readable fields are removed and cleanup is on, older
     * records that still hold readable values are sealed too.
     */
    suspend fun historyDownloads(records: List<Pair<StorageReference, String>>): List<String> {
        val sealed = records.any { hasSealedHistory(it.second) }
        if (!sealed && records.none { it.second.contains("\"changes\"") }) return records.map { it.second }
        val keyset = keys(uid)
        if (keyset != null) runCatching { cleanHistory(records, keyset) }
            .onFailure { if (it is CancellationException) throw it }
        return records.map { openHistory(it.second, uid, keyset) }
    }

    private suspend fun cleanHistory(records: List<Pair<StorageReference, String>>, keyset: UnlockedAccountKeyset) {
        val switches = encryptionSwitches(functions) ?: return
        if (!switches.encryptProfiles || !switches.cleanupReadable) return
        if (read()?.profile?.privateCleaned() != true) return
        records.forEach { (reference, json) ->
            val next = sealHistory(json, uid, keyset) ?: return@forEach
            reference.putBytes(
                next.toByteArray(Charsets.UTF_8),
                StorageMetadata.Builder().setContentType("application/json").build(),
            ).await()
        }
    }

    /** Converts, verifies or cleans an existing profile. Failing changes nothing and is tried again later. */
    suspend fun upkeep() {
        try {
            val keyset = keys(uid) ?: return
            val switches = encryptionSwitches(functions) ?: return
            if (!switches.encryptProfiles) return
            val current = read() ?: return
            if (!needsUpkeep(current.profile, current.mark, uid, switches, keyset)) return
            val opened = openProfile(current.profile, uid, keyset)
            if (!opened.privateLocked) write(opened, current, switches)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Tried again the next time the profile is read.
        }
    }
}
