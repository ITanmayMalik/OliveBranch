// Administrators only: reads who is working on each open emergency, and explains why the server refused a change.
package com.olive.app.ui.session

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.errors.errorWithReason
import com.olive.app.data.messaging.ChatSubscription

/**
 * Who is working on one open emergency. Every time comes from the server.
 *
 * @property round Counts the alerts sent to every administrator. It grows when nobody answers or it is handed back.
 * @property uid Empty while nobody has it.
 * @property askedAt When they were asked whether they are still working on it, or 0.
 * @property unanswered True when they did not answer in time, so somebody else may take it.
 * @property suggestedUid The administrator the server suggests. A suggestion is not a response.
 * @property readers Uid and name of everyone who can open the report, or null while that is not known.
 */
internal data class EmergencyAssignment(
    val id: String, val round: Long = 1L, val uid: String = "", val name: String = "",
    val since: Long = 0L, val askedAt: Long = 0L, val answerBy: Long = 0L, val unanswered: Boolean = false,
    val suggestedUid: String = "", val suggestedName: String = "", val readers: Map<String, String>? = null,
)

internal enum class EmergencyAction(val callable: String) {
    TAKE("emergencyTake"), STILL_WORKING("emergencyStillWorking"), HAND_BACK("emergencyHandBack")
}

/** Observes who is working on the open emergencies. Cached rows are skipped, because they may name the wrong person. */
internal fun EmergencyResponseController.observeAssignments(
    onUpdate: (List<EmergencyAssignment>) -> Unit,
    onError: (Throwable) -> Unit,
    onStale: () -> Unit = {},
): ChatSubscription {
    val listener = FirebaseFirestore.getInstance().collection("emergencyResponses").whereEqualTo("open", true)
        .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, failure ->
            if (failure != null) onError(failure)
            if (snapshot != null && snapshot.metadata.isFromCache) onStale() else if (snapshot != null) onUpdate(snapshot.documents.map { doc ->
                EmergencyAssignment(
                    doc.id, doc.getLong("round") ?: 1L,
                    doc.getString("assignedUid").orEmpty(), doc.getString("assignedName").orEmpty(),
                    doc.getLong("assignedAt") ?: 0L, doc.getLong("askedAt") ?: 0L,
                    doc.getLong("answerBy") ?: 0L, doc.getBoolean("unanswered") == true,
                    doc.getString("suggestedUid").orEmpty(), doc.getString("suggestedName").orEmpty(),
                    if (doc.getBoolean("readersKnown") != true) null else (doc.get("readers") as? List<*>).orEmpty()
                        .mapNotNull { it as? Map<*, *> }.associate { "${it["uid"]}" to "${it["name"]}" },
                )
            })
        }
    return ChatSubscription { listener.remove() }
}

/** The server says why it refused, so the admin reads who has the emergency instead of a general error. */
internal fun assignmentError(context: Context, error: Throwable): String {
    val details = (generateSequence(error) { it.cause }.take(8)
        .firstOrNull { it is FirebaseFunctionsException } as? FirebaseFunctionsException)?.details as? Map<*, *>
    val name = (details?.get("name") as? String).orEmpty()
    return when (details?.get("reason")) {
        "taken" -> context.getString(R.string.emergency_assign_taken, name)
        "not_yours" -> if (name.isBlank()) context.getString(R.string.emergency_assign_released)
            else context.getString(R.string.emergency_assign_moved, name)
        "resolved" -> context.getString(R.string.emergency_assign_resolved)
        else -> context.errorWithReason(R.string.emergency_assign_failed, error)
    }
}
