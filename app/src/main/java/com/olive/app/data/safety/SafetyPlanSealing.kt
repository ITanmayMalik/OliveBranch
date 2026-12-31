// Safe app users and support staff, encrypts safety plan sections before they are saved (issue #32).
// The website follows the same rules in SafetyPlanSealing.ts and SafetyPlanWriter.ts.
package com.olive.app.data.safety

import android.os.SystemClock
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctions
import com.olive.app.data.account.encryptionSwitches
import com.olive.app.security.KeyManager
import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

private const val SWITCH_CACHE_MS = 5 * 60_000L
private const val MERGE_ATTEMPTS = 3
private const val MAX_PUBLISHED_ATTACHMENTS = 400

/**
 * The owner, the safe contacts it is shared with and whoever is assigned to an open consultation.
 * Staff and administrators are told the accounts by the server, because their view leaves out the contacts.
 */
internal fun planReaderUids(plan: SafetyPlan): List<String> = plan.readerUids.ifEmpty {
    val assigned = if (plan.consultationRequested) listOf(plan.staffUid, plan.adminUid) else emptyList()
    (listOf(plan.ownerUid) + plan.safeContactUids + assigned).filter(String::isNotEmpty).distinct()
}

/** The accounts and account keys an encrypted value was wrapped for, as comparable names. */
internal fun sealedForNames(value: String): List<String> = runCatching {
    val keys = JSONObject(value).getJSONObject("keys")
    keys.keys().asSequence().map { uid ->
        val wrapped = keys.getJSONObject(uid)
        "$uid:${wrapped.getString("keyId")}:${wrapped.getLong("epoch")}"
    }.sorted().toList()
}.getOrDefault(emptyList())

private fun List<SealReader>.names() = map { "${it.uid}:${it.keyId}:${it.epoch}" }.sorted()

/** Whether a reader was added or removed since a section was encrypted. */
internal fun SafetyPlan.hasNewReaders(): Boolean {
    val wanted = planReaderUids(this).toSet()
    return fields.values.any { field ->
        field.sealed && !field.locked && field.sealedFor.map { it.substringBefore(':') }.toSet() != wanted
    }
}

/** The encrypted value, with the two things the server needs but cannot read from it. */
private fun sealedChange(ownerUid: String, key: String, text: String, readers: List<SealReader>): Map<String, Any> {
    val items = readSafetyChecklist(text)
    return buildMap {
        put("value", SafetyPlanSeal.seal(text, ownerUid, key, readers))
        put("empty", items.isEmpty())
        // This phone merges a conflict itself, so the server keeps no proposal for it.
        put("deviceMerges", true)
        if (key.endsWith("_documents")) put(
            "attachmentIds",
            items.flatMap { it.attachmentIds - it.excludedAttachmentIds.toSet() }.distinct()
                .take(MAX_PUBLISHED_ATTACHMENTS),
        )
    }
}

private data class PlanReaders(val keyed: List<SealReader>, val complete: Boolean, val ownerCanOpen: Boolean)

/** What outlives one repository: the switch answer, and what the owner's last upkeep already covered. */
internal class SafetyPlanSealingState {
    val upkeep = Mutex()
    val checkedOwners = mutableSetOf<String>()
    @Volatile var lastSeen = ""
    @Volatile var cachedSwitch: Pair<Boolean, Long>? = null
}

private val sharedState = SafetyPlanSealingState()

internal class SafetyPlanSealing(
    private val functions: FirebaseFunctions,
    private val firestore: FirebaseFirestore,
    private val signedIn: () -> String? = { runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() },
    private val keys: suspend () -> UnlockedAccountKeyset? = ::signedInKeys,
    private val state: SafetyPlanSealingState = sharedState,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    /** A reader without password recovery has no account key. A failed lookup throws, so nobody is left out. */
    private suspend fun readers(plan: SafetyPlan): PlanReaders {
        val uids = planReaderUids(plan)
        val keyed = uids.mapNotNull { uid ->
            val row = firestore.collection("accountKeyDirectories").document(uid).get(Source.SERVER).await()
            if (!row.exists()) return@mapNotNull null
            SealReader(
                uid,
                row.getString("keyId") ?: return@mapNotNull null,
                row.getLong("epoch") ?: return@mapNotNull null,
                // A key nothing can be wrapped for counts as none, or the section would be wrapped again and again.
                row.getString("publicKey")?.takeIf { runCatching { KeyManager.decodePublicKey(it) }.isSuccess }
                    ?: return@mapNotNull null,
            )
        }
        // Nothing is encrypted unless the owner can open it, also with the keys this phone holds.
        val mine = keyed.firstOrNull { it.uid == plan.ownerUid }
        val held = if (signedIn() == plan.ownerUid) keys() else null
        val ownerCanOpen = mine != null && (held == null || (held.keyId == mine.keyId && held.epoch == mine.epoch))
        return PlanReaders(keyed, keyed.size == uids.size, ownerCanOpen)
    }

    /** Readers for a section that is already encrypted, so it cannot be saved in any other form. */
    private suspend fun sealedReaders(plan: SafetyPlan): List<SealReader> {
        // Staff are not told the contacts, so without the server's list they would leave them out.
        check(signedIn() == plan.ownerUid || plan.readerUids.isNotEmpty()) { "Open the section again before saving" }
        return readers(plan).also { check(it.ownerCanOpen) { "The owner could not open this section" } }.keyed
    }

    private suspend fun encryptPlansOn(): Boolean {
        val now = clock()
        state.cachedSwitch?.let { (value, at) -> if (now - at < SWITCH_CACHE_MS) return value }
        val switches = encryptionSwitches(functions) ?: return false
        state.cachedSwitch = switches.encryptPlans to now
        return switches.encryptPlans
    }

    private suspend fun call(plan: SafetyPlan, changes: List<Map<String, Any>>, extra: Map<String, Any>): JSONObject =
        functions.callJsonObject("safetyPlanSync", mapOf("ownerUid" to plan.ownerUid, "changes" to changes) + extra)

    private suspend fun open(result: JSONObject) = openSafetyPlan(SafetyPlan.fromJson(result.getJSONObject("plan")), keys)

    private fun conflicted(result: JSONObject, key: String): Boolean {
        val conflicts = result.optJSONArray("conflicts") ?: return false
        return (0 until conflicts.length()).any { conflicts.optString(it) == key }
    }

    /**
     * Sends the unsent edits. An encrypted section stays encrypted, and a conflict in it is merged on this phone.
     *
     * @param extra Rest of the request, such as defaults or a conflict resolution.
     * @param changedOnly Staff and administrators get back only the sections they changed.
     */
    suspend fun send(plan: SafetyPlan, extra: Map<String, Any>, changedOnly: Boolean = false): SafetyPlan {
        val actor = signedIn()
        val pending = plan.fields.filterValues { it.mutationId != null && it.conflictRevision == null && !it.locked }
        // Only the owner turns a readable section into an encrypted one, and only if every reader can still open it.
        val newReaders = if (actor == plan.ownerUid && pending.values.any { !it.sealed } && encryptPlansOn() &&
            keys() != null
        ) readers(plan).takeIf { it.complete && it.ownerCanOpen }?.keyed else null
        val sealingReaders = newReaders
            ?: if (pending.values.any { it.sealed }) sealedReaders(plan) else null
        val sealedKeys = pending.filterValues { it.sealed || newReaders != null }.keys
        val changes = pending.map { (key, field) ->
            val common: Map<String, Any> = mapOf(
                "key" to key,
                "revision" to field.revision,
                "mutationId" to checkNotNull(field.mutationId),
            ) + if (field.writerId != null && field.clientSequence > 0) mapOf(
                "writerId" to field.writerId,
                "clientSequence" to field.clientSequence,
            ) else emptyMap()
            common + if (key in sealedKeys) {
                sealedChange(plan.ownerUid, key, field.value, checkNotNull(sealingReaders))
            } else mapOf("value" to field.value) + (field.baseValue?.let { mapOf("baseValue" to it) } ?: emptyMap())
        }
        // Starter text is never sent beside its own encrypted copy.
        val defaults = extra["defaults"] as? Map<*, *>
        val request = if (defaults == null || sealedKeys.isEmpty()) extra
        else extra + ("defaults" to defaults.filterKeys { it !in sealedKeys })
        val result = call(plan, changes, request)
        var remote = open(result)
        for (key in sealedKeys) {
            if (!conflicted(result, key)) continue
            val field = pending.getValue(key)
            var theirs = remote.fields[key]
            var text = field.value
            var base = field.baseValue
            var attempt = 0
            while (theirs != null && !theirs.locked && attempt++ < MERGE_ATTEMPTS) {
                val merged = mergeSafetyChecklist(base, text, theirs.value)
                val clean = merged != null && !merged.conflicted
                // The owner chooses on screen. Staff leave a proposal, kept by sending an older revision.
                if (!clean && actor == plan.ownerUid) break
                val sealed = sealedChange(
                    plan.ownerUid, key, merged?.localValue ?: text, checkNotNull(sealingReaders),
                )
                val change: Map<String, Any> = if (clean) sealed + mapOf(
                    "key" to key, "revision" to theirs.revision, "mutationId" to UUID.randomUUID().toString(),
                ) else sealed - "deviceMerges" + mapOf(
                    "key" to key, "revision" to (theirs.revision - 1).coerceAtLeast(0L),
                    "mutationId" to checkNotNull(field.mutationId),
                )
                val again = call(plan, listOf(change), if (changedOnly) mapOf("changedOnly" to true) else emptyMap())
                val next = open(again)
                remote = if (changedOnly) next.copy(
                    fields = remote.fields + next.fields,
                    pendingConflicts = remote.pendingConflicts + next.pendingConflicts,
                ) else next
                if (!clean || !conflicted(again, key)) break
                text = checkNotNull(merged).localValue
                base = theirs.value
                theirs = remote.fields[key]
            }
        }
        return remote
    }

    /**
     * Owner: encrypts readable sections when switched on, wraps encrypted ones for the current readers and confirms
     * that new copies open. Never fails the caller: the plan stays as it is and a later sync tries again.
     *
     * @param plan Opened plan as the server just returned it.
     * @param skip Sections that were just sent, so a newer draft on this phone still merges against them.
     */
    suspend fun keepSealed(plan: SafetyPlan, skip: Set<String>): SafetyPlan = try {
        state.upkeep.withLock { keep(plan, skip) } ?: plan
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        plan
    }

    private suspend fun keep(plan: SafetyPlan, skip: Set<String>): SafetyPlan? {
        val owner = signedIn()?.takeIf { it == plan.ownerUid } ?: return null
        val sealed = plan.fields.values.any { it.sealed }
        val encrypt = encryptPlansOn()
        // Keys are looked for only when there is something to do with them.
        if ((!sealed && !encrypt) || keys() == null) return null
        val signature = "$owner $encrypt ${planReaderUids(plan)}" +
            plan.fields.entries.joinToString { "${it.key}:${it.value.revision}:${it.value.locked}" }
        if (signature == state.lastSeen) return null
        val readers = readers(plan)
        if (!readers.ownerCanOpen) return null
        val convert = encrypt && readers.complete
        val wanted = readers.keyed.names()
        val changes = plan.fields.filter { (key, field) ->
            key !in skip && !field.locked && (if (field.sealed) field.sealedFor != wanted else convert)
        }.map { (key, field) ->
            // A change of readers gets a new key. What a removed reader already saw cannot be taken back.
            sealedChange(owner, key, field.value, readers.keyed) + mapOf(
                "key" to key, "revision" to field.revision, "mutationId" to UUID.randomUUID().toString(),
            )
        }
        if (changes.isEmpty() && (!sealed || owner in state.checkedOwners)) {
            state.lastSeen = signature
            return null
        }
        val result = call(plan, changes, mapOf("readableCopies" to true))
        val opened = open(result)
        state.checkedOwners += owner
        // Downloaded and opened again here, and compared with the readable text where that is still the same version.
        val copies = result.optJSONObject("readableCopies")
        val verified = copies?.keys()?.asSequence().orEmpty().mapNotNull { key ->
            val copy = checkNotNull(copies).getJSONObject(key)
            val field = opened.fields[key]
            if (field != null && field.sealed && !field.locked &&
                (field.revision != copy.getLong("revision") || field.value == copy.getString("value"))
            ) mapOf("key" to key, "revision" to field.revision) else null
        }.toList()
        if (verified.isNotEmpty()) call(plan, emptyList(), mapOf("verified" to verified))
        state.lastSeen = signature
        return opened
    }
}
