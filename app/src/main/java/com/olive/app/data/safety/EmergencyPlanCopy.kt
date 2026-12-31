// Safe app users and administrators: the encrypted copy of the safety plan that goes with SOS. Same format as web
// EmergencyPlanCopy.ts. It is sent by its own background work, so it can never delay or fail the alert.
package com.olive.app.data.safety

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.olive.app.data.sync.LockedAccounts
import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private fun sectionName(emergencyId: String) = "emergency_$emergencyId"

private fun functions() = FirebaseFunctions.getInstance("northamerica-northeast1")

/** The plan text to copy, and whether every section of it could be read. */
internal data class PlanCopyContent(val json: String, val complete: Boolean)

/**
 * Puts the server plan and this phone's unsent edits together. A section that cannot be opened is named, so it is
 * never taken for an empty one.
 *
 * @param remote Plan as the server holds it, already opened.
 * @param local Draft saved on this phone.
 */
internal fun emergencyPlanCopy(remote: SafetyPlan?, local: SafetyPlan?): PlanCopyContent {
    val unsent = local?.fields.orEmpty().filterValues { it.mutationId != null && !it.locked }
    val all = remote?.fields.orEmpty() + unsent
    val fields = JSONObject()
    val conflicts = JSONObject()
    val locked = linkedSetOf<String>()
    all.forEach { (key, field) ->
        if (field.locked) locked += key else if (field.value.isNotEmpty()) fields.put(key, field.value)
    }
    // A newer text that cannot be opened is named, also when an unsent edit of the section is copied.
    unsent.forEach { (key, draft) ->
        val saved = remote?.fields?.get(key)
        if (saved != null && saved.locked && saved.revision > draft.revision) locked += key
    }
    remote?.pendingConflicts.orEmpty().forEach { (key, proposal) ->
        // An encrypted version that cannot be opened arrives without text.
        if (proposal.value.isEmpty()) locked += key else conflicts.put(key, proposal.value)
    }
    val json = JSONObject().put("fields", fields).put("conflicts", conflicts).put("locked", JSONArray(locked.toList()))
    return PlanCopyContent(json.toString(), locked.isEmpty())
}

private fun sealReaders(rows: Any?): List<SealReader> = (rows as? List<*>).orEmpty().mapNotNull { row ->
    val recipient = row as? Map<*, *> ?: return@mapNotNull null
    val keyset = recipient["accountKeyset"] as? Map<*, *> ?: return@mapNotNull null
    SealReader(
        recipient["uid"] as? String ?: return@mapNotNull null,
        keyset["keyId"] as? String ?: return@mapNotNull null,
        (keyset["epoch"] as? Number)?.toLong() ?: return@mapNotNull null,
        keyset["publicKey"] as? String ?: return@mapNotNull null,
    )
}

/** Sends the copy for one alert. False when it should be tried again. */
private suspend fun sendPlanCopy(context: Context, owner: String, emergencyId: String): Boolean {
    val share = functions().getHttpsCallable("emergencyPlanShare")
    val answer = share.call(mapOf("id" to emergencyId)).await().data as? Map<*, *> ?: return false
    // Resolved already, or the server no longer asks for copies.
    if (answer["closed"] == true || answer["off"] == true) return true
    val content = withContext(Dispatchers.IO) {
        emergencyPlanCopy(SafetyPlanRepository().get(owner), SafetyPlanStore(context, false).read(owner, owner))
    }
    val recipients = sealReaders(answer["recipients"])
    appKeyPins(context).note(owner, recipients)
    val value = SafetyPlanSeal.seal(content.json, owner, sectionName(emergencyId), recipients)
    share.call(mapOf("id" to emergencyId, "value" to value, "complete" to content.complete)).await()
    return content.complete
}

/** Retries until the copy arrived, also after the app was closed or the phone restarted. */
internal class EmergencyPlanCopyWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.success()
        val owner = inputData.getString(KEY_OWNER) ?: return Result.success()
        val again = if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
        val user = FirebaseAuth.getInstance().currentUser
        // A locked account was signed out by the server and can be restored.
        if (user == null && LockedAccounts.isLocked(applicationContext, owner)) return again
        // Never send one person's plan from another account.
        if (user?.uid != owner) return Result.success()
        return try {
            if (sendPlanCopy(applicationContext, owner, id)) Result.success() else again
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            again
        }
    }

    companion object {
        private const val TAG = "olive_plan_copy"
        private const val KEY_ID = "id"
        private const val KEY_OWNER = "owner"
        private const val MAX_ATTEMPTS = 30
        private const val RETRY_SECONDS = 30L

        fun enqueue(context: Context, owner: String, emergencyId: String) {
            val request = OneTimeWorkRequestBuilder<EmergencyPlanCopyWorker>()
                .setInputData(workDataOf(KEY_ID to emergencyId, KEY_OWNER to owner))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_SECONDS, TimeUnit.SECONDS)
                .addTag(TAG)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("${TAG}_$emergencyId", ExistingWorkPolicy.KEEP, request)
        }

        fun forget(context: Context) {
            WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
        }
    }
}

/** One section of an opened copy. */
internal data class PlanCopySection(val key: String, val text: String, val otherVersion: Boolean)

/** A copy opened by an administrator. [locked] sections could not be read by the sending phone. */
internal data class OpenedPlanCopy(val sections: List<PlanCopySection>, val locked: List<String>, val savedAt: Long)

private fun copySections(values: JSONObject?, otherVersion: Boolean): List<PlanCopySection> =
    values?.keys()?.asSequence().orEmpty().mapNotNull { key ->
        safetyChecklistPreview(checkNotNull(values).getString(key)).takeIf { it.isNotBlank() }
            ?.let { PlanCopySection(key, it, otherVersion) }
    }.toList()

/** Reads the text of an opened copy. */
internal fun readPlanCopy(json: String, savedAt: Long): OpenedPlanCopy {
    val copy = JSONObject(json)
    val locked = copy.optJSONArray("locked")
    return OpenedPlanCopy(
        copySections(copy.optJSONObject("fields"), false) + copySections(copy.optJSONObject("conflicts"), true),
        (0 until (locked?.length() ?: 0)).map { checkNotNull(locked).getString(it) },
        savedAt,
    )
}

/**
 * Administrators: opens the copy for an open emergency. The server records that it was opened.
 *
 * @param keys Finds the keys of the signed in account.
 */
internal suspend fun openEmergencyPlanCopy(
    emergencyId: String,
    keys: suspend () -> UnlockedAccountKeyset? = ::signedInKeys,
): OpenedPlanCopy {
    val answer = functions().callJsonObject("emergencyPlanCopy", mapOf("id" to emergencyId))
    val keyset = checkNotNull(keys()) { "Encrypted access is locked" }
    val text = checkNotNull(
        SafetyPlanSeal.open(answer.getString("value"), answer.getString("ownerUid"), sectionName(emergencyId), keyset),
    ) { "This copy cannot be opened on this phone" }
    return readPlanCopy(text, answer.getLong("savedAt"))
}
