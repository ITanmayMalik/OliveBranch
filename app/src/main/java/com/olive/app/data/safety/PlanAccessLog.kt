// Plan owners, reads the list of staff and administrators who opened the safety plan.
package com.olive.app.data.safety

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** The action the server records when an administrator who is not assigned reads a plan. */
internal const val PLAN_EMERGENCY_READ = "EMERGENCY_READ"

/** One time a staff member or administrator opened or changed the plan. [sections] holds field keys or "all". */
internal data class PlanAccessEntry(
    val id: String,
    val name: String,
    val admin: Boolean,
    val action: String,
    val sections: List<String>,
    val reason: String,
    val at: Long,
    /** How many changes of the same sections this line stands for. */
    val count: Int = 1,
)

/** One section that the server returned after it recorded the opening. */
internal data class OpenedPlanSection(
    val plan: SafetyPlan,
    val olderSections: List<String> = emptyList(),
    /** When an emergency read ends. Zero for assigned staff and administrators. */
    val emergencyUntil: Long = 0L,
)

/** Puts repeated changes of the same sections by the same person on one line. Entries are newest first. */
internal fun groupPlanAccess(entries: List<PlanAccessEntry>): List<PlanAccessEntry> =
    entries.fold(emptyList()) { rows, entry ->
        val last = rows.lastOrNull()
        if (last != null && entry.action == "EDIT" && last.action == "EDIT" && last.name == entry.name &&
            last.admin == entry.admin && last.sections == entry.sections
        ) rows.dropLast(1) + last.copy(count = last.count + 1)
        else rows + entry
    }

// Firestore rules let only the plan owner read this list, and nobody can change it.
internal class PlanAccessLogRepository(private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()) {
    /**
     * Loads the newest entries from the server.
     *
     * @param ownerUid Account that owns the plan.
     * @param count Highest number of entries to load.
     */
    suspend fun load(ownerUid: String, count: Int): List<PlanAccessEntry> =
        entries(ownerUid).orderBy("at", Query.Direction.DESCENDING).limit(count.toLong())
            .get(Source.SERVER).await().documents.map(::entry)

    /**
     * Reports the newest time an administrator read the plan during an emergency.
     *
     * @param ownerUid Account that owns the plan.
     * @param onUpdate Called with the newest emergency read.
     */
    fun observeEmergencyRead(ownerUid: String, onUpdate: (PlanAccessEntry) -> Unit): ListenerRegistration =
        entries(ownerUid).whereEqualTo("action", PLAN_EMERGENCY_READ).addSnapshotListener { rows, failure ->
            if (failure == null) rows?.documents?.map(::entry)?.maxByOrNull { it.at }?.let(onUpdate)
        }

    private fun entries(ownerUid: String) =
        firestore.collection("safetyPlans").document(ownerUid).collection("accessLog")

    private fun entry(row: DocumentSnapshot) = PlanAccessEntry(
        id = row.id,
        name = row.getString("byName").orEmpty(),
        admin = row.getString("byRole") == "ADMIN",
        action = row.getString("action").orEmpty(),
        sections = (row.get("sections") as? List<*>).orEmpty().filterIsInstance<String>(),
        reason = row.getString("reason").orEmpty(),
        at = row.getTimestamp("at")?.toDate()?.time ?: 0L,
    )
}

/**
 * Earlier versions kept plans on the phones of staff and administrators. Sends edits that were still waiting,
 * then removes the copies, because a copy could be read without an entry in the owner's list.
 *
 * @param actor Staff or administrator account whose copies are removed.
 */
internal suspend fun removeOrganizationPlanCopies(store: SafetyPlanStore, repository: SafetyPlanRepository, actor: String) {
    val refused = setOf(
        FirebaseFunctionsException.Code.PERMISSION_DENIED, FirebaseFunctionsException.Code.INVALID_ARGUMENT,
        FirebaseFunctionsException.Code.NOT_FOUND, FirebaseFunctionsException.Code.FAILED_PRECONDITION,
    )
    store.all(actor).forEach { saved ->
        if (saved.pending) try {
            repository.syncChanges(saved)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: FirebaseFunctionsException) {
            if (failure.code !in refused) return@forEach // Try again when the connection returns.
        } catch (_: Exception) {
            return@forEach
        }
        store.remove(actor, saved.ownerUid)
    }
}
