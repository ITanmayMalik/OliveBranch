// Safe app users and support staff, loads and saves safety plan edits.
package com.olive.app.data.safety

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctions
import com.olive.app.data.messaging.Friend
import com.olive.app.security.EncryptedVault
import com.olive.app.security.JsonVault
import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.child
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

/** Defaults are assembled before encryption. Never send a second, readable copy of a sealed edit. */
internal fun withoutSealedDefaults(data: Map<String, Any>): Map<String, Any> {
    val defaults = data["defaults"] as? Map<*, *> ?: return data
    val changes = data["changes"] as? List<*> ?: return data
    val sealed = changes.mapNotNull { item ->
        val change = item as Map<*, *>
        (change["key"] as String).takeIf { SafetyPlanSeal.isSealed(change["value"] as String) }
    }.toSet()
    if (sealed.isEmpty()) return data
    return data + ("defaults" to defaults.filterKeys { it !is String || it !in sealed })
}

/**
 * Invokes a protected Firebase HTTPS callable function and parses its Map response as JSON.
 *
 * @receiver The Firebase Functions client used to execute the callable request.
 * @param name Name of the deployed Firebase HTTPS callable function.
 * @param data Request payload map forwarded to the callable function.
 * @return JSON object parsed from the callable's response map.
 */
internal suspend fun FirebaseFunctions.callJsonObject(
    name: String,
    data: Map<String, Any> = emptyMap(),
): JSONObject {
    val request = if (name == "safetyPlanSync") withoutSealedDefaults(data) else data
    val result = getHttpsCallable(name).call(request).await().data as? Map<*, *>
        ?: error("Invalid response")
    return JSONObject(result)
}

// Callable Functions verify current Auth roles and sharing on every read and write. No plaintext Firestore disk cache.
internal class SafetyPlanRepository(
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance("northamerica-northeast1"),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
) {

    /**
     * Watches a plan that Firestore rules have already approved for this signed in account.
     *
     * @param ownerUid Account whose safety plan is observed.
     * @param onUpdate Called with the latest plan whenever it changes.
     * @param onError Called with the exception when the listener fails.
     * @return Listener registration that stops updates when removed.
     */
    fun observe(
        ownerUid: String,
        onUpdate: (SafetyPlan) -> Unit,
        onError: (Exception) -> Unit,
    ): ListenerRegistration = firestore.collection("safetyPlans").document(ownerUid)
        .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) {
                onError(error)
                return@addSnapshotListener
            }
            if (snapshot?.metadata?.isFromCache != false) return@addSnapshotListener
            val data = snapshot.data ?: return@addSnapshotListener
            try {
                onUpdate(SafetyPlan.fromJson(JSONObject(data)))
            } catch (failure: Exception) {
                onError(failure)
            }
        }

    /**
     * Reads a server confirmed plan without modifying any fields.
     *
     * @param ownerUid Account whose safety plan is fetched from the server.
     */
    suspend fun get(ownerUid: String): SafetyPlan? {
        val snapshot = firestore.collection("safetyPlans").document(ownerUid)
            .get(Source.SERVER).await()
        return snapshot.data?.let { openSafetyPlan(SafetyPlan.fromJson(JSONObject(it))) }
    }

    private val sealing = SafetyPlanSealing(functions, firestore)

    /**
     * Sends changed safety plan fields and returns the merged server version.
     *
     * @param plan Local plan whose pending field changes are synced.
     * @param resolution Key value mapping of resolution entries.
     */
    suspend fun sync(plan: SafetyPlan, resolution: Map<String, Any>? = null): SafetyPlan {
        val key = resolution?.get("key") as? String
        val field = plan.fields[key]
        val chosen = plan.pendingConflicts[key]
        // The server cannot encrypt a proposal from an older app, so this phone writes the chosen text itself.
        if (
            key != null && field?.sealed == true && chosen != null &&
            resolution != null && resolution["useIncoming"] == true
        ) {
            check(!field.locked && !chosen.locked) { "This section cannot be opened on this phone" }
            val saved = sync(plan.copy(fields = plan.fields + (key to field.edit(chosen.value))))
            val written = saved.fields[key]
            if (written == null || written.value != chosen.value) return saved
            // What the server returned is saved already, so none of it is sent again as a change.
            val settled = saved.copy(fields = saved.fields.mapValues { it.value.copy(mutationId = null) })
            return sync(settled, resolution + mapOf("revision" to written.revision, "useIncoming" to false))
        }
        val remote = sealing.send(
            plan,
            // Opened text of an encrypted section must not go back to the server.
            mapOf("defaults" to plan.fields.filterValues { !it.sealed }.mapValues { it.value.value }) +
                (resolution?.let { mapOf("resolution" to it) } ?: emptyMap()),
        )
        return sealing.keepSealed(remote, plan.fields.filterValues { it.mutationId != null }.keys)
    }

    /**
     * Staff and administrators: sends only the changed fields and gets back only those fields.
     *
     * @param plan Open plan whose pending field changes are sent.
     */
    suspend fun syncChanges(plan: SafetyPlan): SafetyPlan =
        sealing.send(plan, mapOf("changedOnly" to true), changedOnly = true)

    /**
     * Staff and administrators: opens one section. The server records the opening before it returns the section.
     *
     * @param ownerUid Account that owns the plan.
     * @param section Plan field to open.
     * @param reason Reason an administrator who is not assigned gives during an emergency.
     */
    suspend fun openSection(ownerUid: String, section: String, reason: String? = null): OpenedPlanSection {
        val result = functions.callJsonObject(
            "safetyPlanOpen",
            mapOf("ownerUid" to ownerUid, "section" to section) +
                (reason?.let { mapOf("reason" to it) } ?: emptyMap()),
        )
        val older = result.optJSONArray("olderSections")
        return OpenedPlanSection(
            openSafetyPlan(SafetyPlan.fromJson(result.getJSONObject("plan"))),
            (0 until (older?.length() ?: 0)).map { checkNotNull(older).getString(it) },
            result.optLong("expiresAt"),
        )
    }

    /**
     * Opens a new plan consult ticket and shares the current safety plan with it.
     */
    suspend fun consult(action: String) = sealing.keepSealed(
        openSafetyPlan(SafetyPlan.fromJson(
            functions.callJsonObject("safetyPlanConsult", mapOf("action" to action)).getJSONObject("plan")
        )),
        emptySet(),
    )

    /**
     * Shares the safety plan with the selected trusted contacts.
     *
     * @param friends Friends to share as safety contacts.
     */
    suspend fun shareContacts(friends: List<Friend>) = sealing.keepSealed(
        openSafetyPlan(SafetyPlan.fromJson(functions.callJsonObject("safetyPlanShareContacts", mapOf("contacts" to friends.map {
            mapOf("uid" to it.uid, "friendshipId" to it.friendshipId, "name" to it.username)
        })).getJSONObject("plan"))),
        emptySet(),
    )

    /**
     * Returns only the organization accounts that may open media attached to this user's plan.
     *
     * @return Recipient UIDs mapped to usernames for media sharing.
     */
    suspend fun mediaRecipients(): Map<String, String> {
        val rows = functions.callJsonObject("safetyPlanMediaRecipients").getJSONArray("recipients")
        return (0 until rows.length()).associate { index ->
            val row = rows.getJSONObject(index)
            row.getString("uid") to row.getString("username")
        }
    }

    /**
     * Starts observing recipient devices.
     *
     * @param onChange Called when any recipient's device list changes.
     */
    fun observeRecipientDevices(usernames: Collection<String>, onChange: () -> Unit): List<ListenerRegistration> =
        usernames.distinct().map { username ->
            firestore.collection("messageDirectory").document(username).collection("devices")
                .addSnapshotListener { snapshot, error -> if (snapshot != null && error == null) onChange() }
        }

    /**
     * Starts observing access.
     *
     * @param uid Account whose access changes are observed.
     * @param onChange Called when the account's sync invalidation changes.
     * @return Listener registration that stops access observation when removed.
     */
    fun observeAccess(uid: String, onChange: () -> Unit): ListenerRegistration {
        var revision = -1L
        return firestore.collection("syncInvalidations").document(uid)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, failure ->
                if (failure != null || snapshot?.metadata?.isFromCache != false) return@addSnapshotListener
                val next = snapshot.getLong("safetyRevision") ?: 0L
                if (next != revision) {
                    revision = next
                    onChange()
                }
            }
    }

    /**
     * Saves which trusted contact should receive safety plan support access.
     *
     * @param uid Account to set as the support contact.
     */
    suspend fun setSupportContact(uid: String) {
        functions.callJsonObject("safetySupportContact", mapOf("safeContactUid" to uid))
    }

    /**
     * Loads safety plans that other users shared with this trusted contact.
     */
    suspend fun sharedWithMe(): List<SharedSafetyPlan> {
        val plans = functions.callJsonObject("safetyPlansSharedWithMe").getJSONArray("plans")
        return (0 until plans.length()).map { index ->
            val row = plans.getJSONObject(index)
            SharedSafetyPlan(
                row.getString("ownerUid"),
                row.optString("ownerName"),
                row.optLong("updatedAt")
            )
        }
    }

    /**
     * Loads open and archived plan consult tickets for this user.
     */
    suspend fun consultations(): Pair<Boolean, List<SafetyConsultation>> {
        val result = functions.callJsonObject("safetyPlanConsultations")
        val plans = result.getJSONArray("plans")
        return result.getBoolean("available") to (0 until plans.length()).map { index ->
            val row = plans.getJSONObject(index)
            SafetyConsultation(
                row.getString("ownerUid"),
                row.optString("ownerName"),
                row.optString("conversationId"),
                row.optString("staffUid"),
                row.optString("staffName"),
                row.optLong("ticketNumber", -1L),
            )
        }
    }

    /**
     * Finds the staff member with the fewest active assignments.
     */
    suspend fun available(value: Boolean) {
        functions.callJsonObject("safetyPlanAvailability", mapOf("available" to value))
    }
}

internal data class SafetyAccessIndex(
    val available: Boolean = true,
    val consultations: List<SafetyConsultation> = emptyList(),
    val sharedPlans: List<SharedSafetyPlan> = emptyList(),
)

internal class SafetyAccessIndexStore(private val vault: JsonVault) {
    constructor(context: Context) : this(EncryptedVault(context.applicationContext, "safety-access-index"))

    /**
     * Reads the safety access index store.
     *
     * @param uid Account whose access index is read from the vault.
     */
    fun read(uid: String): SafetyAccessIndex {
        requireUid(uid)
        val value = runCatching { vault.read().optJSONObject(ACCOUNTS)?.optJSONObject(uid) }
            .getOrNull() ?: return SafetyAccessIndex()
        return runCatching {
            SafetyAccessIndex(
                available = value.optBoolean(AVAILABLE, true),
                consultations = value.optJSONArray(CONSULTATIONS).rows { row ->
                    SafetyConsultation(row.getString("ownerUid"), row.optString("ownerName"))
                },
                sharedPlans = value.optJSONArray(SHARED).rows { row ->
                    SharedSafetyPlan(
                        row.getString("ownerUid"),
                        row.optString("ownerName"),
                        row.optLong("updatedAt"),
                    )
                },
            )
        }.getOrElse {
            purge(uid)
            SafetyAccessIndex()
        }
    }

    /**
     * Computes replace consultations.
     *
     * @param uid Account whose consultation list is replaced.
     */
    fun replaceConsultations(uid: String, available: Boolean, values: List<SafetyConsultation>) {
        requireUid(uid)
        vault.update { root -> root.child(ACCOUNTS).child(uid)
            .put(AVAILABLE, available)
            .put(CONSULTATIONS, JSONArray(values.distinctBy { it.ownerUid }.map { value ->
                JSONObject().put("ownerUid", value.ownerUid).put("ownerName", value.ownerName)
            })) }
    }

    /**
     * Stores the server confirmed availability without replacing the consultation list.
     *
     * @param uid Account whose availability flag is changed.
     * @param available Whether this staff member can take new consultations.
     */
    fun setAvailability(uid: String, available: Boolean) {
        requireUid(uid)
        vault.update { root -> root.child(ACCOUNTS).child(uid).put(AVAILABLE, available) }
    }

    /**
     * Computes replace shared.
     *
     * @param uid Account whose shared plan list is replaced.
     */
    fun replaceShared(uid: String, values: List<SharedSafetyPlan>) {
        requireUid(uid)
        vault.update { root -> root.child(ACCOUNTS).child(uid)
            .put(SHARED, JSONArray(values.distinctBy { it.ownerUid }.map { value ->
                JSONObject().put("ownerUid", value.ownerUid).put("ownerName", value.ownerName)
                    .put("updatedAt", value.updatedAt)
            })) }
    }

    /**
     * Purges the safety access index store.
     *
     * @param uid Account whose stored access index is removed.
     */
    fun purge(uid: String) {
        requireUid(uid)
        runCatching { vault.update { it.optJSONObject(ACCOUNTS)?.remove(uid) } }
    }

    /**
     * Validates required user ID.
     *
     * @param uid Account UID to validate.
     */
    private fun requireUid(uid: String) = require(uid.isNotBlank() && uid.length <= 128)
    /**
     * Computes rows for this JSON array.
     *
     * @receiver The optional JSON array of consultation rows.
     * @param parse Function used to transform or provide parse.
     * @param T The type of row produced by the JSON parser.
     */
    private fun <T> JSONArray?.rows(parse: (JSONObject) -> T): List<T> = this?.let { values ->
        (0 until values.length()).mapNotNull { index -> runCatching { parse(values.getJSONObject(index)) }.getOrNull() }
    }.orEmpty()

    private companion object {
        const val ACCOUNTS = "accounts"
        const val AVAILABLE = "available"
        const val CONSULTATIONS = "consultations"
        const val SHARED = "sharedPlans"
    }
}
