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

/** Whether a reader was added or removed since a section was encrypted. */
internal fun SafetyPlan.hasNewReaders(): Boolean {
    val wanted = planReaderUids(this).toSet()
    return fields.values.any { field ->
        field.sealed && !field.locked && field.sealedFor.map { it.substringBefore(':') }.toSet() != wanted
    }
}

/**
 * The encrypted value, with the two things the server needs but cannot read from it. It is opened on this phone before
 * it is uploaded, and it must name the owner, so text that cannot be read never replaces text that can.
 */
private fun sealedChange(
    ownerUid: String, key: String, text: String, readers: List<SealReader>, keyset: UnlockedAccountKeyset?,
): Map<String, Any> {
    val items = readSafetyChecklist(text)
    val value = SafetyPlanSeal.seal(text, ownerUid, key, readers)
    check(
        JSONObject(value).getJSONObject("keys").has(ownerUid) && keyset != null &&
            SafetyPlanSeal.open(value, ownerUid, key, keyset) == text,
    ) { "This section could not be encrypted so that it opens again" }
    return buildMap {
        put("value", value)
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

/** [complete] is false while a reader has no key or a changed one, so readable text is not converted meanwhile. */
private data class PlanReaders(val pinned: PinnedReaders, val allKeyed: Boolean, val ownerCanOpen: Boolean) {
    val keyed get() = pinned.readers
    val complete get() = allKeyed && pinned.changed.isEmpty()
}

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
    private val pins: () -> KeyPins = { appKeyPins() },
    private val state: SafetyPlanSealingState = sharedState,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    /** Looks the keys up at most once for one save, because each lookup asks the server. */
    private fun keysOnce(): suspend () -> UnlockedAccountKeyset? {
        var looked = false
        var found: UnlockedAccountKeyset? = null
        return {
            // A missing key is remembered too: asking again each time could use up the sync worker's time.
            if (!looked) {
                found = keys()
                looked = true
            }
            found
        }
    }

    /** A reader without password recovery has no account key. A failed lookup throws, so nobody is left out. */
    private suspend fun readers(plan: SafetyPlan, keyset: suspend () -> UnlockedAccountKeyset?): PlanReaders {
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
        val viewer = signedIn().orEmpty()
        val pinned = pins().forPlan(viewer, keyed, if (viewer in uids) keyset() else null, keyset)
        // Staff must not replace the owner's text with something only the owner's old key can open.
        check(viewer == plan.ownerUid || plan.ownerUid !in pinned.changed) {
            "The plan owner's encryption key has changed"
        }
        // Nothing is encrypted unless the owner can open it, also with the keys this phone holds.
        val mine = pinned.readers.firstOrNull { it.uid == plan.ownerUid }
        val held = if (viewer == plan.ownerUid) keyset() else null
        val ownerCanOpen = mine != null && (held == null || (held.keyId == mine.keyId && held.epoch == mine.epoch))
        return PlanReaders(pinned, keyed.size == uids.size, ownerCanOpen)
    }

    /** Readers for a section that is already encrypted, so it cannot be saved in any other form. */
    private suspend fun sealedReaders(
        plan: SafetyPlan, keyset: suspend () -> UnlockedAccountKeyset?,
    ): List<SealReader> {
        // Staff are not told the contacts, so without the server's list they would leave them out.
        check(signedIn() == plan.ownerUid || plan.readerUids.isNotEmpty()) { "Open the section again before saving" }
        return readers(plan, keyset).also { check(it.ownerCanOpen) { "The owner could not open this section" } }.keyed
    }

    /**
     * Readers for a readable section the person saves, or null when it stays readable. While a key change is waiting
     * the remembered key is used, and a save that cannot be encrypted then fails instead of being sent readable.
     */
    private suspend fun editReaders(plan: SafetyPlan, keyset: suspend () -> UnlockedAccountKeyset?): List<SealReader>? {
        val readers = readers(plan, keyset)
        if (!readers.pinned.canSealEdits(readers.allKeyed)) return null
        if (readers.ownerCanOpen) return readers.keyed
        check(readers.pinned.changed.isEmpty()) { "The owner could not open this section" }
        return null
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

    private suspend fun open(result: JSONObject, keyset: suspend () -> UnlockedAccountKeyset?) =
        openSafetyPlan(SafetyPlan.fromJson(result.getJSONObject("plan")), keyset)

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
        val keyset = keysOnce()
        val pending = plan.fields.filterValues { it.mutationId != null && it.conflictRevision == null && !it.locked }
        // Only the owner turns a readable section into an encrypted one, and only if every reader can still open it.
        val newReaders = if (actor == plan.ownerUid && pending.values.any { !it.sealed } && encryptPlansOn() &&
            keyset() != null
        ) editReaders(plan, keyset) else null
        val sealingReaders = newReaders
            ?: if (pending.values.any { it.sealed }) sealedReaders(plan, keyset) else null
        val held = if (sealingReaders == null) null else keyset()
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
                sealedChange(plan.ownerUid, key, field.value, checkNotNull(sealingReaders), held)
            } else mapOf("value" to field.value) + (field.baseValue?.let { mapOf("baseValue" to it) } ?: emptyMap())
        }
        // The server stores defaults as they are, so an encrypted plan sends none: they can hold the person's answers.
        val encrypted = newReaders != null || plan.fields.values.any { it.sealed }
        val request = if (encrypted && "defaults" in extra) extra + ("defaults" to emptyMap<String, String>()) else extra
        val result = call(plan, changes, request)
        var remote = open(result, keyset)
        for (key in sealedKeys) {
            if (!conflicted(result, key)) continue
            val field = pending.getValue(key)
            var theirs = remote.fields[key]
            var text = field.value
            var base = field.baseValue
            var attempt = 0
            while (theirs != null && !theirs.locked && attempt++ < MERGE_ATTEMPTS) {
                // Encrypting or a new reader changes only the revision. The edit then applies as it is, free text too.
                val merged = if (theirs.value == base) SafetyChecklistMerge(text, text, false)
                else mergeSafetyChecklist(base, text, theirs.value)
                val clean = merged != null && !merged.conflicted
                // The owner chooses on screen. Staff leave a proposal, kept by sending an older revision.
                if (!clean && actor == plan.ownerUid) break
                val sealed = sealedChange(
                    plan.ownerUid, key, merged?.localValue ?: text, checkNotNull(sealingReaders), held,
                )
                val change: Map<String, Any> = if (clean) sealed + mapOf(
                    "key" to key, "revision" to theirs.revision, "mutationId" to UUID.randomUUID().toString(),
                ) else sealed - "deviceMerges" + mapOf(
                    "key" to key, "revision" to (theirs.revision - 1).coerceAtLeast(0L),
                    "mutationId" to checkNotNull(field.mutationId),
                )
                val again = call(plan, listOf(change), if (changedOnly) mapOf("changedOnly" to true) else emptyMap())
                val next = open(again, keyset)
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
        val keyset = keysOnce()
        // Keys are looked for only when there is something to do with them.
        if ((!sealed && !encrypt) || keyset() == null) return null
        val signature = "$owner $encrypt ${KeyPins.revision.value} ${planReaderUids(plan)}" +
            plan.fields.entries.joinToString { "${it.key}:${it.value.revision}:${it.value.locked}" }
        if (signature == state.lastSeen) return null
        val readers = readers(plan, keyset)
        if (!readers.ownerCanOpen) return null
        val convert = encrypt && readers.complete
        val held = keyset()
        val changes = plan.fields.filter { (key, field) ->
            key !in skip && !field.locked && (if (field.sealed) !readers.pinned.covers(field.sealedFor) else convert)
        }.map { (key, field) ->
            // A change of readers gets a new key. What a removed reader already saw cannot be taken back.
            sealedChange(owner, key, field.value, readers.keyed, held) + mapOf(
                "key" to key, "revision" to field.revision, "mutationId" to UUID.randomUUID().toString(),
            )
        }
        if (changes.isEmpty() && (!sealed || owner in state.checkedOwners)) {
            state.lastSeen = signature
            return null
        }
        if (changes.isNotEmpty()) call(plan, changes, emptyMap())
        // Downloaded again by a second request, opened here, and compared with the readable text where that is still the
        // same version. Nothing counts as checked unless this succeeds, and it is safe to repeat.
        val result = call(plan, emptyList(), mapOf("readableCopies" to true))
        val opened = open(result, keyset)
        val copies = result.optJSONObject("readableCopies")
        val verified = copies?.keys()?.asSequence().orEmpty().mapNotNull { key ->
            val copy = checkNotNull(copies).getJSONObject(key)
            val field = opened.fields[key]
            if (field != null && field.sealed && !field.locked &&
                (field.revision != copy.getLong("revision") || field.value == copy.getString("value"))
            ) mapOf("key" to key, "revision" to field.revision) else null
        }.toList()
        if (verified.isNotEmpty()) call(plan, emptyList(), mapOf("verified" to verified))
        state.checkedOwners += owner
        state.lastSeen = signature
        return opened
    }
}
